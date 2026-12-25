package com.imagingai.consistency.writeback;

import com.imagingai.consistency.state.BatchState;
import com.imagingai.consistency.state.BatchStateMachine;
import com.imagingai.consistency.state.CompensationItem;
import com.imagingai.consistency.state.StateStore;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 写回编排：409 幂等命中取回既有回执、5xx/超时指数退避有界重试、
 * 仍失败落「待补偿」队列并支持定时/人工重投，重试次数进批跑摘要。
 */
public final class WritebackOrchestrator {

    private final StateStore store;
    private final WritebackSender sender;
    private final RetryPolicy policy;
    private final BatchStateMachine machine;

    public WritebackOrchestrator(StateStore store, WritebackConfig config) {
        this(store, new ModelEvalWritebackClient(config)::post, RetryPolicy.DEFAULT);
    }

    public WritebackOrchestrator(StateStore store, WritebackSender sender, RetryPolicy policy) {
        this.store = store;
        this.sender = sender;
        this.policy = policy;
        this.machine = new BatchStateMachine(store);
    }

    public Outcome execute(WritebackRecord record) throws SQLException {
        String key = record.idempotencyKey();
        String known = store.receiptNoOf(key);
        if (known != null) {
            return Outcome.written(known, 0, true, null);
        }
        int attempts = 0;
        for (int attempt = 1; attempt <= policy.maxAttempts(); attempt++) {
            attempts = attempt;
            try {
                WritebackResponse response = sender.send(record);
                complete(record, response.receiptNo(), "台账写回成功，回执号 " + response.receiptNo());
                return Outcome.written(response.receiptNo(), attempts, false, null);
            } catch (WritebackException e) {
                if (e.isIdempotentConflict() && e.existingReceiptNo() != null) {
                    complete(record, e.existingReceiptNo(),
                            "409 幂等命中，取既有回执号 " + e.existingReceiptNo());
                    return Outcome.written(e.existingReceiptNo(), attempts, true, e.errorCode());
                }
                if (e.isRetryable() && attempt < policy.maxAttempts()) {
                    sleep(policy.delayMs(attempt));
                    continue;
                }
                enqueueAndMark(record, attempts, e.errorCode(), e.getMessage());
                return Outcome.pending(attempts, e.errorCode());
            }
        }
        throw new IllegalStateException("写回循环未产生结果：" + key);
    }

    /** 定时重投：扫描 next_attempt_at <= now 的待补偿项；成功转已写回，失败留队并记审计。 */
    public RedriveReport redriveDue(Instant now) throws SQLException {
        return redrive(store.pendingCompensation(now.toString()), "补偿定时重投");
    }

    /** 人工在群卡上重试：可忽略下次重投时间立即重投所有待补偿项。 */
    public RedriveReport redriveManually() throws SQLException {
        List<CompensationItem> pending = store.allCompensation().stream()
                .filter(i -> "PENDING_COMPENSATION".equals(i.state()))
                .toList();
        return redrive(pending, "人工重试");
    }

    /** 批跑摘要固定字段：重试次数与待补偿条数。 */
    public String summaryLine(String batchId) throws SQLException {
        return "WRITEBACK_SUMMARY batch_id=" + batchId
                + " retries=" + store.totalRetriesOf(batchId)
                + " pending=" + store.countPendingCompensationForBatch(batchId);
    }

    private RedriveReport redrive(List<CompensationItem> items, String actor) throws SQLException {
        int succeeded = 0;
        int failed = 0;
        for (CompensationItem item : items) {
            WritebackRecord record = WritebackRecord.fromJson(item.payload());
            try {
                WritebackResponse response = sender.send(record);
                complete(record, response.receiptNo(),
                        actor + "成功，回执号 " + response.receiptNo());
                store.updateCompensation(item.idemKey(), "WRITTEN_BACK",
                        "回执号 " + response.receiptNo(), item.retryCount(),
                        Instant.now().toString(), "WRITTEN_BACK");
                succeeded++;
            } catch (WritebackException e) {
                String receipt = e.isIdempotentConflict() ? e.existingReceiptNo() : null;
                if (receipt != null) {
                    complete(record, receipt, actor + "409 幂等命中，回执号 " + receipt);
                    store.updateCompensation(item.idemKey(), e.errorCode(),
                            "回执号 " + receipt, item.retryCount(),
                            Instant.now().toString(), "WRITTEN_BACK");
                    succeeded++;
                } else {
                    int retries = item.retryCount() + 1;
                    String next = Instant.now().plusMillis(policy.delayMs(Math.max(1, retries))).toString();
                    store.updateCompensation(item.idemKey(), e.errorCode(), e.getMessage(),
                            retries, next, "PENDING_COMPENSATION");
                    store.writeAudit(record.batchId(), BatchState.PENDING_COMPENSATION,
                            BatchState.PENDING_COMPENSATION, false, actor,
                            e.errorCode() + "：" + e.getMessage());
                    failed++;
                }
            }
        }
        return new RedriveReport(items.size(), succeeded, failed);
    }

    private void complete(WritebackRecord record, String receiptNo, String note) throws SQLException {
        saveReceipt(record, receiptNo);
        advanceIfAllowed(record.batchId(), BatchState.WRITTEN_BACK, "台账写回", note);
    }

    private void enqueueAndMark(WritebackRecord record, int attempts, String errorCode, String reason)
            throws SQLException {
        long delay = policy.delayMs(Math.max(1, attempts));
        String next = Instant.now().plusMillis(Math.max(delay, 1)).toString();
        store.enqueueCompensation(record.idempotencyKey(), record.batchId(), record.examNo(),
                record.toJson(), errorCode, reason, attempts, next);
        advanceIfAllowed(record.batchId(), BatchState.PENDING_COMPENSATION, "台账写回",
                errorCode + "：写回失败落待补偿（已尝试 " + attempts + " 次）");
        store.writeAudit(record.batchId(), BatchState.PENDING_COMPENSATION,
                BatchState.PENDING_COMPENSATION, false, "台账写回",
                errorCode + "：" + reason);
    }

    private void advanceIfAllowed(String batchId, BatchState target, String actor, String note)
            throws SQLException {
        if (store.batchExists(batchId) && store.stateOf(batchId).canTransitionTo(target)) {
            machine.advance(batchId, target, actor, note);
        }
    }

    private void saveReceipt(WritebackRecord record, String receiptNo) throws SQLException {
        String key = record.idempotencyKey();
        if (store.receiptNoOf(key) == null) {
            store.insertReceipt("RC-" + UUID.randomUUID(), record.batchId(), record.examNo(),
                    key, receiptNo, record.verdict());
        }
    }

    private static void sleep(long ms) {
        if (ms <= 0) {
            return;
        }
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public record Outcome(boolean writtenBack, String receiptNo, int attempts,
                          String errorCode, boolean compensationPending, boolean idempotentConflict) {
        static Outcome written(String receipt, int attempts, boolean conflict, String code) {
            return new Outcome(true, receipt, attempts, code, false, conflict);
        }

        static Outcome pending(int attempts, String code) {
            return new Outcome(false, null, attempts, code, true, false);
        }
    }

    public record RedriveReport(int attempted, int succeeded, int failed) {
    }
}
