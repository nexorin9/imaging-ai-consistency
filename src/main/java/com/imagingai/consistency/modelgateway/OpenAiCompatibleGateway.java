package com.imagingai.consistency.modelgateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * OpenAI-compatible 模型网关（JDK 内置 HttpClient，不引任何厂商 SDK）。
 *
 * <p>POST {base}/chat/completions + Authorization Bearer + response_format={"type":"json_object"}；
 * 只做「同义异述的语义归并」，输出按 MergeShape 校验；超时与连接错误显式中断，
 * 超时本身不在此层重试（重试与降级策略在网关降级任务中落地）。</p>
 */
public final class OpenAiCompatibleGateway implements ModelGateway {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ModelConfig config;
    private final MergePromptTemplate promptTemplate;
    private final HttpClient client;
    private final AtomicInteger calls = new AtomicInteger();
    private volatile String lastUsage = "{}";

    public OpenAiCompatibleGateway(ModelConfig config) {
        this(config, MergePromptTemplate.loadDefault());
    }

    public OpenAiCompatibleGateway(ModelConfig config, MergePromptTemplate promptTemplate) {
        this.config = config;
        this.promptTemplate = promptTemplate;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(config.timeoutMs()))
                .build();
    }

    @Override
    public MergeConclusion merge(MergeRequest request) {
        String body = buildRequestBody(request);
        String url = config.baseUrl() + "/chat/completions";
        HttpRequest httpRequest;
        try {
            httpRequest = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(config.timeoutMs()))
                    .header("Authorization", "Bearer " + config.apiKey())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
        } catch (RuntimeException e) {
            throw new ModelGatewayException("MODEL_PROTOCOL", "模型端点 URL 非法：" + url, e);
        }
        calls.incrementAndGet();
        HttpResponse<String> response;
        try {
            response = client.send(httpRequest, HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw new ModelGatewayException("MODEL_TIMEOUT",
                    "模型调用超时（" + config.timeoutMs() + "ms），超时本身不重试", e);
        } catch (IOException e) {
            throw new ModelGatewayException("MODEL_UNREACHABLE",
                    "模型端点不可达：" + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ModelGatewayException("MODEL_UNREACHABLE", "模型调用被中断", e);
        }
        if (response.statusCode() != 200) {
            throw new ModelGatewayException("MODEL_PROTOCOL",
                    "模型返回 HTTP " + response.statusCode() + "：" + safe(response.body()));
        }
        JsonNode usage = responseJson(response.body()).path("usage");
        lastUsage = usage.isMissingNode() ? "{}" : usage.toString();
        String content = extractContent(response.body());
        List<MergeFinding> findings = MergeShape.parse(content);
        String canonicalSite = findings.stream()
                .filter(MergeFinding::sameObject)
                .map(f -> f.reportText().isBlank() ? f.aiText() : f.reportText())
                .findFirst()
                .orElse("需人工判定");
        String reason = findings.isEmpty() ? "模型未给出归并结论" : findings.get(0).reason();
        return new MergeConclusion(request.cacheKey(), canonicalSite, reason,
                config.modelName(), request.promptHash(), Instant.now().toString());
    }

    @Override
    public String modelName() {
        return config.modelName();
    }

    @Override
    public int callCount() {
        return calls.get();
    }

    /** 最近一次真实响应的 usage 字段（供审计表留痕）。 */
    public String lastUsage() {
        return lastUsage;
    }

    /** 构造 OpenAI-compatible 请求体（只送部位 / 尺寸 / 数量等属性值，不送患者标识）。 */
    public String buildRequestBody(MergeRequest request) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("model", config.modelName());
        root.put("temperature", 0);
        ObjectNode format = root.putObject("response_format");
        format.put("type", "json_object");

        ArrayNode messages = root.putArray("messages");
        ObjectNode system = messages.addObject();
        system.put("role", "system");
        system.put("content", promptTemplate.systemPrompt());
        ObjectNode user = messages.addObject();
        user.put("role", "user");
        user.put("content", promptTemplate.render(request));
        return root.toString();
    }

    private static JsonNode responseJson(String responseJson) {
        try {
            JsonNode root = MAPPER.readTree(responseJson);
            return root == null ? MAPPER.createObjectNode() : root;
        } catch (IOException e) {
            return MAPPER.createObjectNode();
        }
    }

    private static String extractContent(String responseJson) {
        JsonNode root = responseJson(responseJson);
        if (!root.has("choices") || !root.get("choices").isArray()
                || root.get("choices").isEmpty()) {
            throw new ModelGatewayException("MODEL_PROTOCOL", "模型响应缺少 choices");
        }
        JsonNode content = root.get("choices").get(0).path("message").path("content");
        if (!content.isTextual()) {
            throw new ModelGatewayException("MODEL_PROTOCOL", "模型响应缺少 choices[0].message.content");
        }
        return content.asText();
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    private static String safe(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 200 ? s.substring(0, 200) : s;
    }
}
