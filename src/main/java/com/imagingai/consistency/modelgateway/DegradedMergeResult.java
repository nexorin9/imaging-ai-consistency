package com.imagingai.consistency.modelgateway;

/** 带降级标记的归并结论：模型不可用时仍给出可追溯的确定性兜底，且标 degraded=true。 */
public record DegradedMergeResult(
        MergeConclusion conclusion,
        boolean degraded,
        String errorCode,
        int retryCount,
        String rawResponseSummary,
        String degradationNote) {
}
