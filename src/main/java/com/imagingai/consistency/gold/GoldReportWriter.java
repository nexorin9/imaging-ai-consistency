package com.imagingai.consistency.gold;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 金标准回归产物：gold-matrix.json + misjudged.md。 */
public final class GoldReportWriter {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private GoldReportWriter() {
    }

    public static List<Path> write(Path reportsDir, GoldRegressionReport report) throws IOException {
        Files.createDirectories(reportsDir);
        Path json = reportsDir.resolve("gold-matrix.json");
        Path md = reportsDir.resolve("misjudged.md");
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(json.toFile(), json(report));
        Files.writeString(md, markdown(report), StandardCharsets.UTF_8);
        return List.of(json, md);
    }

    private static Map<String, Object> json(GoldRegressionReport report) {
        GoldMetrics m = report.metrics();
        Map<String, Object> matrix = new LinkedHashMap<>();
        for (int i = 0; i < report.matrixLabels().size(); i++) {
            Map<String, Object> row = new LinkedHashMap<>();
            List<Integer> counts = report.matrix().get(i);
            for (int j = 0; j < report.matrixLabels().size(); j++) {
                row.put(report.matrixLabels().get(j).name(), counts.get(j));
            }
            matrix.put(report.matrixLabels().get(i).name(), row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("case_set", report.caseSet());
        out.put("total", report.total());
        out.put("negative", report.negative());
        out.put("matrix", matrix);
        out.put("tp", m.tp());
        out.put("fp", m.fp());
        out.put("fn", m.fn());
        out.put("tn", m.tn());
        out.put("precision", round(m.precision()));
        out.put("recall", round(m.recall()));
        out.put("reject_rate", round(m.rejectRate()));
        out.put("threshold", Map.of(
                "precision", GoldRegressionRunner.MIN_PRECISION,
                "recall", GoldRegressionRunner.MIN_RECALL,
                "reject_rate", GoldRegressionRunner.MIN_REJECT_RATE));
        out.put("passed", report.passed());
        out.put("definitions", m.definitions());
        return out;
    }

    private static String markdown(GoldRegressionReport report) {
        List<String> lines = new ArrayList<>();
        lines.add("# 金标准误判明细");
        lines.add("");
        lines.add("- 例数：" + report.total() + "（负样本 " + report.negative() + "）");
        lines.add("- precision：" + round(report.metrics().precision())
                + " / recall：" + round(report.metrics().recall())
                + " / 拒判率：" + round(report.metrics().rejectRate()));
        lines.add("- 阈值：" + GoldRegressionRunner.MIN_PRECISION + " / "
                + GoldRegressionRunner.MIN_RECALL + " / " + GoldRegressionRunner.MIN_REJECT_RATE);
        lines.add("");
        if (report.misjudged().isEmpty()) {
            lines.add("本批无误判；该拒判用例均可逐条点回夹具 case_id 与依据。");
            lines.add("");
        } else {
            lines.add("| case_id | 期望 | 实际 | 原因码 | 依据（可点回） |");
            lines.add("| --- | --- | --- | --- | --- |");
            for (GoldCaseResult r : report.misjudged()) {
                lines.add("| " + r.caseId() + " | " + r.expected().label() + " | " + r.actual().label()
                        + " | " + safe(r.reasonCode()) + " | " + safe(r.basis()).replace("|", "\\|") + " |");
            }
            lines.add("");
        }
        lines.add("## 逐例结果");
        lines.add("");
        lines.add("| case_id | 负样本 | 期望 | 实际 | 命中 | 原因码 |");
        lines.add("| --- | --- | --- | --- | --- | --- |");
        for (GoldCaseResult r : report.cases()) {
            lines.add("| " + r.caseId() + " | " + (r.negative() ? "是" : "否") + " | "
                    + r.expected().label() + " | " + r.actual().label() + " | "
                    + (r.hit() ? "Y" : "N") + " | " + safe(r.reasonCode()) + " |");
        }
        return String.join("\n", lines) + "\n";
    }

    private static String safe(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    private static double round(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }
}
