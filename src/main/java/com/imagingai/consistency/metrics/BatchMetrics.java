package com.imagingai.consistency.metrics;

import java.time.Instant;
import java.util.List;

/**
 * 一批指标的不可变快照：生成后即冻结，重跑必须走新批次。
 */
public record BatchMetrics(
        String batchId,
        int plannedCount,
        int consistentCount,
        int partialCount,
        int inconsistentCount,
        int notFetchedCount,
        int reportAbsentCount,
        int aiAbsentCount,
        int bindingFailedCount,
        int rejectedCount,
        int needsReviewCount,
        int listedSeparatelyCount,
        Double consistencyRate,
        ConfusionMatrix confusionMatrix,
        DenominatorBreakdown denominatorBreakdown,
        List<DimensionRate> dimensionRates,
        List<DimensionAttribution> attributions,
        String formula,
        Instant generatedAt) {

    public BatchMetrics {
        dimensionRates = List.copyOf(dimensionRates);
        attributions = List.copyOf(attributions);
    }

    /** 一眼可核对的评估表行：分母与各类计数都在，拒判不混进不一致。 */
    public String evaluationLine() {
        return String.join(",",
                batchId,
                "planned=" + plannedCount,
                "consistent=" + consistentCount,
                "partial=" + partialCount,
                "inconsistent=" + inconsistentCount,
                "notFetched=" + notFetchedCount,
                "reportAbsent=" + reportAbsentCount,
                "aiAbsent=" + aiAbsentCount,
                "bindingFailed=" + bindingFailedCount,
                "rejected=" + rejectedCount,
                "needsReview=" + needsReviewCount,
                "listedSeparately=" + listedSeparatelyCount,
                "breakdown[" + denominatorBreakdown.line() + "]",
                "rate=" + (consistencyRate == null ? "-" : String.format("%.4f", consistencyRate)));
    }
}
