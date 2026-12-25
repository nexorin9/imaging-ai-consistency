package com.imagingai.consistency.writeback;

import com.imagingai.consistency.state.BatchState;
import com.imagingai.consistency.state.BatchStateMachine;
import com.imagingai.consistency.state.CompensationItem;
import com.imagingai.consistency.state.StateStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** 409 幂等命中、5xx 有界重试落待补偿、定时/人工重投成功。 */
class WritebackOrchestratorTest {

    @TempDir
    Path temp;

    @Test
    void conflict409UsesExistingReceiptAndMarksWrittenBack() throws Exception {
        try (StateStore store = open("409.db")) {
            confirmedBatch(store, "B-1");
            WritebackRecord record = record("B-1");
            AtomicInteger calls = new AtomicInteger();
            WritebackSender conflictSender = r -> {
                calls.incrementAndGet();
                throw new WritebackException("WRITEBACK_IDEMPOTENT_CONFLICT", 409,
                        "RC-EXISTING", "台账已有评估");
            };
            WritebackOrchestrator orc = new WritebackOrchestrator(store, conflictSender,
                    new RetryPolicy(3, 1, 2.0));

            WritebackOrchestrator.Outcome out = orc.execute(record);
            assertTrue(out.writtenBack());
            assertTrue(out.idempotentConflict());
            assertEquals("RC-EXISTING", out.receiptNo());
            assertEquals("WRITEBACK_IDEMPOTENT_CONFLICT", out.errorCode());
            assertEquals(1, calls.get());
            assertEquals("RC-EXISTING", store.receiptNoOf(record.idempotencyKey()));
            assertEquals(BatchState.WRITTEN_BACK, store.stateOf("B-1"));
            assertEquals(0, store.countPendingCompensation());
            assertEquals("WRITEBACK_SUMMARY batch_id=B-1 retries=0 pending=0", orc.summaryLine("B-1"));
        }
    }

    @Test
    void fivexxBoundedRetriesThenPendingCompensationAndRedriveSuccess() throws Exception {
        try (StateStore store = open("5xx.db")) {
            confirmedBatch(store, "B-2");
            WritebackRecord record = record("B-2");
            AtomicInteger calls = new AtomicInteger();
            WritebackSender failing = r -> {
                calls.incrementAndGet();
                throw new WritebackException("WRITEBACK_SERVER_ERROR", 503, null, "台账 503");
            };
            WritebackOrchestrator orc = new WritebackOrchestrator(store, failing,
                    new RetryPolicy(3, 1, 2.0));

            WritebackOrchestrator.Outcome out = orc.execute(record);
            assertFalse(out.writtenBack());
            assertTrue(out.compensationPending());
            assertEquals("WRITEBACK_SERVER_ERROR", out.errorCode());
            assertEquals(3, calls.get());
            assertEquals(3, out.attempts());
            assertEquals(BatchState.PENDING_COMPENSATION, store.stateOf("B-2"));
            assertNull(store.receiptNoOf(record.idempotencyKey()));
            assertEquals(1, store.countPendingCompensation());
            assertEquals("WRITEBACK_SUMMARY batch_id=B-2 retries=3 pending=1", orc.summaryLine("B-2"));

            List<CompensationItem> pending = store.pendingCompensation(Instant.now().plusSeconds(60).toString());
            assertEquals(1, pending.size());
            assertEquals("WRITEBACK_SERVER_ERROR", pending.get(0).errorCode());
            assertEquals("台账 503", pending.get(0).reason());
            assertEquals(3, pending.get(0).retryCount());
            assertNotNull(pending.get(0).nextAttemptAt());

            AtomicInteger redriveCalls = new AtomicInteger();
            WritebackOrchestrator redrive = new WritebackOrchestrator(store,
                    r -> {
                        redriveCalls.incrementAndGet();
                        return new WritebackResponse("RC-REDONE", 200, false);
                    }, new RetryPolicy(3, 1, 2.0));

            WritebackOrchestrator.RedriveReport report = redrive.redriveDue(Instant.now().plusSeconds(60));
            assertEquals(1, report.attempted());
            assertEquals(1, report.succeeded());
            assertEquals(0, report.failed());
            assertEquals(1, redriveCalls.get());
            assertEquals("RC-REDONE", store.receiptNoOf(record.idempotencyKey()));
            assertEquals(BatchState.WRITTEN_BACK, store.stateOf("B-2"));
            assertEquals(0, store.countPendingCompensation());
            assertEquals("WRITTEN_BACK", store.allCompensation().get(0).state());
            assertEquals("WRITEBACK_SUMMARY batch_id=B-2 retries=3 pending=0", orc.summaryLine("B-2"));
        }
    }

    @Test
    void manualRedriveFailureKeepsItemAndWritesAudit() throws Exception {
        try (StateStore store = open("manual.db")) {
            confirmedBatch(store, "B-3");
            WritebackRecord record = record("B-3");
            WritebackOrchestrator failing = new WritebackOrchestrator(store,
                    r -> {
                        throw new WritebackException("WRITEBACK_TIMEOUT", "读超时");
                    }, new RetryPolicy(2, 1, 2.0));
            failing.execute(record);
            assertEquals(1, store.countPendingCompensation());

            WritebackOrchestrator redrive = new WritebackOrchestrator(store,
                    r -> {
                        throw new WritebackException("WRITEBACK_NETWORK_ERROR", "断网");
                    }, new RetryPolicy(2, 1, 2.0));
            WritebackOrchestrator.RedriveReport report = redrive.redriveManually();
            assertEquals(1, report.failed());
            assertEquals(1, store.countPendingCompensation());
            assertEquals("WRITEBACK_NETWORK_ERROR", store.allCompensation().get(0).errorCode());
            assertEquals(3, store.totalRetriesOf("B-3"));
            assertTrue(String.join("\n", store.auditOf("B-3")).contains("WRITEBACK_NETWORK_ERROR"));
        }
    }

    private StateStore open(String file) throws Exception {
        return new StateStore("jdbc:sqlite:" + temp.resolve(file));
    }

    private void confirmedBatch(StateStore store, String batchId) throws Exception {
        store.createBatch(batchId, "CT 肺结节 AI", "v3.2", 10);
        BatchStateMachine machine = new BatchStateMachine(store);
        machine.advance(batchId, BatchState.FETCHED, "取数", "取回");
        machine.advance(batchId, BatchState.DRAFT, "对拍", "草稿");
        machine.advance(batchId, BatchState.PENDING_REVIEW, "评估卡", "待确认");
        machine.advance(batchId, BatchState.CONFIRMED, "放射科医师-张", "逐条确认");
    }

    private WritebackRecord record(String batchId) {
        return WritebackRecord.of(batchId, "CT 肺结节 AI", "v3.2", "EXAM-0001",
                "CONSISTENT", "R5|R6|R7", 7, 12, "放射科医师-张", "2026-12-24T22:45:00Z");
    }
}
