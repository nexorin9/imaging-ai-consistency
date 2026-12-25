package com.imagingai.consistency.binding;

/**
 * 歧义候选在人工判定清单里的可见字段：检查号 + 侧别 + 日期 + 来源侧 + 该侧记录号。
 */
public record CandidateView(
        String examNo,
        String laterality,
        String examDate,
        String sourceSide,
        String refId) {

    public static CandidateView of(EntityRef ref) {
        return new CandidateView(ref.examNo(), ref.laterality(), ref.examDate(), ref.side(), ref.refId());
    }

    public String line() {
        return safe(examNo) + " | " + safe(laterality) + " | " + safe(examDate)
                + " | " + safe(sourceSide) + " | " + safe(refId);
    }

    private static String safe(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }
}
