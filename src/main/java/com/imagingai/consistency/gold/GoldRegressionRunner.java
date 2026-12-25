package com.imagingai.consistency.gold;

import com.imagingai.consistency.compare.VerdictEngine;
import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.ReportFinding;
import com.imagingai.consistency.model.Verdict;
import com.imagingai.consistency.parse.ReportTextParser;

import java.util.ArrayList;
import java.util.List;

/** 在 60 例人工金标准上逐例跑对拍，产出四分类混淆矩阵与三个数。 */
public final class GoldRegressionRunner {

    public static final double MIN_PRECISION = 0.90;
    public static final double MIN_RECALL = 0.85;
    public static final double MIN_REJECT_RATE = 0.90;

    public GoldRegressionReport run(GoldCase.Fixture fixture) {
        List<GoldCaseResult> results = new ArrayList<>();
        for (GoldCase c : fixture.cases()) {
            results.add(evaluate(c));
        }

        int rows = GoldClass.values().length;
        List<List<Integer>> matrix = new ArrayList<>();
        for (int i = 0; i < rows; i++) {
            matrix.add(new ArrayList<>(java.util.Collections.nCopies(rows, 0)));
        }
        int tp = 0, fp = 0, fn = 0, tn = 0;
        int expectedReject = 0, rejectedRight = 0;
        for (GoldCaseResult r : results) {
            matrix.get(r.expected().ordinal()).set(r.actual().ordinal(),
                    matrix.get(r.expected().ordinal()).get(r.actual().ordinal()) + 1);
            if (r.expected() == GoldClass.CONSISTENT) {
                if (r.actual() == GoldClass.CONSISTENT) {
                    tp++;
                } else {
                    fn++;
                }
            } else if (r.expected() == GoldClass.INCONSISTENT) {
                if (r.actual() == GoldClass.CONSISTENT) {
                    fp++;
                } else {
                    tn++;
                }
            }
            if (r.expected() == GoldClass.REJECT || r.expected() == GoldClass.REVIEW) {
                expectedReject++;
                if (r.actual() == r.expected()) {
                    rejectedRight++;
                }
            }
        }
        GoldMetrics metrics = GoldMetrics.of(tp, fp, fn, tn, expectedReject, rejectedRight);
        boolean passed = metrics.precision() >= MIN_PRECISION
                && metrics.recall() >= MIN_RECALL
                && metrics.rejectRate() >= MIN_REJECT_RATE;
        List<GoldCaseResult> misjudged = results.stream().filter(r -> !r.hit()).toList();
        long negative = results.stream().filter(GoldCaseResult::negative).count();
        return new GoldRegressionReport(
                fixture.meta() == null ? "gold" : fixture.meta().caseSet(),
                results.size(), (int) negative, metrics, List.of(GoldClass.values()), matrix,
                results, misjudged, passed);
    }

    private static GoldCaseResult evaluate(GoldCase c) {
        GoldClass expected = expectedClass(c.expectedVerdict());
        GoldCase.Input in = c.input();

        if (in.bindingCandidates() > 1) {
            return result(c, expected, GoldClass.REVIEW, "BINDING_AMBIGUOUS",
                    "三方实体绑定命中多个候选，不取第一个");
        }
        if (!in.toleranceConfigured()) {
            return result(c, expected, GoldClass.REVIEW, "TOLERANCE_NOT_CONFIGURED",
                    "尺寸容差未显式配置，不用经验默认值糊过去");
        }
        if (in.reportFindings() == null || in.reportFindings().isEmpty()) {
            return result(c, expected, GoldClass.REJECT, "REPORT_NOT_MENTIONED",
                    "报告侧缺席，AI 标注单列");
        }
        if (in.aiAnnotations() == null || in.aiAnnotations().isEmpty()) {
            return result(c, expected, GoldClass.REVIEW, "AI_ANNOTATION_ABSENT",
                    "厂商标注缺席，判不了，不计入不一致");
        }

        List<ReportFinding> reports = new ArrayList<>();
        for (GoldCase.Finding f : in.reportFindings()) {
            reports.add(GoldFixtureLoader.toReportFinding(in, f));
        }
        List<AiAnnotation> ais = new ArrayList<>();
        for (GoldCase.Finding f : in.aiAnnotations()) {
            ais.add(GoldFixtureLoader.toAiAnnotation(in, f));
        }
        double tolerance = in.toleranceMm() == null ? 1.0 : in.toleranceMm();
        VerdictEngine engine = new VerdictEngine(tolerance);
        List<Verdict> verdicts = engine.compare(in.examNo(),
                List.of(new ReportTextParser.ReportExam(in.examNo(), reports)), ais);
        if (verdicts.isEmpty()) {
            return result(c, expected, GoldClass.REJECT, "NO_VERDICT", "引擎未产出结论");
        }
        Verdict v = verdicts.get(0);
        GoldClass actual = actualClass(v.overall());
        String note = v.note() == null ? v.overall().label() : v.note();
        String reason = v.reasonCode() == null ? "" : v.reasonCode();
        return new GoldCaseResult(c.caseId(), c.isNegative(), expected, actual,
                c.expectedVerdict(), v.overall().name(), reason, c.basis(), note,
                expected == actual);
    }

    private static GoldCaseResult result(GoldCase c, GoldClass expected, GoldClass actual,
                                         String reasonCode, String note) {
        return new GoldCaseResult(c.caseId(), c.isNegative(), expected, actual,
                c.expectedVerdict(), actual.name(), reasonCode, c.basis(), note, expected == actual);
    }

    /** 金标准期望标签 → 四分类；供基线对比等下游复用，避免口径漂移。 */
    public static GoldClass expectedClass(String verdict) {
        return switch (verdict) {
            case "CONSISTENT" -> GoldClass.CONSISTENT;
            case "PARTIAL", "INCONSISTENT" -> GoldClass.INCONSISTENT;
            case "NEEDS_REVIEW" -> GoldClass.REVIEW;
            default -> GoldClass.REJECT; // LISTED_SEPARATELY / REJECTED
        };
    }

    private static GoldClass actualClass(OverallVerdict verdict) {
        return switch (verdict) {
            case CONSISTENT -> GoldClass.CONSISTENT;
            case PARTIAL, INCONSISTENT -> GoldClass.INCONSISTENT;
            case NEEDS_REVIEW -> GoldClass.REVIEW;
            default -> GoldClass.REJECT;
        };
    }
}
