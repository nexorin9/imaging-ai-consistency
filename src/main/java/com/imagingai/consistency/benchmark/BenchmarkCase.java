package com.imagingai.consistency.benchmark;

import com.imagingai.consistency.gold.GoldClass;

/** 一例的基线 / 产品对照结果。 */
public record BenchmarkCase(
        String caseId,
        String expectedVerdict,
        GoldClass expected,
        GoldClass baseline,
        GoldClass product,
        String baselineReasonCode,
        String baselineReason,
        String productReasonCode,
        String errorType,
        boolean baselineHit,
        boolean productHit) {
}
