package com.imagingai.consistency.report;

import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.Verdict;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 结论落盘 —— 评审方能直接打开、直接复算的产物。
 *
 * <p>产出两份 CSV：{@code verdicts.csv}（一致 / 部分一致 / 不一致）与
 * {@code pending-review.csv}（需人工判定与单列项）。两份列结构一致，可直接并表。
 * CSV 用 UTF-8 with BOM，院内 Excel 双击打开不乱码。</p>
 */
public final class VerdictCsvWriter {

    /** 产物列。顺序即评审方的阅读顺序：先看结论，再看依据，最后点回原句。 */
    public static final String[] COLUMNS = {
            "batch_id",
            "verdict_id",
            "exam_no",
            "model_version",
            "delivery_batch",
            "verdict",
            "site_verdict",
            "size_verdict",
            "quantity_verdict",
            "size_diff_mm",
            "size_tolerance_mm",
            "rule_ids",
            "reason_code",
            "note",
            "report_evidence",
            "report_source",
            "report_line",
            "ai_evidence",
            "ai_source",
            "ai_line"
    };

    private VerdictCsvWriter() {
    }

    /** 写两份产物。 */
    public static List<Path> write(Path outDir, List<Verdict> verdicts) throws IOException {
        Files.createDirectories(outDir);

        List<Verdict> comparable = new ArrayList<>();
        List<Verdict> pending = new ArrayList<>();
        for (Verdict v : verdicts) {
            if (v.overall().isComparable()) {
                comparable.add(v);
            } else {
                pending.add(v);
            }
        }

        Path verdictsFile = outDir.resolve("verdicts.csv");
        Path pendingFile = outDir.resolve("pending-review.csv");
        writeCsv(verdictsFile, comparable);
        writeCsv(pendingFile, pending);
        return List.of(verdictsFile, pendingFile);
    }

    private static void writeCsv(Path file, List<Verdict> verdicts) throws IOException {
        try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            writer.write('﻿');
            writer.write(String.join(",", COLUMNS));
            writer.write("\r\n");
            for (Verdict v : verdicts) {
                writer.write(String.join(",", row(v)));
                writer.write("\r\n");
            }
        }
    }

    private static List<String> row(Verdict v) {
        List<String> cells = new ArrayList<>();
        cells.add(v.batchId());
        cells.add(v.verdictId());
        cells.add(v.examNo());
        cells.add(v.modelVersion());
        cells.add(v.deliveryBatch());
        cells.add(v.overall().label());
        cells.add(v.site() == null ? "" : v.site().label());
        cells.add(v.size() == null ? "" : v.size().label());
        cells.add(v.quantity() == null ? "" : v.quantity().label());
        cells.add(v.sizeDiffMm() == null ? "" : trimNumber(v.sizeDiffMm()));
        cells.add(v.sizeToleranceMm() == null ? "" : trimNumber(v.sizeToleranceMm()));
        cells.add(String.join("|", v.ruleIds()));
        cells.add(v.reasonCode());
        cells.add(v.note());
        cells.add(v.reportEvidence());
        cells.add(v.reportSource());
        cells.add(v.reportLine() == null ? "" : String.valueOf(v.reportLine()));
        cells.add(v.aiEvidence());
        cells.add(v.aiSource());
        cells.add(v.aiLine() == null ? "" : String.valueOf(v.aiLine()));
        return cells.stream().map(VerdictCsvWriter::escape).toList();
    }

    private static String trimNumber(Double value) {
        if (value == null) {
            return "";
        }
        if (value == Math.floor(value) && !value.isInfinite()) {
            return String.valueOf(value.longValue());
        }
        return String.valueOf(value);
    }

    /** CSV 字段转义：含逗号 / 引号 / 换行 / 首尾空白的字段加引号。 */
    static String escape(String raw) {
        if (raw == null) {
            return "";
        }
        boolean needQuote = raw.indexOf(',') >= 0 || raw.indexOf('"') >= 0
                || raw.indexOf('\n') >= 0 || raw.indexOf('\r') >= 0
                || !raw.equals(raw.trim());
        if (!needQuote) {
            return raw;
        }
        return '"' + raw.replace("\"", "\"\"") + '"';
    }

    /** 供测试与复核使用：读取产物（去掉 BOM）。 */
    public static List<String> readLines(Path file) throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        if (!lines.isEmpty() && lines.get(0).startsWith("﻿")) {
            lines.set(0, lines.get(0).substring(1));
        }
        return lines;
    }

    /** 结论类型的中文标签集合（供外部复用）。 */
    public static String labelOf(OverallVerdict verdict) {
        return verdict.label();
    }
}
