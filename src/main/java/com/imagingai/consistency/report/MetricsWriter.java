package com.imagingai.consistency.report;

import com.imagingai.consistency.metrics.BatchMetrics;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** 指标快照落盘：可被复算校验器读回的评估表行 + 冻结快照 JSON。 */
public final class MetricsWriter {

    private MetricsWriter() {
    }

    public static List<Path> write(Path outDir, BatchMetrics metrics) throws IOException {
        Files.createDirectories(outDir);
        Path csv = outDir.resolve("metrics.csv");
        Path json = outDir.resolve("metrics-snapshot.json");

        String rate = metrics.consistencyRate() == null
                ? "-" : String.format(Locale.ROOT, "%.2f%%", metrics.consistencyRate() * 100);
        String row = String.join(",",
                VerdictCsvWriter.escape(metrics.batchId()),
                VerdictCsvWriter.escape(metrics.formula()),
                String.valueOf(metrics.plannedCount()),
                String.valueOf(metrics.consistentCount()),
                VerdictCsvWriter.escape(rate),
                "已判定",
                VerdictCsvWriter.escape(metrics.evaluationLine()),
                VerdictCsvWriter.escape(metrics.generatedAt().toString()));
        Files.writeString(csv,
                "\uFEFFbatch_id,formula,denominator,numerator,rate,verdict,evaluation_line,generated_at\r\n"
                        + row + "\r\n", StandardCharsets.UTF_8);

        String snapshot = "{\"batch_id\":\"" + VerdictCsvWriter.escape(metrics.batchId())
                + "\",\"planned\":" + metrics.plannedCount()
                + ",\"consistent\":" + metrics.consistentCount()
                + ",\"inconsistent\":" + metrics.inconsistentCount()
                + ",\"rate\":\"" + (metrics.consistencyRate() == null
                        ? "" : String.format(Locale.ROOT, "%.4f", metrics.consistencyRate()))
                + "\",\"frozen_at\":\"" + metrics.generatedAt() + "\"}\r\n";
        Files.writeString(json, snapshot, StandardCharsets.UTF_8);
        return List.of(csv, json);
    }
}
