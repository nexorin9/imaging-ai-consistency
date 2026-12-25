package com.imagingai.consistency.state;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 人工确认 / 改判闸门：对拍结论先落草稿，人工逐条确认或改判后才允许发起写回。
 *
 * <p>改判留痕（原判 + 原依据 + 改判人 + 时间 + 理由），撤回 = 改判（记一条改判），
 * 不物理删除结论。产品不代签、不自动签名、不替医务人员下结论。</p>
 */
public final class ReviewGate {

    private final StateStore store;

    public ReviewGate(StateStore store) {
        this.store = store;
    }

    public boolean canWriteBack(String verdictId) throws SQLException {
        String status = store.reviewStatusOf(verdictId);
        return "CONFIRMED".equals(status) || "AMENDED".equals(status);
    }

    /** 未确认 / 已改判以外的结论写回请求在此被拒，不产生任何出站调用。 */
    public void assertWriteBackAllowed(String verdictId) throws SQLException {
        if (!canWriteBack(verdictId)) {
            throw new IllegalStateException("写回被拒：结论 " + verdictId + " 仍处于 "
                    + store.reviewStatusOf(verdictId) + " 草稿态，须人工逐条确认或改判");
        }
    }

    /** 闸门保护的写回入口：只有放行后才调用出站客户端。 */
    public void reviewAndWriteBack(String verdictId, Consumer<String> outbound) throws SQLException {
        assertWriteBackAllowed(verdictId);
        outbound.accept(verdictId);
    }

    public void confirm(String verdictId, String reviewer) throws SQLException {
        requireReviewer(reviewer);
        store.setReviewStatus(verdictId, "CONFIRMED", reviewer);
    }

    /** 改判留痕：保留原判与原依据，不覆盖历史。 */
    public void amend(String verdictId, String originalBasis, String amendedVerdict,
                      String reviewer, String reason, String action) throws SQLException {
        requireReviewer(reviewer);
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("改判理由不得为空");
        }
        String original = store.overallOf(verdictId);
        String id = "AM-" + UUID.randomUUID();
        store.insertAmendment(id, verdictId, original, originalBasis, amendedVerdict,
                reviewer, reason, action == null ? "AMEND" : action);
        store.updateOverall(verdictId, amendedVerdict);
        store.setReviewStatus(verdictId, "AMENDED", reviewer);
    }

    /** 撤回 = 改判（记一条 WITHDRAW 改判），不删记录。 */
    public void withdraw(String verdictId, String originalBasis, String reviewer, String reason)
            throws SQLException {
        amend(verdictId, originalBasis, "WITHDRAWN", reviewer, reason, "WITHDRAW");
    }

    /** 一次确认本批全部「一致」项并逐条留痕；拒判与需人工判定项不允许批量确认。 */
    public int batchConfirmConsistent(String batchId, String reviewer) throws SQLException {
        requireReviewer(reviewer);
        List<String> toConfirm = new ArrayList<>();
        for (String id : store.verdictIdsOf(batchId)) {
            String overall = store.overallOf(id);
            if ("REJECTED".equals(overall) || "NEEDS_REVIEW".equals(overall)
                    || "LISTED_SEPARATELY".equals(overall)) {
                throw new IllegalStateException("拒判 / 需人工判定项不允许批量确认：" + id
                        + "（" + overall + "），须逐条人工处理");
            }
            if ("CONSISTENT".equals(overall) && "DRAFT".equals(store.reviewStatusOf(id))) {
                toConfirm.add(id);
            }
        }
        for (String id : toConfirm) {
            store.setReviewStatus(id, "CONFIRMED", reviewer);
        }
        return toConfirm.size();
    }

    private static void requireReviewer(String reviewer) {
        if (reviewer == null || reviewer.isBlank()) {
            throw new IllegalArgumentException("确认 / 改判人不得为空（产品不代签）");
        }
    }
}
