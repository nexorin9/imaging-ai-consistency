package com.imagingai.consistency.compare;

import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.model.DimensionVerdict;
import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.ReportFinding;
import com.imagingai.consistency.model.Verdict;
import com.imagingai.consistency.parse.ReportTextParser;
import com.imagingai.consistency.parse.SiteSynonyms;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 对拍内核 —— 报告侧与厂商 AI 标注侧逐条比对。
 *
 * <p>规则口径（依据见 {@code spec.md} 规则表）：</p>
 * <ul>
 *   <li><b>R5 部位一致</b>：归一后解剖编码相等才算一致；未命中同义词表或两侧编码不等 →
 *       判「需人工判定」（两侧指代不明），不产生伪一致结论。</li>
 *   <li><b>R6 尺寸一致</b>：单位先归一到 mm，再按容差比较；某一侧没写尺寸 → 该维度「不可比」，
 *       不进不一致分子，也不进分母。</li>
 *   <li><b>R7 数量一致</b>：两侧个数相等；任一侧写「多发 / 散在」等不可确定的表述 → 「不可比」。</li>
 *   <li><b>R8 报告未提及 ≠ 不一致</b>：AI 标了但报告没写，单列，不计入不一致。</li>
 *   <li><b>R11 显式拒判</b>：AI 标注缺席、两侧指代不明等，明确判不了并写明原因码。</li>
 * </ul>
 */
public final class VerdictEngine {

    /** 尺寸容差（毫米）。阈值显式可配，产物里写清用了哪个口径与阈值原值，供第三方复算。 */
    private final double sizeToleranceMm;

    /** 多病灶集合配对器（id25）：最大匹配，顺序无关。 */
    private final LesionMatcher matcher;

    /** 本院配置的危急值数值阈值；默认配置不含任何医学阈值。 */
    private final List<CriticalValueRule> criticalRules;

    /** R6 容差配置：未配置时尺寸维度判拒判，不用经验默认值糊过去。 */
    private final ToleranceConfig tolerance;

    private final SizeComparator sizeComparator = new SizeComparator();

    public VerdictEngine(double sizeToleranceMm) {
        this(sizeToleranceMm, CriticalValueRules.loadDefault());
    }

    public VerdictEngine(double sizeToleranceMm, List<CriticalValueRule> criticalRules) {
        this(ToleranceConfig.absolute(sizeToleranceMm), criticalRules);
    }

    /** 显式容差配置入口（id7）：允许相对口径、双口径取严与未配置拒判。 */
    public VerdictEngine(ToleranceConfig tolerance, List<CriticalValueRule> criticalRules) {
        this.sizeToleranceMm = tolerance == null || tolerance.sizeToleranceMm() == null
                ? 0.0 : tolerance.sizeToleranceMm();
        this.tolerance = tolerance == null ? ToleranceConfig.unconfigured() : tolerance;
        this.matcher = new LesionMatcher(SiteSynonyms.loadDefault());
        this.criticalRules = criticalRules == null ? List.of() : List.copyOf(criticalRules);
    }

    public double sizeToleranceMm() {
        return sizeToleranceMm;
    }

    /** 本次对拍真正使用的 R6 口径（产物里可复算）。 */
    public ToleranceConfig tolerance() {
        return tolerance;
    }

    /**
     * 对拍一批。
     *
     * @param batchId      批次号
     * @param reportExams  报告侧按检查号分组的条目
     * @param annotations  厂商 AI 标注侧条目
     */
    public List<Verdict> compare(String batchId,
                                 List<ReportTextParser.ReportExam> reportExams,
                                 List<AiAnnotation> annotations) {
        return compare(batchId, reportExams, annotations, tolerance);
    }

    /** 按显式 R6 口径对拍；未配置容差时尺寸维度判拒判，不默认放行。 */
    public List<Verdict> compare(String batchId,
                                 List<ReportTextParser.ReportExam> reportExams,
                                 List<AiAnnotation> annotations,
                                 ToleranceConfig toleranceOverride) {
        ToleranceConfig effective = toleranceOverride == null ? ToleranceConfig.unconfigured() : toleranceOverride;
        Double toleranceMm = effective.sizeToleranceMm();
        Map<String, List<ReportFinding>> reportByExam = new LinkedHashMap<>();
        for (ReportTextParser.ReportExam exam : reportExams) {
            reportByExam.computeIfAbsent(exam.examNo(), k -> new ArrayList<>()).addAll(exam.findings());
        }
        Map<String, List<AiAnnotation>> aiByExam = new LinkedHashMap<>();
        for (AiAnnotation a : annotations) {
            aiByExam.computeIfAbsent(a.examNo(), k -> new ArrayList<>()).add(a);
        }

        List<String> examOrder = new ArrayList<>(reportByExam.keySet());
        for (String examNo : aiByExam.keySet()) {
            if (!examOrder.contains(examNo)) {
                examOrder.add(examNo);
            }
        }

        List<Verdict> verdicts = new ArrayList<>();
        for (String examNo : examOrder) {
            List<ReportFinding> reportFindings = reportByExam.getOrDefault(examNo, List.of());
            List<AiAnnotation> aiList = aiByExam.getOrDefault(examNo, List.of());

            LesionMatcher.Result matched = matcher.match(reportFindings, aiList);

            for (LesionMatcher.Pair pair : matched.pairs()) {
                ReportFinding rf = pair.report();
                AiAnnotation ai = pair.ai();
                verdicts.add(comparePair(batchId, verdicts.size() + 1, examNo, rf, ai, effective));
            }

            for (ReportFinding rf : matched.reportUnpaired()) {
                verdicts.add(new Verdict(
                        "V-" + (verdicts.size() + 1), batchId, examNo,
                        "",
                        "",
                        OverallVerdict.NEEDS_REVIEW,
                        DimensionVerdict.NEEDS_REVIEW, null, null,
                        null, toleranceMm,
                        List.of("R11"),
                        "AI_ANNOTATION_ABSENT",
                        "报告写了本次检查，但厂商标注里没有对应条目 —— 判不了，不计入不一致",
                        rf.rawText(),
                        rf.anchor().source(), rf.anchor().line(),
                        null, null, null));
            }

            for (AiAnnotation ai : matched.aiUnpaired()) {
                verdicts.add(new Verdict(
                        "V-" + (verdicts.size() + 1), batchId, examNo,
                        ai.modelVersion(), ai.deliveryBatch(),
                        OverallVerdict.LISTED_SEPARATELY,
                        null, null, null,
                        null, toleranceMm,
                        List.of("R8"),
                        "REPORT_NOT_MENTIONED",
                        "AI 标注未被报告采纳 —— 单列，不计入不一致",
                        null, null, null,
                        ai.rawText(),
                        ai.anchor().source(), ai.anchor().line()));
            }
        }
        return verdicts;
    }

    private Verdict comparePair(String batchId, int seq, String examNo,
                                ReportFinding rf, AiAnnotation ai, ToleranceConfig config) {
        Double toleranceMm = config.sizeToleranceMm();
        Optional<CriticalHit> critical = CriticalValueDetector.detect(
                criticalRules, rf.rawText(), ai.rawText());
        if (critical.isPresent()) {
            CriticalHit hit = critical.get();
            return new Verdict(
                    "V-" + seq, batchId, examNo,
                    ai.modelVersion(), ai.deliveryBatch(),
                    OverallVerdict.NEEDS_REVIEW,
                    null, null, null,
                    null, toleranceMm,
                    List.of("R11"), "CRITICAL_VALUE_HIT",
                    hit.display() + "；" + CriticalHit.PROMPT,
                    rf.rawText(), rf.anchor().source(), rf.anchor().line(),
                    ai.rawText(), ai.anchor().source(), ai.anchor().line());
        }

        DimensionVerdict site = compareSite(rf, ai);
        SizeComparator.Result sizeResult = sizeComparator.compare(
                rf.sizeValue(), rf.sizeUnit(), ai.sizeValue(), ai.sizeUnit(), config);
        DimensionVerdict size = sizeResult.verdict();
        // 非正尺寸不是合法测量值；即使容差已配置也不参与比较（id26 边界口径不变）。
        Double rawR = SizeNormalizer.toMillimeters(rf.sizeValue(), rf.sizeUnit());
        Double rawA = SizeNormalizer.toMillimeters(ai.sizeValue(), ai.sizeUnit());
        boolean nonPositiveSize = (rawR != null && rawR <= 0) || (rawA != null && rawA <= 0);
        if (nonPositiveSize && !SizeComparator.TOLERANCE_NOT_CONFIGURED.equals(sizeResult.reasonCode())) {
            size = DimensionVerdict.NOT_COMPARABLE;
        }
        DimensionVerdict quantity = compareQuantity(rf, ai);

        Set<String> rules = new LinkedHashSet<>();
        if (site == DimensionVerdict.CONSISTENT || site == DimensionVerdict.INCONSISTENT) {
            rules.add("R5");
        }
        if (size != DimensionVerdict.NOT_COMPARABLE) {
            rules.add("R6");
        }
        if (quantity == DimensionVerdict.CONSISTENT || quantity == DimensionVerdict.INCONSISTENT) {
            rules.add("R7");
        }

        String reasonCode = "";
        String note = "";
        OverallVerdict overall;

        if (SizeComparator.TOLERANCE_NOT_CONFIGURED.equals(sizeResult.reasonCode())) {
            // R6 明确要求：阈值未配置就判不了，绝不当成「相等」放行。
            overall = OverallVerdict.NEEDS_REVIEW;
            reasonCode = SizeComparator.TOLERANCE_NOT_CONFIGURED;
            rules.add("R11");
            note = "尺寸容差未显式配置，拒绝给出一致/不一致结论；不得用经验默认值替代";
        } else if (site == DimensionVerdict.NEEDS_REVIEW) {
            overall = OverallVerdict.NEEDS_REVIEW;
            reasonCode = "AMBIGUOUS_REFERENCE";
            rules.add("R11");
            note = "两侧部位指代不明（同义词表未覆盖或编码不等），需人工裁决";
        } else if (!anyComparable(site, size, quantity)) {
            overall = OverallVerdict.NEEDS_REVIEW;
            reasonCode = "NO_COMPARABLE_DIMENSION";
            rules.add("R11");
            note = "可比维度不足，无法给出对拍结论";
        } else if (size == DimensionVerdict.INCONSISTENT || quantity == DimensionVerdict.INCONSISTENT) {
            overall = site == DimensionVerdict.CONSISTENT || quantity == DimensionVerdict.CONSISTENT
                    ? OverallVerdict.PARTIAL : OverallVerdict.INCONSISTENT;
            reasonCode = "DIMENSION_MISMATCH";
            List<String> bad = new ArrayList<>();
            if (size == DimensionVerdict.INCONSISTENT) {
                bad.add("尺寸");
            }
            if (quantity == DimensionVerdict.INCONSISTENT) {
                bad.add("数量");
            }
            note = "不一致维度：" + String.join("、", bad);
        } else {
            overall = OverallVerdict.CONSISTENT;
            reasonCode = "MATCHED";
            List<String> notComparable = new ArrayList<>();
            if (size == DimensionVerdict.NOT_COMPARABLE) {
                notComparable.add(sizeNote(rf, ai));
            }
            if (quantity == DimensionVerdict.NOT_COMPARABLE) {
                notComparable.add("数量不可比");
            }
            if (!notComparable.isEmpty()) {
                note = String.join("；", notComparable) + "，不计入不一致分子";
            }
        }

        Double diffMm = nonPositiveSize ? null : sizeResult.diffMm();
        if (diffMm == null && !nonPositiveSize) {
            Double rMm = SizeNormalizer.toMillimeters(rf.sizeValue(), rf.sizeUnit());
            Double aMm = SizeNormalizer.toMillimeters(ai.sizeValue(), ai.sizeUnit());
            if (rMm != null && aMm != null) {
                // 保留三位小数，避免浮点尾数进产物（第三方要按这列复算）
                diffMm = Math.round(Math.abs(rMm - aMm) * 1000.0) / 1000.0;
            }
        }
        String criteriaSuffix = "R6口径=" + sizeResult.usedCriteria()
                + ",阈值=" + sizeResult.thresholdOriginal();
        String finalNote = note == null || note.isBlank() ? criteriaSuffix : note + "；" + criteriaSuffix;

        return new Verdict(
                "V-" + seq, batchId, examNo,
                ai.modelVersion(), ai.deliveryBatch(),
                overall, site, size, quantity,
                diffMm, toleranceMm,
                List.copyOf(rules), reasonCode, finalNote,
                rf.rawText(),
                rf.anchor().source(), rf.anchor().line(),
                ai.rawText(),
                ai.anchor().source(), ai.anchor().line());
    }

    private static boolean anyComparable(DimensionVerdict... verdicts) {
        for (DimensionVerdict v : verdicts) {
            if (v == DimensionVerdict.CONSISTENT || v == DimensionVerdict.INCONSISTENT) {
                return true;
            }
        }
        return false;
    }

    private DimensionVerdict compareSite(ReportFinding rf, AiAnnotation ai) {
        if (!rf.siteRecognized() || !ai.siteRecognized()) {
            return DimensionVerdict.NEEDS_REVIEW;
        }
        if (rf.siteCode() != null && rf.siteCode().equals(ai.siteCode())) {
            return DimensionVerdict.CONSISTENT;
        }
        return DimensionVerdict.NEEDS_REVIEW;
    }

    private DimensionVerdict compareSize(ReportFinding rf, AiAnnotation ai) {
        Double rMm = SizeNormalizer.toMillimeters(rf.sizeValue(), rf.sizeUnit());
        Double aMm = SizeNormalizer.toMillimeters(ai.sizeValue(), ai.sizeUnit());
        // 缺尺寸、0 mm、负尺寸都不是可比输入：不进不一致分子，也不进分母。
        if (rMm == null || aMm == null || rMm <= 0 || aMm <= 0) {
            return DimensionVerdict.NOT_COMPARABLE;
        }
        return Math.abs(rMm - aMm) <= sizeToleranceMm
                ? DimensionVerdict.CONSISTENT : DimensionVerdict.INCONSISTENT;
    }

    /** 尺寸不可比时给出可读原因，避免把 0 / 负值也说成「信息不足」。 */
    private static String sizeNote(ReportFinding rf, AiAnnotation ai) {
        Double r = SizeNormalizer.toMillimeters(rf.sizeValue(), rf.sizeUnit());
        Double a = SizeNormalizer.toMillimeters(ai.sizeValue(), ai.sizeUnit());
        if (r != null && a != null && (r <= 0 || a <= 0)) {
            return "尺寸值非正不可比";
        }
        return "尺寸缺值或单位无法归一不可比";
    }

    private DimensionVerdict compareQuantity(ReportFinding rf, AiAnnotation ai) {
        if (rf.quantityIndeterminate() || ai.quantityIndeterminate()) {
            return DimensionVerdict.NOT_COMPARABLE;
        }
        if (rf.quantity() == null || ai.quantity() == null) {
            return DimensionVerdict.NOT_COMPARABLE;
        }
        return rf.quantity().equals(ai.quantity())
                ? DimensionVerdict.CONSISTENT : DimensionVerdict.INCONSISTENT;
    }
}
