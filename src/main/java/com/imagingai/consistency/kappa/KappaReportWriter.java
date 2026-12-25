package com.imagingai.consistency.kappa;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Kappa 报告写入器：数值 + 四分类矩阵 + 分歧清单。 */
public final class KappaReportWriter {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static List<Path> write(Path dir, KappaReport report) throws IOException {
        Files.createDirectories(dir);
        Path json = dir.resolve("kappa-agreement.json");
        Path md = dir.resolve("kappa-agreement.md");
        Files.writeString(json, MAPPER.writerWithDefaultPrettyPrinter()
                .writeValueAsString(json(report)) + "\n", StandardCharsets.UTF_8);
        Files.writeString(md, markdown(report), StandardCharsets.UTF_8);
        return List.of(json, md);
    }

    private static Map<String, Object> json(KappaReport r) {
        KappaResult k = r.result();
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("labels", k.labels());
        root.put("total", k.total());
        root.put("agreements", k.agreements());
        root.put("disagreements", k.disagreements());
        root.put("observed_agreement", round(k.observedAgreement()));
        root.put("expected_agreement", round(k.expectedAgreement()));
        root.put("kappa", round(k.kappa()));
        root.put("primary_counts", k.primaryCounts());
        root.put("secondary_counts", k.secondaryCounts());
        root.put("confusion_primary_rows_secondary_cols", k.confusion());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (KappaReport.Disagreement d : r.disagreements()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("case_id", d.caseId());
            row.put("primary_verdict", d.primaryVerdict());
            row.put("primary_basis", d.primaryBasis());
            row.put("secondary_verdict", d.secondaryVerdict());
            row.put("secondary_basis", d.secondaryBasis());
            row.put("adjudicated_verdict", d.adjudicatedVerdict());
            row.put("adjudicator", d.adjudicator());
            row.put("adjudicated_at", d.adjudicatedAt());
            rows.add(row);
        }
        root.put("disagreement_items", rows);
        return root;
    }

    private static String markdown(KappaReport r) {
        KappaResult k = r.result();
        StringBuilder sb = new StringBuilder();
        sb.append("# 双标注一致性（Cohen's Kappa）\n\n");
        sb.append("- 例数：").append(k.total()).append("；一致 ").append(k.agreements())
                .append("；分歧 ").append(k.disagreements()).append('\n');
        sb.append("- 实际一致率 po = ").append(fmt(k.observedAgreement())).append('\n');
        sb.append("- 偶然一致率 pe = ").append(fmt(k.expectedAgreement())).append('\n');
        sb.append("- Cohen's Kappa = (po - pe) / (1 - pe) = ").append(fmt(k.kappa())).append('\n');
        sb.append("- 判定类别：").append(String.join(" / ", k.labels())).append("\n\n");

        sb.append("## 四分类矩阵（行=主标，列=二标）\n\n");
        sb.append("| 主标\\二标 |");
        for (String label : k.labels()) {
            sb.append(' ').append(label).append(" |");
        }
        sb.append('\n').append("| --- |");
        for (int i = 0; i < k.labels().size(); i++) {
            sb.append(" ---: |");
        }
        sb.append('\n');
        for (int i = 0; i < k.labels().size(); i++) {
            sb.append('|').append(k.labels().get(i)).append('|');
            for (int j = 0; j < k.labels().size(); j++) {
                sb.append(" ").append(k.confusion().get(i).get(j)).append(" |");
            }
            sb.append('\n');
        }
        sb.append("\n## 分歧清单（供医务部裁定）\n\n");
        if (r.disagreements().isEmpty()) {
            sb.append("两份标注完全一致，无分歧条目。\n");
        } else {
            sb.append("| case_id | 主标 | 主标依据 | 二标 | 二标依据 | 裁定 | 裁定人 | 时间 |\n");
            sb.append("| --- | --- | --- | --- | --- | --- | --- | --- |\n");
            for (KappaReport.Disagreement d : r.disagreements()) {
                sb.append('|').append(d.caseId()).append('|').append(d.primaryVerdict())
                        .append('|').append(cell(d.primaryBasis()))
                        .append('|').append(d.secondaryVerdict())
                        .append('|').append(cell(d.secondaryBasis()))
                        .append('|').append(d.adjudicatedVerdict() == null ? "-" : d.adjudicatedVerdict())
                        .append('|').append(d.adjudicator() == null || d.adjudicator().isEmpty()
                                ? "-" : d.adjudicator())
                        .append('|').append(d.adjudicatedAt() == null || d.adjudicatedAt().isEmpty()
                                ? "-" : d.adjudicatedAt()).append("|\n");
            }
        }
        return sb.toString();
    }

    private static String cell(String s) {
        return s == null ? "-" : s.replace("|", "\\|").replace("\n", " ");
    }

    private static String fmt(double v) {
        return String.format("%.6f", v);
    }

    private static double round(double v) {
        return Math.round(v * 1000000.0) / 1000000.0;
    }
}
