package com.imagingai.consistency.modelgateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** 模型网关协议兼容单测：请求体形状、Bearer 头、结构校验通过与失败、缺配置启动失败。 */
class OpenAiCompatibleGatewayTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private HttpServer server;
    private final AtomicReference<String> capturedBody = new AtomicReference<>();
    private final AtomicReference<String> capturedAuth = new AtomicReference<>();
    private final AtomicReference<String> capturedPath = new AtomicReference<>();

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void requestShapeAndBearerAndValidSchemaPass() throws Exception {
        start(200, chatResponse("{\"findings\":[{\"ai_text\":\"右下肺野\",\"report_text\":\"右下肺\","
                + "\"same_object\":true,\"reason\":\"同义部位归一到 T-D4003\"}]}"));
        MergeRequest request = new MergeRequest("B-1", "EXAM-0001", "右下肺", "右下肺野", "v1");
        OpenAiCompatibleGateway gw = gateway();
        MergeConclusion result = gw.merge(request);

        assertEquals("/v1/chat/completions", capturedPath.get());
        assertEquals("Bearer test-model-key", capturedAuth.get());
        JsonNode body = MAPPER.readTree(capturedBody.get());
        assertEquals("test-model", body.get("model").asText());
        assertEquals("json_object", body.get("response_format").get("type").asText());
        assertEquals(2, body.get("messages").size());
        assertTrue(body.get("messages").get(1).get("content").asText().contains("右下肺"));
        assertFalse(body.toString().contains("patient_name"));

        assertEquals(request.cacheKey(), result.cacheKey());
        assertEquals("右下肺", result.canonicalSite());
        assertEquals("同义部位归一到 T-D4003", result.reason());
        assertEquals("test-model", result.modelName());
        assertEquals(request.promptHash(), result.promptHash());
        assertEquals(1, gw.callCount());
    }

    @Test
    void invalidSchemaIsRejected() {
        ModelGatewayException missing = assertThrows(ModelGatewayException.class,
                () -> MergeShape.parse("{\"findings\":[{\"ai_text\":\"右下肺\",\"same_object\":true}]}"));
        assertEquals("MODEL_SCHEMA", missing.errorCode());

        ModelGatewayException wrongType = assertThrows(ModelGatewayException.class,
                () -> MergeShape.parse("{\"findings\":[{\"ai_text\":\"右下肺\","
                        + "\"report_text\":\"右下肺野\",\"same_object\":\"yes\",\"reason\":\"r\"}]}"));
        assertEquals("MODEL_SCHEMA", wrongType.errorCode());

        ModelGatewayException overreach = assertThrows(ModelGatewayException.class,
                () -> MergeShape.parse("{\"findings\":[{\"ai_text\":\"右下肺\","
                        + "\"report_text\":\"右下肺野\",\"same_object\":true,\"reason\":\"r\"}],"
                        + "\"consistency_rate\":0.99}"));
        assertEquals("MODEL_PROTOCOL", overreach.errorCode());
    }

    @Test
    void timeoutAndProtocolFailureAreExplicit() throws Exception {
        start(500, "{\"error\":\"upstream\"}");
        ModelGatewayException protocol = assertThrows(ModelGatewayException.class,
                () -> gateway().merge(sample()));
        assertEquals("MODEL_PROTOCOL", protocol.errorCode());
        assertTrue(protocol.getMessage().contains("500"));

        server.stop(0);
        ModelGatewayException unreachable = assertThrows(ModelGatewayException.class,
                () -> gateway().merge(sample()));
        assertEquals("MODEL_UNREACHABLE", unreachable.errorCode());
    }

    @Test
    void timeoutIsExplicitAndNotRetried() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try {
                Thread.sleep(600);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        OpenAiCompatibleGateway gw = new OpenAiCompatibleGateway(new ModelConfig(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                "key", "m", 120, 2));
        ModelGatewayException ex = assertThrows(ModelGatewayException.class, () -> gw.merge(sample()));
        assertEquals("MODEL_TIMEOUT", ex.errorCode());
        assertEquals(1, gw.callCount());
    }

    @Test
    void missingConfigurationFailsStartup() {
        assertThrows(IllegalStateException.class, () -> ModelConfig.fromEnv(key -> null));
        ModelConfig cfg = ModelConfig.fromEnv(env(java.util.Map.of(
                "CF_MODEL_BASE_URL", "http://127.0.0.1:8080/v1",
                "CF_MODEL_API_KEY", "k",
                "CF_MODEL_NAME", "m",
                "CF_MODEL_TIMEOUT_MS", "3000",
                "CF_MODEL_MAX_RETRIES", "2")));
        assertEquals("http://127.0.0.1:8080/v1", cfg.baseUrl());
        assertEquals(2, cfg.maxRetries());
    }

    private OpenAiCompatibleGateway gateway() {
        return new OpenAiCompatibleGateway(new ModelConfig(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                "test-model-key", "test-model", 3000, 2));
    }

    private static MergeRequest sample() {
        return new MergeRequest("B-1", "EXAM-0001", "右下肺", "右下肺野", "v1");
    }

    private static java.util.function.Function<String, String> env(java.util.Map<String, String> map) {
        return map::get;
    }

    private void start(int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            capturedPath.set(exchange.getRequestURI().getPath());
            capturedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    private static String chatResponse(String content) throws IOException {
        ObjectNode root = MAPPER.createObjectNode();
        ArrayNode choices = root.putArray("choices");
        ObjectNode choice = choices.addObject();
        choice.putObject("message").put("content", content);
        return MAPPER.writeValueAsString(root);
    }
}
