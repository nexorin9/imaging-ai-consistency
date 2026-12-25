package com.imagingai.consistency.gold;

import java.util.List;

/** 金标准回归报告：四分类矩阵 + 三个数 + 误判明细。 */
public record GoldRegressionReport(
        String caseSet,
        int total,
        int negative,
        GoldMetrics metrics,
        List<GoldClass> matrixLabels,
        List<List<Integer>> matrix,
        List<GoldCaseResult> cases,
        List<GoldCaseResult> misjudged,
        boolean passed) {

    public GoldRegressionReport {
        cases = List.copyOf(cases);
        misjudged = List.copyOf(misjudged);
        matrixLabels = List.copyOf(matrixLabels);
        matrix = matrix.stream().map(List::copyOf).toList();
    }
}
