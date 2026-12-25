package com.imagingai.consistency.gold;

/** 逐例回归结果：期望类、实际类、原因码、依据与是否命中。 */
public record GoldCaseResult(
        String caseId,
        boolean negative,
        GoldClass expected,
        GoldClass actual,
        String expectedVerdict,
        String actualVerdict,
        String reasonCode,
        String basis,
        String note,
        boolean hit) {
}
