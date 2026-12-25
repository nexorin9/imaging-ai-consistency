package com.imagingai.consistency.writeback;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.imagingai.consistency.state.StateStore;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** 台账写回客户端：真实 HTTP POST 字段规范、凭据环境变量、回执落库与错误映射。 */
class ModelEvalWritebackClientTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String[] FIELDS = {
            "batch_id", "model_name", "model_version", "exam_no", "verdict", "basis_text",
            "consistency_rate", "numerator", "denominator", "reviewed_by", "reviewed_at",
            "idempotency_key"
    };

    @TempDir
    Path temp;

    @Test
    void successSendsAllFieldsEnvBearerAndPersistsReceipt() throws Exception {
        AtomicReference<String> capturedBody = new AtomicReference<>();
        AtomicReference<String> capturedAuth = new AtomicReference<>();
        AtomicReference<String> capturedKey = new AtomicReference<>();
        AtomicReference<String> capturedPath = new AtomicReference<>();
        HttpServer server = stub((exchange, body) -> {
            capturedBody.set(body);
            capturedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            capturedKey.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
            capturedPath.set(exchange.getRequestURI().getPath());
            return "{\"receipt_no\":\"RC-9001\"}";
        }, 200);
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            WritebackConfig cfg = WritebackConfig.fromEnv(Map.of(
                    "CF_MODEL_EVAL_BASE_URL", base,
                    "CF_MODEL_EVAL_TOKEN", "env-secret-token",
                    "CF_MODEL_EVAL_TIMEOUT_MS", "3000")::get);
            try (StateStore store = new StateStore("jdbc:sqlite:" + temp.resolve("wb.db"))) {
                WritebackRecord record = WritebackRecord.of("B-1", "CT 肺结节 AI", "v3.2",
                        "EXAM-0001", "CONSISTENT", "R5|R6|R7", 7, 12,
                        "放射科医师-张", "2026-12-24T22:40:00Z");
                WritebackResponse response = new WritebackService(cfg, store).writeBack(record);

                assertEquals("RC-9001", response.receiptNo());
                assertEquals("/api/v1/model-evaluations", capturedPath.get());
                assertEquals("Bearer env-secret-token", capturedAuth.get());
                assertEquals("B-1|v3.2|EXAM-0001", capturedKey.get());
                assertEquals("RC-9001", store.receiptNoOf(record.idempotencyKey()));

                JsonNode node = MAPPER.readTree(capturedBody.get());
                for (String field : FIELDS) {
                    assertFalse(node.get(field) == null || node.get(field).isNull(), "缺字段 " + field);
                }
                assertEquals("B-1", node.get("batch_id").asText());
                assertEquals("CT 肺结节 AI", node.get("model_name").asText());
                assertEquals("v3.2", node.get("model_version").asText());
                assertEquals("EXAM-0001", node.get("exam_no").asText());
                assertEquals("CONSISTENT", node.get("verdict").asText());
                assertEquals("R5|R6|R7", node.get("basis_text").asText());
                assertEquals(7, node.get("numerator").asInt());
                assertEquals(12, node.get("denominator").asInt());
                assertEquals((double) 7 / 12, node.get("consistency_rate").asDouble(), 0.0);
                assertEquals("放射科医师-张", node.get("reviewed_by").asText());
                assertEquals("2026-12-24T22:40:00Z", node.get("reviewed_at").asText());
                assertEquals("B-1|v3.2|EXAM-0001", node.get("idempotency_key").asText());

                // 同键重放不再产生第二次出站
                WritebackResponse replay = new WritebackService(cfg, store).writeBack(record);
                assertEquals("RC-9001", replay.receiptNo());
                assertTrue(replay.idempotentConflict());
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void missingReceiptIsFailureNotSuccess() throws Exception {
        HttpServer server = stub((exchange, body) -> "{\"status\":\"accepted\"}", 200);
        try {
            WritebackConfig cfg = configOf(server);
            try (StateStore store = new StateStore("jdbc:sqlite:" + temp.resolve("missing.db"))) {
                WritebackException ex = assertThrows(WritebackException.class,
                        () -> new WritebackService(cfg, store).writeBack(record()));
                assertEquals("WRITEBACK_MISSING_RECEIPT", ex.errorCode());
                assertNull(store.receiptNoOf(record().idempotencyKey()));
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void unauthorizedAndServerErrorMapToRegisteredCodes() throws Exception {
        HttpServer unauthorized = stub((exchange, body) -> "{\"error\":\"bad token\"}", 401);
        try {
            WritebackConfig cfg = configOf(unauthorized);
            try (StateStore store = new StateStore("jdbc:sqlite:" + temp.resolve("401.db"))) {
                WritebackException ex = assertThrows(WritebackException.class,
                        () -> new WritebackService(cfg, store).writeBack(record()));
                assertEquals("WRITEBACK_UNAUTHORIZED", ex.errorCode());
                assertEquals(401, ex.statusCode());
                assertNull(store.receiptNoOf(record().idempotencyKey()));
            }
        } finally {
            unauthorized.stop(0);
        }

        HttpServer serverError = stub((exchange, body) -> "{\"error\":\"down\"}", 503);
        try {
            WritebackConfig cfg = configOf(serverError);
            try (StateStore store = new StateStore("jdbc:sqlite:" + temp.resolve("503.db"))) {
                WritebackException ex = assertThrows(WritebackException.class,
                        () -> new WritebackService(cfg, store).writeBack(record()));
                assertEquals("WRITEBACK_SERVER_ERROR", ex.errorCode());
                assertEquals(503, ex.statusCode());
                assertTrue(ex.isRetryable());
                assertNull(store.receiptNoOf(record().idempotencyKey()));
            }
        } finally {
            serverError.stop(0);
        }
    }

    @Test
    void badRequestAndConflictMapWithExistingReceipt() throws Exception {
        HttpServer bad = stub((exchange, body) -> "{\"error\":\"invalid field\"}", 400);
        try {
            WritebackConfig cfg = configOf(bad);
            WritebackException ex = assertThrows(WritebackException.class,
                    () -> new ModelEvalWritebackClient(cfg).post(record()));
            assertEquals("WRITEBACK_BAD_REQUEST", ex.errorCode());
        } finally {
            bad.stop(0);
        }
        HttpServer conflict = stub((exchange, body) -> "{\"receipt_no\":\"RC-EXISTING\"}", 409);
        try {
            WritebackConfig cfg = configOf(conflict);
            try (StateStore store = new StateStore("jdbc:sqlite:" + temp.resolve("409.db"))) {
                WritebackResponse res = new WritebackService(cfg, store).writeBack(record());
                assertEquals("RC-EXISTING", res.receiptNo());
                assertEquals(409, res.status());
                assertTrue(res.idempotentConflict());
                assertEquals("RC-EXISTING", store.receiptNoOf(record().idempotencyKey()));
            }
        } finally {
            conflict.stop(0);
        }
    }

    @Test
    void configRequiresEnvCredentials() {
        assertThrows(IllegalStateException.class, () -> WritebackConfig.fromEnv(Map.<String, String>of()::get));
        assertThrows(IllegalStateException.class, () -> WritebackConfig.fromEnv(Map.of(
                "CF_MODEL_EVAL_BASE_URL", "http://127.0.0.1:1")::get));
    }

    private WritebackRecord record() {
        return WritebackRecord.of("B-1", "CT 肺结节 AI", "v3.2", "EXAM-0001",
                "CONSISTENT", "R5|R6|R7", 7, 12, "放射科医师-张", "2026-12-24T22:40:00Z");
    }

    private WritebackConfig configOf(HttpServer server) {
        return new WritebackConfig("http://127.0.0.1:" + server.getAddress().getPort(),
                "env-token", 3000);
    }

    @FunctionalInterface
    private interface Handler {
        String handle(com.sun.net.httpserver.HttpExchange exchange, String body) throws IOException;
    }

    private static HttpServer stub(Handler handler, int status) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String responseBody = handler.handle(exchange, body);
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        return server;
    }
}
