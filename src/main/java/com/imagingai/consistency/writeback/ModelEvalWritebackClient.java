package com.imagingai.consistency.writeback;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 台账写回客户端：本产品唯一改变真实业务状态的出站出口。
 *
 * <p>POST {CF_MODEL_EVAL_BASE_URL}/api/v1/model-evaluations，Bearer 凭据读环境变量；
 * 响应缺回执号一律判失败，409 幂等命中取回既有回执号，绝不重复创建评估。</p>
 */
public final class ModelEvalWritebackClient {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final WritebackConfig config;
    private final HttpClient http;

    public ModelEvalWritebackClient(WritebackConfig config) {
        this(config, HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(config.timeoutMs()))
                .build());
    }

    public ModelEvalWritebackClient(WritebackConfig config, HttpClient http) {
        this.config = config;
        this.http = http;
    }

    public WritebackResponse post(WritebackRecord record) {
        String body = record.toJson();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(config.endpoint()))
                .timeout(Duration.ofMillis(config.timeoutMs()))
                .header("Authorization", "Bearer " + config.token())
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Idempotency-Key", record.idempotencyKey())
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (java.net.http.HttpTimeoutException e) {
            throw new WritebackException("WRITEBACK_TIMEOUT", "台账写回超时：" + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WritebackException("WRITEBACK_INTERRUPTED", "台账写回被中断");
        } catch (IOException e) {
            throw new WritebackException("WRITEBACK_NETWORK_ERROR", "台账写回网络错误：" + e.getMessage());
        }
        return interpret(response.statusCode(), response.body(), record.idempotencyKey());
    }

    /** 状态码 → 稳定错误码映射；成功必须有回执号。 */
    public WritebackResponse interpret(int status, String body, String idempotencyKey) {
        JsonNode json = parseOrNull(body);
        if (status >= 200 && status < 300) {
            String receipt = receiptOf(json);
            if (receipt == null) {
                throw new WritebackException("WRITEBACK_MISSING_RECEIPT", status, null,
                        "台账 2xx 响应缺 receipt_no，判写回失败；幂等键 " + idempotencyKey);
            }
            return new WritebackResponse(receipt, status, false);
        }
        if (status == 409) {
            String receipt = receiptOf(json);
            if (receipt == null) {
                throw new WritebackException("WRITEBACK_MISSING_RECEIPT", status, null,
                        "台账 409 响应缺既有 receipt_no，拒绝重复创建评估；幂等键 " + idempotencyKey);
            }
            throw new WritebackException("WRITEBACK_IDEMPOTENT_CONFLICT", status, receipt,
                    "台账幂等命中，既有回执号 " + receipt + "；幂等键 " + idempotencyKey);
        }
        if (status == 400 || status == 422) {
            throw new WritebackException("WRITEBACK_BAD_REQUEST", status, null,
                    "台账写回请求被拒（" + status + "）：" + summary(body));
        }
        if (status == 401 || status == 403) {
            throw new WritebackException("WRITEBACK_UNAUTHORIZED", status, null,
                    "台账写回凭据无效（" + status + "）：" + summary(body));
        }
        if (status >= 500) {
            throw new WritebackException("WRITEBACK_SERVER_ERROR", status, null,
                    "台账服务端错误（" + status + "）：" + summary(body));
        }
        throw new WritebackException("WRITEBACK_BAD_RESPONSE", status, null,
                "台账写回返回异常状态码 " + status + "：" + summary(body));
    }

    private static JsonNode parseOrNull(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            return MAPPER.readTree(body);
        } catch (IOException e) {
            return null;
        }
    }

    static String receiptOf(JsonNode json) {
        if (json == null || !json.isObject()) {
            return null;
        }
        String direct = text(json, "receipt_no");
        if (direct == null) {
            direct = text(json, "receiptNo");
        }
        if (direct == null && json.has("data")) {
            JsonNode data = json.get("data");
            if (data != null && data.isObject()) {
                direct = text(data, "receipt_no");
                if (direct == null) {
                    direct = text(data, "receiptNo");
                }
            }
        }
        return direct == null || direct.isBlank() ? null : direct;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static String summary(String body) {
        if (body == null || body.isBlank()) {
            return "空响应体";
        }
        return body.length() > 200 ? body.substring(0, 200) + "..." : body;
    }
}
