package com.imagingai.consistency.kappa;

import java.util.List;
import java.util.Map;

/** Cohen's Kappa 结果：两个率（实际一致 / 偶然一致）与系数都保留，便于人工复算。 */
public record KappaResult(
        List<String> labels,
        int total,
        int agreements,
        int disagreements,
        double observedAgreement,
        double expectedAgreement,
        double kappa,
        Map<String, Integer> primaryCounts,
        Map<String, Integer> secondaryCounts,
        List<List<Integer>> confusion) {

    public KappaResult {
        labels = List.copyOf(labels);
        primaryCounts = Map.copyOf(primaryCounts);
        secondaryCounts = Map.copyOf(secondaryCounts);
        confusion = confusion.stream().map(List::copyOf).toList();
    }
}
