package com.imagingai.consistency.writeback;

import com.imagingai.consistency.state.BatchState;
import com.imagingai.consistency.state.BatchStateMachine;
import com.imagingai.consistency.state.StateStore;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 写回失败恢复演练：断网 / 固定延迟（超时）/ 固定 5xx 三态走真实 HTTP 客户端，
 * 断言批次落「待补偿」、评估表与卡片标「未写回」、告警进群消息流、补偿后队列可清空。
 */
class WritebackFailureDrillTest {

    /** 故障注入开关：仅测试层存在，产品代码不含任何故障注入分支。 */
    enum FaultMode {
        DISCONNECT, FIXED_DELAY, FIXED_5XX
    }

    @TempDir
    Path temp;

    @ParameterizedTest
    @EnumSource(FaultMode.class)
    void threeFaultModesEndInPendingCompensationWithAlertsAndRecover(FaultMode mode) throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/api/v1/model-evaluations", exchange -> {
            attempts.incrementAndGet();
            if (mode == FaultMode.DISCONNECT) {
                exchange.close();
                return;
            }
            if (mode == FaultMode.FIXED_DELAY) {
                try {
                    Thread.sleep(700);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                exchange.close();
                return;
            }
            byte[] bytes = "{\"error\":\"fixed 5xx\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(500, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort();
            WritebackConfig config = new WritebackConfig(url, "drill-token", 200);
            WritebackRecord record = WritebackRecord.of("B-1", "CT 肺结节 AI", "v3.2",
                    "EXAM-0001", "CONSISTENT", "R5|R6|R7", 7, 12,
                    "放射科医师-张", "2026-12-24T22:50:00Z");
            Path outDir = temp.resolve(mode.name().toLowerCase());
            String expectedCode = switch (mode) {
                case DISCONNECT -> "WRITEBACK_NETWORK_ERROR";
                case FIXED_DELAY -> "WRITEBACK_TIMEOUT";
                case FIXED_5XX -> "WRITEBACK_SERVER_ERROR";
            };
            try (StateStore store = new StateStore("jdbc:sqlite:" + temp.resolve(mode + ".db"))) {
                confirmedBatch(store, "B-1");
                WritebackOrchestrator orc = new WritebackOrchestrator(store,
                        new ModelEvalWritebackClient(config)::post, new RetryPolicy(3, 1, 2.0));

                WritebackOrchestrator.Outcome out = orc.execute(record);
                assertFalse(out.writtenBack(), mode.name());
                assertTrue(out.compensationPending(), mode.name());
                assertEquals(expectedCode, out.errorCode(), mode.name());
                assertEquals(3, out.attempts(), mode.name());
                assertEquals(3, attempts.get(), mode.name());
                assertEquals(BatchState.PENDING_COMPENSATION, store.stateOf("B-1"), mode.name());
                assertNull(store.receiptNoOf(record.idempotencyKey()), mode.name());

                WritebackAlertCard card = WritebackAlertCard.of("B-1", out.errorCode(),
                        "演练故障 " + mode.name(), out.attempts(), store.countPendingCompensation());
                WritebackAlertWriter.write(outDir, card);
                String table = Files.readString(outDir.resolve("writeback-assessment.csv"), StandardCharsets.UTF_8);
                String assessmentCard = Files.readString(outDir.resolve("card.json"), StandardCharsets.UTF_8);
                String alertCard = Files.readString(outDir.resolve("alert-card.json"), StandardCharsets.UTF_8);
                String messageStream = Files.readString(outDir.resolve("message-stream.jsonl"), StandardCharsets.UTF_8);
                assertTrue(table.contains("未写回") && table.contains(expectedCode), mode.name());
                assertFalse(table.contains("已写回"), mode.name());
                assertTrue(assessmentCard.contains("\"writeback_status\":\"未写回\""), mode.name());
                assertTrue(alertCard.contains("\"kind\":\"ALERT\"") && alertCard.contains(expectedCode), mode.name());
                assertEquals(alertCard.strip(), messageStream.strip(), mode.name());

                // 故障恢复后补偿重投成功，演练结束清空补偿队列
                WritebackOrchestrator recovered = new WritebackOrchestrator(store,
                        r -> new WritebackResponse("RC-RECOVERED", 200, false),
                        new RetryPolicy(3, 1, 2.0));
                WritebackOrchestrator.RedriveReport report = recovered.redriveDue(Instant.now().plusSeconds(60));
                assertEquals(1, report.succeeded(), mode.name());
                assertEquals(BatchState.WRITTEN_BACK, store.stateOf("B-1"), mode.name());
                assertEquals("RC-RECOVERED", store.receiptNoOf(record.idempotencyKey()), mode.name());
                store.clearCompensationQueue();
                assertEquals(0, store.countPendingCompensation(), mode.name());
                assertTrue(store.allCompensation().isEmpty(), mode.name());
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void alertCardAlwaysStatesNotWrittenBackWithoutSuccessWord() {
        WritebackAlertCard card = WritebackAlertCard.of("B-9", "WRITEBACK_TIMEOUT", "读超时", 3, 1);
        assertEquals("未写回", card.writebackStatus());
        assertTrue(card.assessmentRow().contains("未写回"));
        assertTrue(card.toJson().contains("\"writeback_status\":\"未写回\""));
        assertFalse(card.toJson().contains("已写回"));
    }

    private void confirmedBatch(StateStore store, String batchId) throws Exception {
        store.createBatch(batchId, "CT 肺结节 AI", "v3.2", 10);
        BatchStateMachine machine = new BatchStateMachine(store);
        machine.advance(batchId, BatchState.FETCHED, "取数", "取回");
        machine.advance(batchId, BatchState.DRAFT, "对拍", "草稿");
        machine.advance(batchId, BatchState.PENDING_REVIEW, "评估卡", "待确认");
        machine.advance(batchId, BatchState.CONFIRMED, "放射科医师-张", "逐条确认");
    }
}
