package com.imagingai.consistency.metrics;

import com.imagingai.consistency.report.EvaluationTableReader;
import com.imagingai.consistency.report.EvaluationTableReader.EvaluationRow;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 规则 R10：读回导出的评估表，按公式列与分母列重算一致率，按呈现精度逐位比对。
 *
 * <p>差异非空即报错，定位到具体行号与列名；不允许静默通过。</p>
 */
public final class FormulaVerifier {

    /** 复算，返回差异清单（不抛异常）。 */
    public RecheckReport verify(Path table) throws IOException {
        List<EvaluationRow> rows = EvaluationTableReader.read(table);
        List<RecheckDifference> differences = new ArrayList<>();
        int denominatorTotal = 0;
        int numeratorTotal = 0;

        for (EvaluationRow row : rows) {
            denominatorTotal += row.denominator();
            numeratorTotal += row.numerator();
            checkFormula(row, differences);
            checkInternalFields(row, differences);
        }
        String total = "rows=" + rows.size() + " denominator=" + denominatorTotal
                + " numerator=" + numeratorTotal + " differences=" + differences.size();
        return new RecheckReport(rows.size(), total, differences);
    }

    /** 复算并强制无差异。 */
    public RecheckReport verifyOrThrow(Path table) throws IOException {
        RecheckReport report = verify(table);
        if (!report.ok()) {
            String detail = report.differences().stream()
                    .map(d -> d.location() + " expected=" + d.expected() + " actual=" + d.actual()
                            + " (" + d.detail() + ")")
                    .collect(Collectors.joining("; "));
            throw new IllegalStateException("评估表复算不一致 " + report.differences().size() + " 处: " + detail);
        }
        return report;
    }

    private static void checkFormula(EvaluationRow row, List<RecheckDifference> differences) {
        String formula = row.formula() == null ? "" : row.formula();
        if (!formula.contains("CONSISTENT/plannedCount") && !formula.contains("numerator/denominator")) {
            differences.add(new RecheckDifference(row.lineNo(), "formula",
                    "CONSISTENT/plannedCount", formula, "公式列语义无法识别，不尝试复算"));
            return;
        }
        if (row.denominator() == 0) {
            if (!"-".equals(row.rate())) {
                differences.add(new RecheckDifference(row.lineNo(), "rate", "-", row.rate(),
                        "分母为 0 时不应给出数值一致率"));
            }
            return;
        }
        double recomputed = (double) row.numerator() / row.denominator();
        RatePresentation presentation = RatePresentation.of(row.rate());
        if (presentation == null) {
            differences.add(new RecheckDifference(row.lineNo(), "rate", "可解析数值", row.rate(),
                    "呈现值既不是小数也不是百分比"));
            return;
        }
        String expected = presentation.format(recomputed);
        if (!expected.equals(row.rate().trim())) {
            differences.add(new RecheckDifference(row.lineNo(), "rate", expected, row.rate(),
                    "按公式 " + formula + " 重算 " + row.numerator() + "/" + row.denominator()));
        }
    }

    /** 分母/分子列与评估行内嵌的 planned/consistent 不自洽时，直接定位到该列。 */
    private static void checkInternalFields(EvaluationRow row, List<RecheckDifference> differences) {
        Integer planned = extract(row.evaluationLine(), "planned");
        if (planned != null && planned != row.denominator()) {
            differences.add(new RecheckDifference(row.lineNo(), "denominator",
                    String.valueOf(planned), String.valueOf(row.denominator()), "与 evaluation_line 不一致"));
        }
        Integer consistent = extract(row.evaluationLine(), "consistent");
        if (consistent != null && consistent != row.numerator()) {
            differences.add(new RecheckDifference(row.lineNo(), "numerator",
                    String.valueOf(consistent), String.valueOf(row.numerator()), "与 evaluation_line 不一致"));
        }
    }

    private static Integer extract(String line, String key) {
        if (line == null) {
            return null;
        }
        Matcher m = Pattern.compile(key + "=(-?\\d+)").matcher(line);
        return m.find() ? Integer.valueOf(m.group(1)) : null;
    }

    /** 呈现精度：小数位与百分比都支持，按原呈现位数格式化后逐位比对。 */
    private record RatePresentation(boolean percent, int decimals) {

        static RatePresentation of(String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            String value = raw.trim();
            boolean percent = value.endsWith("%");
            if (percent) {
                value = value.substring(0, value.length() - 1).trim();
            }
            if (!value.matches("-?\\d+(\\.\\d+)?")) {
                return null;
            }
            int dot = value.indexOf('.');
            int decimals = dot < 0 ? 0 : value.length() - dot - 1;
            return new RatePresentation(percent, decimals);
        }

        String format(double ratio) {
            BigDecimal number = BigDecimal.valueOf(percent ? ratio * 100 : ratio)
                    .setScale(decimals, RoundingMode.HALF_UP);
            return number.toPlainString() + (percent ? "%" : "");
        }
    }
}
