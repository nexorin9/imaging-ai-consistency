package com.imagingai.consistency.state;

import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 幂等与并发保护：本地按键串行锁 + state.db 唯一索引双保险。
 *
 * <p>三条保证：① 同批次指令重复下达复用已有批次，不新建、不重复取数；
 * ② IM 回调按 event_id 去重，重复投递不产生第二次状态跃迁；
 * ③ 同幂等键并发写回时只有一个请求到达台账。</p>
 */
public final class IdempotencyGuard {

    private final StateStore store;
    private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();

    public IdempotencyGuard(StateStore store) {
        this.store = store;
    }

    /** 计算并登记 batch_id + model_version + exam_no 幂等键；重复登记返回 false。 */
    public boolean register(String batchId, String modelVersion, String examNo) throws SQLException {
        IdempotencyKey key = IdempotencyKey.of(batchId, modelVersion, examNo);
        synchronized (lockFor("key:" + key.value())) {
            return store.registerIdempotencyKey(key.value(), batchId, modelVersion, examNo);
        }
    }

    public boolean exists(String batchId, String modelVersion, String examNo) throws SQLException {
        return store.hasIdempotencyKey(IdempotencyKey.of(batchId, modelVersion, examNo).value());
    }

    /**
     * 批次重复下达：同批次已存在则直接返回原批次号，不新建批次、不重复取数；
     * 仅首次下达时执行 fetchAndRun。
     */
    public String dispatchBatch(String batchId, String modelName, String modelVersion,
                                int plannedCount, Runnable fetchAndRun) throws SQLException {
        String batchLockKey = "batch:" + IdempotencyKey.batchKey(batchId, modelVersion);
        synchronized (lockFor(batchLockKey)) {
            if (store.batchExists(batchId)) {
                return batchId;
            }
            store.createBatch(batchId, modelName, modelVersion, plannedCount);
            if (fetchAndRun != null) {
                fetchAndRun.run();
            }
            return batchId;
        }
    }

    /** IM 回调去重：仅首次 event_id 执行动作，重复投递直接丢弃。 */
    public boolean acceptEvent(String eventId, String batchId, Runnable onFirstAccept)
            throws SQLException {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("event_id 不得为空");
        }
        synchronized (lockFor("event:" + eventId)) {
            if (!store.acceptCallbackEvent(eventId, batchId)) {
                return false;
            }
            if (onFirstAccept != null) {
                onFirstAccept.run();
            }
            return true;
        }
    }

    /** 取已登记的回执号；幂等重放时返回原回执，不重复出站。 */
    public String receiptOf(String batchId, String modelVersion, String examNo) throws SQLException {
        String key = IdempotencyKey.of(batchId, modelVersion, examNo).value();
        synchronized (lockFor("writeback:" + key)) {
            return store.receiptNoOf(key);
        }
    }

    /**
     * 同键写回并发保护：本地锁保证单进程只有一个请求到达台账，
     * writeback_receipts.idempotency_key UNIQUE 保证跨进程/重启后仍不产生第二份写回。
     *
     * @return true=本次为首次写回；false=已写过，直接复用原回执
     */
    public boolean writeBackOnce(String batchId, String modelVersion, String examNo,
                                 Supplier<String> outbound) throws SQLException {
        String key = IdempotencyKey.of(batchId, modelVersion, examNo).value();
        synchronized (lockFor("writeback:" + key)) {
            if (store.hasReceipt(key)) {
                return false;
            }
            String receiptNo = outbound.get();
            if (receiptNo == null || receiptNo.isBlank()) {
                throw new IllegalStateException("台账写回未返回回执号，拒绝登记成功回执");
            }
            store.insertReceipt("RC-" + UUID.randomUUID(), batchId, examNo, key,
                    receiptNo, "CONFIRMED");
            return true;
        }
    }

    private Object lockFor(String key) {
        return locks.computeIfAbsent(key, k -> new Object());
    }
}
