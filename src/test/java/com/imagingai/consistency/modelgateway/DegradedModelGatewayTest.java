package com.imagingai.consistency.modelgateway;

import com.imagingai.consistency.binding.BindingOutcome;
import com.imagingai.consistency.metrics.BatchMetrics;
import com.imagingai.consistency.metrics.MetricsEngine;
import com.imagingai.consistency.metrics.PlannedDenominator;
import com.imagingai.consistency.model.DimensionVerdict;
import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.Verdict;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** 模型四类错误码与降级路径：四条降级 + 主路径仍出结论 + 降级前后分母与公式不变。 */
class DegradedModelGatewayTest {

    private HttpServer server;
    private final AtomicInteger hits = new AtomicInteger();

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void timeoutRetriesThenDegrades() throws Exception {
        start(200, "{}", 600);
        DegradedModelGateway gw = degraded(2, 120);
        DegradedMergeResult r = gw.mergeWithDegradation(sample("右下肺", "右下肺野"));
        assertTrue(r.degraded());
        assertEquals("MODEL_TIMEOUT", r.errorCode());
        assertEquals(2, r.retryCount());
        assertEquals(3, hits.get());
        assertEquals("右下肺", r.conclusion().canonicalSite());
        assertEquals(1, gw.degradedCount());
        assertTrue(gw.summary().contains("MODEL_TIMEOUT=1"));
    }

    @Test
    void unreachableDegradesDirectlyWithoutRetry() throws Exception {
        start(200, "{}", 0);
        server.stop(0); // 端口关闭，模拟不可达
        DegradedModelGateway gw = degraded(2, 500);
        DegradedMergeResult r = gw.mergeWithDegradation(sample("右下肺", "右下肺野"));
        assertTrue(r.degraded());
        assertEquals("MODEL_UNREACHABLE", r.errorCode());
        assertEquals(0, r.retryCount());
        assertEquals("右下肺", r.conclusion().canonicalSite());
    }

    @Test
    void protocolErrorLogsStatusAndSummaryThenDegrades() throws Exception {
        start(503, "{\"error\":\"upstream overloaded\"}", 0);
        DegradedModelGateway gw = degraded(2, 1000);
        DegradedMergeResult r = gw.mergeWithDegradation(sample("右下肺", "右下肺野"));
        assertTrue(r.degraded());
        assertEquals("MODEL_PROTOCOL", r.errorCode());
        assertEquals(0, r.retryCount());
        assertTrue(r.rawResponseSummary().contains("503"));
        assertTrue(r.rawResponseSummary().contains("upstream overloaded"));
    }

    @Test
    void schemaErrorRetriesOnceThenDegradesAndUnmatchedGoesToReview() throws Exception {
        start(200, chatResponse("{\"findings\":\"bad\"}"), 0);
        DegradedModelGateway gw = degraded(2, 1000);
        DegradedMergeResult r = gw.mergeWithDegradation(sample("右下肺", "纵隔占位"));
        assertTrue(r.degraded());
        assertEquals("MODEL_SCHEMA", r.errorCode());
        assertEquals(1, r.retryCount());
        assertEquals(2, hits.get());
        assertEquals("需人工判定", r.conclusion().canonicalSite());
    }

    @Test
    void degradationKeepsMainPathAndDenominatorAndFormulaIdentical() throws Exception {
        start(200, "{}", 600); // 全部超时降级
        DegradedModelGateway gw = degraded(0, 80);
        List<Verdict> normal = new ArrayList<>();
        List<Verdict> degradedVerdicts = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            DegradedMergeResult r = gw.mergeWithDegradation(sample("右下肺", "右下肺野"));
            assertTrue(r.degraded());
            OverallVerdict overall = "需人工判定".equals(r.conclusion().canonicalSite())
                    ? OverallVerdict.NEEDS_REVIEW : OverallVerdict.CONSISTENT;
            degradedVerdicts.add(verdict("V" + i, overall));
            normal.add(verdict("V" + i, i <= 8 ? OverallVerdict.CONSISTENT : OverallVerdict.PARTIAL));
        }
        assertEquals(10, gw.degradedCount());
        assertEquals(10, degradedVerdicts.size());
        assertTrue(gw.summary().contains("MODEL_TIMEOUT=10"));

        MetricsEngine engine = new MetricsEngine();
        PlannedDenominator planned = PlannedDenominator.fromOrder(50, "群内指令 B-1");
        BatchMetrics before = engine.calculate("B-1", planned, normal, List.of(), Map.of());
        BatchMetrics after = engine.calculate("B-1", planned, degradedVerdicts, List.of(), Map.of());
        assertEquals(before.plannedCount(), after.plannedCount());
        assertEquals(50, after.plannedCount());
        assertEquals(before.formula(), after.formula());
        assertEquals(MetricsEngine.FORMULA, after.formula());
        assertNotEquals(before.consistentCount(), after.consistentCount());
    }

    private DegradedModelGateway degraded(int timeoutRetries, long timeoutMs) {
        return new DegradedModelGateway(new OpenAiCompatibleGateway(new ModelConfig(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                "key", "test-model", timeoutMs, timeoutRetries)), timeoutRetries);
    }

    private static MergeRequest sample(String report, String ai) {
        return new MergeRequest("B-1", "EXAM-0001", report, ai, "v1");
    }

    private static Verdict verdict(String id, OverallVerdict overall) {
        return new Verdict(id, "B-1", "EXAM-" + id, "v3.2", "<EXAMPLE_LOT>",
                overall, DimensionVerdict.CONSISTENT, DimensionVerdict.CONSISTENT,
                DimensionVerdict.CONSISTENT, 0.2, 1.0, List.of("R5|R6|R7"),
                null, "note", "右下肺", "report.txt", 1, "右下肺野", "ai.csv", 2);
    }

    private void start(int status, String body, int delayMs) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            hits.incrementAndGet();
            if (delayMs > 0) {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    private static String chatResponse(String content) throws IOException {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var root = mapper.createObjectNode();
        root.putArray("choices").addObject().putObject("message").put("content", content);
        return mapper.writeValueAsString(root);
    }
}
