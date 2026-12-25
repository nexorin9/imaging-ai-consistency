package com.imagingai.consistency.binding;

import com.imagingai.consistency.attrtree.UidRemapper;

import java.util.List;

/**
 * 绑定结果：成功时带三方引用与实际使用的键；失败时带原因码与全部候选，不返回第一个命中。
 */
public record BindingResult(
        boolean bound,
        BindingKey usedKey,
        EntityRef pacs,
        EntityRef report,
        EntityRef ai,
        String reasonCode,
        String reason,
        List<EntityRef> reportCandidates,
        List<EntityRef> aiCandidates,
        List<BindingKey> attemptedKeys) {

    public BindingResult {
        reportCandidates = reportCandidates == null ? List.of() : List.copyOf(reportCandidates);
        aiCandidates = aiCandidates == null ? List.of() : List.copyOf(aiCandidates);
        attemptedKeys = attemptedKeys == null ? List.of() : List.copyOf(attemptedKeys);
    }

    public static BindingResult success(BindingKey key, EntityRef pacs, EntityRef report, EntityRef ai) {
        return new BindingResult(true, key, pacs, report, ai, null, null,
                List.of(report), List.of(ai), List.of(key));
    }

    public static BindingResult failure(String reasonCode, String reason,
                                        List<EntityRef> reportCandidates, List<EntityRef> aiCandidates,
                                        List<BindingKey> attemptedKeys) {
        return new BindingResult(false, null, null, null, null, reasonCode, reason,
                reportCandidates, aiCandidates, attemptedKeys);
    }

    /** 生成不含院内跨侧标识的出站视图。内部号取权威锚点的 UID/检查号哈希。 */
    public OutboundBinding outbound() {
        String raw = firstNonBlank(
                pacs == null ? null : pacs.studyUid(),
                pacs == null ? null : pacs.accessionNo(),
                pacs == null ? null : pacs.examNo());
        String internal = raw == null ? "EXAM-UNKNOWN" : UidRemapper.internalNo(raw);
        return new OutboundBinding(internal,
                ai == null ? null : ai.modelVersion(),
                ai == null ? null : ai.deliveryBatch());
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }
}
