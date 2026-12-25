package com.imagingai.consistency.modelgateway;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** 去标识与可审计调用元数据：请求体无患者标识 + 审计六字段齐全 + 同提示哈希稳定。 */
class AuditableModelGatewayTest {

    @TempDir
    Path temp;
    private HttpServer server;
    private final AtomicReference<String> capturedBody = new AtomicReference<>();

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void requestBodyHasNoPatientIdentifiersAndAuditHasSixFields() throws Exception {
        start(200, "{\"choices\":[{\"message\":{\"content\":\"{\\\"findings\\\":["
                + "{\\\"ai_text\\\":\\\"右下肺野\\\",\\\"report_text\\\":\\\"右下肺\\\","
                + "\\\"same_object\\\":true,\\\"reason\\\":\\\"同义归一\\\"}]}\"}}],"
                + "\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":8,\"total_tokens\":20}}");
        OpenAiCompatibleGateway raw = new OpenAiCompatibleGateway(new ModelConfig(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                "key", "audit-model", 3000, 1));
        try (ModelCallAuditStore audit = new ModelCallAuditStore(
                "jdbc:sqlite:" + temp.resolve("audit.db"))) {
            AuditableModelGateway gw = new AuditableModelGateway(raw, audit, raw::lastUsage);
            MergeRequest request = new MergeRequest("B-1", "EXAM-0001",
                    "患者张三 住院号 12345678 右下肺 8.2mm 1个 EXAM-0001 1.2.826.0.1.3680043.8.111.1",
                    "报告号 RPT-0001 右下肺野 8.0mm 1个 ACC-0001", "v1");
            MergeConclusion conclusion = gw.merge(request);
            assertEquals(request.cacheKey(), conclusion.cacheKey());

            String body = capturedBody.get();
            assertFalse(Deidentifier.containsPatientIdentifier(body), "请求体含患者标识：" + body);
            assertFalse(body.contains("张三"));
            assertFalse(body.contains("12345678"));
            assertFalse(body.contains("EXAM-0001"));
            assertFalse(body.contains("RPT-0001"));
            assertFalse(body.contains("1.2.826.0.1.3680043.8.111.1"));
            assertTrue(body.contains("右下肺"));
            assertTrue(body.contains("8.2mm"));

            List<AuditCallMetadata> rows = audit.listAll();
            assertEquals(1, rows.size());
            AuditCallMetadata m = rows.get(0);
            assertNotNull(m.requestId());
            assertEquals("audit-model", m.model());
            assertEquals(AuditableModelGateway.canonicalPromptHash(
                    new MergeRequest("B-1", "EXAM-0001", Deidentifier.attributesOnly(request.reportText()),
                            Deidentifier.attributesOnly(request.aiText()), "v1")), m.promptHash());
            assertTrue(m.latencyMs() >= 0);
            assertTrue(m.usage().contains("total_tokens"));
            assertFalse(m.degraded());
            assertNull(m.errorCode());
            assertNotNull(m.calledAt());
        }
    }

    @Test
    void promptHashIsStableForSamePrompt() {
        MergeRequest first = new MergeRequest("B-1", "EXAM-0001", "右下肺 8.2mm 1个", "右下肺野 8.0mm 1个", "v1");
        MergeRequest same = new MergeRequest("B-2", "EXAM-0002", "右下肺 8.2mm 1个 ", "右下肺野 8.0mm 1个", "v1");
        MergeRequest changed = new MergeRequest("B-1", "EXAM-0001", "左下肺 8.2mm 1个", "右下肺野 8.0mm 1个", "v1");
        assertEquals(AuditableModelGateway.canonicalPromptHash(first),
                AuditableModelGateway.canonicalPromptHash(same));
        assertNotEquals(AuditableModelGateway.canonicalPromptHash(first),
                AuditableModelGateway.canonicalPromptHash(changed));
    }

    @Test
    void failedCallIsAlsoAuditedWithDegradedFlag() throws Exception {
        start(500, "{\"error\":\"upstream\"}");
        OpenAiCompatibleGateway raw = new OpenAiCompatibleGateway(new ModelConfig(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                "key", "audit-model", 3000, 0));
        try (ModelCallAuditStore audit = new ModelCallAuditStore(
                "jdbc:sqlite:" + temp.resolve("audit-fail.db"))) {
            AuditableModelGateway gw = new AuditableModelGateway(raw, audit, raw::lastUsage);
            assertThrows(ModelGatewayException.class, () -> gw.merge(new MergeRequest(
                    "B-1", "EXAM-0001", "右下肺 8.2mm", "右下肺野 8.0mm", "v1")));
            assertEquals(1, audit.count());
            AuditCallMetadata m = audit.listAll().get(0);
            assertTrue(m.degraded());
            assertEquals("MODEL_PROTOCOL", m.errorCode());
        }
    }

    private void start(int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }
}
