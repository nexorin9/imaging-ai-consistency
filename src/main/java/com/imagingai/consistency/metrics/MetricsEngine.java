package com.imagingai.consistency.metrics;

import com.imagingai.consistency.binding.BindingOutcome;
import com.imagingai.consistency.model.DimensionVerdict;
import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.Verdict;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 一致率引擎：分母取本批计划抽查例数；未取数 / 报告缺失 / 绑定失败 / 拒判单列，不混入不一致。
 */
public final class MetricsEngine {

    public static final String FORMULA =
            "一致率=CONSISTENT/plannedCount（分母=计划抽查例数）；"
                    + "未取数/报告缺失/AI缺席/绑定失败/拒判/需人工判定/单列分别计数，不混入不一致分子；"
                    + "混淆矩阵二分类口径：CONSISTENT=阳性预测，PARTIAL/INCONSISTENT=阴性预测；"
                    + "敏感度=TP/(TP+FN)，特异度=TN/(TN+FP)，拒判率=拒判数/plannedCount";

    public BatchMetrics calculate(String batchId,
                                  PlannedDenominator planned,
                                  List<Verdict> verdicts,
                                  List<BindingOutcome> outcomes,
                                  Map<String, ExpectedVerdict> expectedByVerdictId) {
        DenominatorGuard guard = new DenominatorGuard(planned);
        int plannedCount = guard.value();
        int consistent = 0;
        int partial = 0;
        int inconsistent = 0;
        int rejected = 0;
        int needsReview = 0;
        int listedSeparately = 0;
        int siteConsistent = 0;
        int siteComparable = 0;
        int sizeConsistent = 0;
        int sizeComparable = 0;
        int qtyConsistent = 0;
        int qtyComparable = 0;

        Map<String, Verdict> byId = new HashMap<>();
        for (Verdict v : verdicts == null ? List.<Verdict>of() : verdicts) {
            if (v == null) {
                continue;
            }
            byId.put(v.verdictId(), v);
            switch (v.overall()) {
                case CONSISTENT -> consistent++;
                case PARTIAL -> partial++;
                case INCONSISTENT -> inconsistent++;
                case REJECTED -> rejected++;
                case NEEDS_REVIEW -> needsReview++;
                case LISTED_SEPARATELY -> listedSeparately++;
            }
            if (v.overall().isComparable()) {
                siteComparable = countComparable(v.site(), siteComparable);
                siteConsistent = countConsistent(v.site(), siteConsistent);
                sizeComparable = countComparable(v.size(), sizeComparable);
                sizeConsistent = countConsistent(v.size(), sizeConsistent);
                qtyComparable = countComparable(v.quantity(), qtyComparable);
                qtyConsistent = countConsistent(v.quantity(), qtyConsistent);
            }
        }

        int notFetched = 0;
        int reportAbsent = 0;
        int aiAbsent = 0;
        int bindingFailed = 0;
        for (BindingOutcome outcome : outcomes == null ? List.<BindingOutcome>of() : outcomes) {
            if (outcome == null) {
                continue;
            }
            if (outcome.bucket() == BindingOutcome.FetchBucket.NOT_FETCHED) {
                notFetched++;
                if ("REPORT_ABSENT".equals(outcome.reasonCode())) {
                    reportAbsent++;
                } else if ("AI_ANNOTATION_ABSENT".equals(outcome.reasonCode())) {
                    aiAbsent++;
                }
            }
            if (outcome.bucket() == BindingOutcome.FetchBucket.NEEDS_REVIEW
                    || outcome.bucket() == BindingOutcome.FetchBucket.BATCH_INVALID) {
                bindingFailed++;
            }
        }

        ConfusionMatrix matrix = confusion(byId, expectedByVerdictId);
        Double rate = plannedCount == 0 ? null : (double) consistent / plannedCount;

        // 分母构成按「例」而非结论行：绑定失败/拒判进拒判段，未取数单独成段，
        // 已判定段由计划数扣掉不可用段得到，三段恒等分母并经过守护校验。
        int rejectedSegment = rejected + bindingFailed;
        if (rejectedSegment + notFetched > plannedCount) {
            throw new IllegalStateException("拒判/未取数合计超过计划抽查例数，分母构成无法成立");
        }
        DenominatorBreakdown breakdown = DenominatorBreakdown.of(
                plannedCount, plannedCount - rejectedSegment - notFetched, rejectedSegment, notFetched);
        guard.verify(breakdown);

        List<DimensionRate> dimensionRates = List.of(
                DimensionRate.of("部位", siteConsistent, siteComparable),
                DimensionRate.of("尺寸", sizeConsistent, sizeComparable),
                DimensionRate.of("数量", qtyConsistent, qtyComparable));
        List<DimensionAttribution> attributions = dimensionRates.stream()
                .map(d -> DimensionAttribution.of(d, rate)).toList();
        return new BatchMetrics(batchId, plannedCount, consistent, partial, inconsistent,
                notFetched, reportAbsent, aiAbsent, bindingFailed, rejected, needsReview, listedSeparately,
                rate, matrix, breakdown, dimensionRates, attributions, FORMULA, Instant.now());
    }

    private static ConfusionMatrix confusion(Map<String, Verdict> byId,
                                             Map<String, ExpectedVerdict> expectedByVerdictId) {
        int tp = 0;
        int fp = 0;
        int tn = 0;
        int fn = 0;
        int rejected = 0;
        if (expectedByVerdictId == null) {
            return new ConfusionMatrix(0, 0, 0, 0, 0);
        }
        for (Map.Entry<String, ExpectedVerdict> entry : expectedByVerdictId.entrySet()) {
            Verdict actual = byId.get(entry.getKey());
            OverallVerdict overall = actual == null ? null : actual.overall();
            if (entry.getValue() == ExpectedVerdict.REJECT
                    || overall == null
                    || overall == OverallVerdict.NEEDS_REVIEW
                    || overall == OverallVerdict.REJECTED
                    || overall == OverallVerdict.LISTED_SEPARATELY) {
                rejected++;
                continue;
            }
            boolean predictedPositive = overall == OverallVerdict.CONSISTENT;
            boolean expectedPositive = entry.getValue() == ExpectedVerdict.CONSISTENT;
            if (expectedPositive && predictedPositive) {
                tp++;
            } else if (expectedPositive) {
                fn++;
            } else if (predictedPositive) {
                fp++;
            } else {
                tn++;
            }
        }
        return new ConfusionMatrix(tp, fp, tn, fn, rejected);
    }

    private static int countComparable(DimensionVerdict v, int current) {
        return v == DimensionVerdict.CONSISTENT || v == DimensionVerdict.INCONSISTENT ? current + 1 : current;
    }

    private static int countConsistent(DimensionVerdict v, int current) {
        return v == DimensionVerdict.CONSISTENT ? current + 1 : current;
    }
}
