package com.imagingai.consistency.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 基线对比产物写入器：JSON 供机检，Markdown 供评审。两者都不含时间戳。 */
public final class BenchmarkReportWriter {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static List<Path> write(Path dir, BenchmarkReport report) throws IOException {
        Files.createDirectories(dir);
        Path json = dir.resolve("benchmark-baseline.json");
        Path md = dir.resolve("benchmark-baseline.md");
        Files.writeString(json, MAPPER.writerWithDefaultPrettyPrinter()
                .writeValueAsString(json(report)) + "\n", StandardCharsets.UTF_8);
        Files.writeString(md, markdown(report), StandardCharsets.UTF_8);
        return List.of(json, md);
    }

    private static Map<String, Object> json(BenchmarkReport r) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("case_set", r.caseSet());
        root.put("baseline", r.baselineName());
        root.put("product", r.productName());
        root.put("baseline_tolerance_mm", r.baselineToleranceMm());
        root.put("random_seed", BenchmarkRunner.FIXED_SEED);
        root.put("randomness_note", "无随机数调用；夹具顺序与配对顺序固定");
        root.put("total", r.total());
        root.put("baseline_correct", r.baselineCorrect());
        root.put("product_correct", r.productCorrect());
        root.put("baseline_misjudged", r.baselineMisjudged());
        root.put("product_misjudged", r.productMisjudged());
        root.put("baseline_accuracy", round(r.baselineAccuracy()));
        root.put("product_accuracy", round(r.productAccuracy()));
        root.put("accuracy_delta", round(r.accuracyDelta()));
        root.put("error_types", new LinkedHashMap<>(r.baselineErrorTypes()));
        root.put("fingerprint", r.fingerprint());
        List<Map<String, Object>> cases = new ArrayList<>();
        for (BenchmarkCase c : r.cases()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("case_id", c.caseId());
            row.put("expected_verdict", c.expectedVerdict());
            row.put("expected_class", c.expected().name());
            row.put("baseline", c.baseline().name());
            row.put("product", c.product().name());
            row.put("baseline_reason_code", c.baselineReasonCode());
            row.put("baseline_reason", c.baselineReason());
            row.put("product_reason_code", c.productReasonCode());
            row.put("error_type", c.errorType());
            row.put("baseline_hit", c.baselineHit());
            row.put("product_hit", c.productHit());
            cases.add(row);
        }
        root.put("cases", cases);
        return root;
    }

    private static String markdown(BenchmarkReport r) {
        StringBuilder sb = new StringBuilder();
        sb.append("# 基线对比 benchmark\n\n");
        sb.append("- 夹具：`").append(r.caseSet()).append("`，共 ").append(r.total()).append(" 例，输入顺序固定\n");
        sb.append("- 基线：").append(r.baselineName()).append("\n");
        sb.append("- 产品：").append(r.productName()).append("\n");
        sb.append("- 随机种子：").append(BenchmarkRunner.FIXED_SEED)
                .append("（无随机数调用；两次运行指纹一致）\n");
        sb.append("- 报告指纹：").append(r.fingerprint()).append("\n\n");

        sb.append("## 三个数\n\n");
        sb.append("| 指标 | 基线 | 本产品 | 差异（产品-基线） |\n");
        sb.append("| --- | ---: | ---: | ---: |\n");
        sb.append("| 一致率（判对/总数） | ").append(pct(r.baselineAccuracy()))
                .append(" | ").append(pct(r.productAccuracy()))
                .append(" | ").append(pct(r.accuracyDelta())).append(" |\n");
        sb.append("| 判对例数 | ").append(r.baselineCorrect()).append(" | ")
                .append(r.productCorrect()).append(" | +")
                .append(r.productCorrect() - r.baselineCorrect()).append(" |\n");
        sb.append("| 误判例数 | ").append(r.baselineMisjudged()).append(" | ")
                .append(r.productMisjudged()).append(" | ")
                .append(r.productMisjudged() - r.baselineMisjudged()).append(" |\n\n");

        sb.append("## 基线误判按错误类型分布\n\n");
        sb.append("| 错误类型 | 条数 | 说明 |\n| --- | ---: | --- |\n");
        r.baselineErrorTypes().forEach((type, count) ->
                sb.append("| ").append(type).append(" | ").append(count)
                        .append(" | ").append(explanation(type)).append(" |\n"));
        if (r.baselineErrorTypes().isEmpty()) {
            sb.append("| (无) | 0 | 基线无误判 |\n");
        }
        sb.append("\n");

        sb.append("## 差异明细（基线与产品结论不同）\n\n");
        sb.append("| case_id | 期望 | 基线 | 产品 | 错误类型 | 基线判据 |\n");
        sb.append("| --- | --- | --- | --- | --- | --- |\n");
        for (BenchmarkCase c : r.cases()) {
            if (c.baseline() == c.product()) {
                continue;
            }
            sb.append("| ").append(c.caseId()).append(" | ").append(c.expectedVerdict())
                    .append(" | ").append(c.baseline().name())
                    .append(" | ").append(c.product().name())
                    .append(" | ").append(empty(c.errorType()))
                    .append(" | ").append(cell(c.baselineReason())).append(" |\n");
        }
        sb.append("\n## 逐例对照\n\n");
        sb.append("| case_id | 期望 | 基线 | 产品 | 基线命中 | 产品命中 |\n");
        sb.append("| --- | --- | --- | --- | --- | --- |\n");
        for (BenchmarkCase c : r.cases()) {
            sb.append("| ").append(c.caseId()).append(" | ").append(c.expectedVerdict())
                    .append(" | ").append(c.baseline().name())
                    .append(" | ").append(c.product().name())
                    .append(" | ").append(c.baselineHit() ? "Y" : "N")
                    .append(" | ").append(c.productHit() ? "Y" : "N").append(" |\n");
        }
        return sb.toString();
    }

    private static String explanation(String type) {
        return switch (type) {
            case "SYNONYM_PARAPHRASE_AS_INCONSISTENT" -> "部位同义异述（编码相同、字面不同）被基线误判为不一致";
            case "SITE_UNRECOGNIZED_AS_INCONSISTENT" -> "未命中词表的部位被基线当成不一致，产品判需人工判定";
            case "QUANTITY_OR_PARTIAL_IGNORED" -> "基线没有数量维度，忽略部分一致";
            case "BINDING_AMBIGUITY_IGNORED" -> "基线不看绑定唯一性，歧义也照判";
            case "DEFAULT_TOLERANCE_APPLIED" -> "基线私自套用固定容差，产品未配置则拒判";
            case "REPORT_ABSENT_IGNORED" -> "基线忽略报告侧缺席";
            case "AI_ABSENT_IGNORED" -> "基线忽略厂商标注缺席";
            case "LISTED_SEPARATELY_IGNORED" -> "基线把未被报告采纳的标注混入结论";
            default -> "其他差异，见逐例明细";
        };
    }

    private static String empty(String s) {
        return s == null || s.isEmpty() ? "-" : s;
    }

    private static String cell(String s) {
        return empty(s).replace("|", "\\|").replace("\n", " ");
    }

    private static String pct(double v) {
        return String.format("%.2f%%", v * 100.0);
    }

    private static double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
