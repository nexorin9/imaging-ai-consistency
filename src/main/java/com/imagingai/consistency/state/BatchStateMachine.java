package com.imagingai.consistency.state;

import java.sql.SQLException;
import java.util.List;

/**
 * 批次状态机：按跃迁白名单推进并写审计；非法跃迁抛错并记审计，不改数据。
 *
 * <p>部分就绪保留已得结论，缺失项单列登记，不静默补齐。</p>
 */
public final class BatchStateMachine {

    private final StateStore store;

    public BatchStateMachine(StateStore store) {
        this.store = store;
    }

    public BatchState advance(String batchId, BatchState target, String actor, String note)
            throws SQLException {
        BatchState from = store.stateOf(batchId);
        if (!from.canTransitionTo(target)) {
            store.writeAudit(batchId, from, target, false, actor, "非法跃迁被拒：" + note);
            throw new IllegalStateException("非法状态跃迁：" + from.label() + " → " + target.label()
                    + "（批次 " + batchId + "，状态未变）");
        }
        store.setState(batchId, target);
        store.writeAudit(batchId, from, target, true, actor, note);
        return target;
    }

    /** 部分失败态：保留已得检查与结论，缺失单列，不静默补齐。 */
    public BatchState markPartiallyReady(String batchId, List<String> obtainedExamNos,
                                         List<String> missing, String actor) throws SQLException {
        for (String examNo : obtainedExamNos) {
            store.saveExam(batchId, examNo, null, null, BatchState.FETCHED);
        }
        String note = "部分就绪：已保留 " + obtainedExamNos.size() + " 条，缺失 " + missing.size()
                + " 条（" + String.join("、", missing) + "），不静默补齐";
        return advance(batchId, BatchState.PARTIALLY_READY, actor, note);
    }

    public BatchState stateOf(String batchId) throws SQLException {
        return store.stateOf(batchId);
    }

    public List<String> auditOf(String batchId) throws SQLException {
        return store.auditOf(batchId);
    }
}
