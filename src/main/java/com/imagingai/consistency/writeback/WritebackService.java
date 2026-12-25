package com.imagingai.consistency.writeback;

import com.imagingai.consistency.state.StateStore;

import java.sql.SQLException;
import java.util.UUID;

/**
 * 写回编排：调用真实 HTTP 客户端并把回执号落 state.db；
 * 已存在回执时直接复用，不产生第二次出站。
 */
public final class WritebackService {

    private final WritebackConfig config;
    private final StateStore store;
    private final ModelEvalWritebackClient client;

    public WritebackService(WritebackConfig config, StateStore store) {
        this(config, store, new ModelEvalWritebackClient(config));
    }

    public WritebackService(WritebackConfig config, StateStore store, ModelEvalWritebackClient client) {
        this.config = config;
        this.store = store;
        this.client = client;
    }

    public WritebackResponse writeBack(WritebackRecord record) throws SQLException {
        String key = record.idempotencyKey();
        String known = store.receiptNoOf(key);
        if (known != null) {
            return new WritebackResponse(known, 200, true);
        }
        try {
            WritebackResponse response = client.post(record);
            saveReceipt(record, response.receiptNo());
            return response;
        } catch (WritebackException e) {
            if (e.isIdempotentConflict() && e.existingReceiptNo() != null) {
                saveReceipt(record, e.existingReceiptNo());
                return new WritebackResponse(e.existingReceiptNo(), 409, true);
            }
            throw e;
        }
    }

    public WritebackConfig config() {
        return config;
    }

    private void saveReceipt(WritebackRecord record, String receiptNo) throws SQLException {
        store.insertReceipt("RC-" + UUID.randomUUID(), record.batchId(), record.examNo(),
                record.idempotencyKey(), receiptNo, record.verdict());
    }
}
