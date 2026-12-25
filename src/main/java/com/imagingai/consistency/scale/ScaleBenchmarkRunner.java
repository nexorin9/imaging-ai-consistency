package com.imagingai.consistency.scale;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.imagingai.consistency.compare.VerdictEngine;
import com.imagingai.consistency.gold.GoldCase;
import com.imagingai.consistency.gold.GoldFixtureLoader;
import com.imagingai.consistency.metrics.FormulaVerifier;
import com.imagingai.consistency.metrics.RecheckReport;
import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.ReportFinding;
import com.imagingai.consistency.model.Verdict;
import com.imagingai.consistency.parse.ReportTextParser;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 数百例规模基准：按固定 chunk 取回、逐 chunk 处理，不保留全批结论。
 *
 * <p>五个阶段分别计时；导出的评估表用 R10 复算校验器逐行读回核对。
 * 内存只看 chunk 处理完并 GC 后的常驻增量，因此不随 N 线性增长。</p>
 */
public final class ScaleBenchmarkRunner {

    public static final List<String> STAGES =
            List.of("取数", "取值", "对拍", "指标", "导出");

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private static final String FORMULA = "CONSISTENT/plannedCount（分母=计划抽查例数）";

    public record RunResult(
            String batchId,
            int total,
            int chunkSize,
            Map<String, Long> stageNanos,
            long totalNanos,
            long baselineHeapBytes,
            long peakHeapBytes,
            long peakGrowthBytes,
            int consistentCount,
            int verdictRows,
            int recheckRows,
            int recheckDifferences) {
    }

    public RunResult run(Path ndjson, int chunkSize, String batchId) throws IOException {
        if (chunkSize <= 0) {
            throw new IllegalArgumentException("chunkSize 必须为正数");
        }
        Runtime runtime = Runtime.getRuntime();
        long[] nanos = new long[STAGES.size()];
        Path dir = Files.createTempDirectory("scale-" + batchId + "-");
        Path verdictCsv = dir.resolve("scale-verdicts.csv");
        Path metricsCsv = dir.resolve("scale-metrics.csv");

        runtime.gc();
        long baseline = usedHeap(runtime);
        long peak = baseline;
        int total = 0;
        int consistent = 0;
        int verdictRows = 0;

        try (BufferedReader reader = Files.newBufferedReader(ndjson, StandardCharsets.UTF_8);
             BufferedWriter verdictWriter = Files.newBufferedWriter(verdictCsv, StandardCharsets.UTF_8);
             BufferedWriter metricsWriter = Files.newBufferedWriter(metricsCsv, StandardCharsets.UTF_8)) {
            verdictWriter.write("case_id,verdict_id,overall,reason_code,exam_no\n");
            metricsWriter.write("\uFEFFbatch_id,formula,denominator,numerator,rate,verdict,evaluation_line,generated_at\n");

            VerdictEngine engine = new VerdictEngine(1.0);
            List<String> chunk = new ArrayList<>(chunkSize);
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.contains("\"_meta\"")) {
                    // 压力集首行是「不参与通过判定」文件头说明，不是用例。
                    continue;
                }
                chunk.add(line);
                if (chunk.size() < chunkSize) {
                    continue;
                }
                ChunkOutcome out = processChunk(chunk, batchId, engine, verdictWriter, metricsWriter, nanos);
                total += out.total;
                consistent += out.consistent;
                verdictRows += out.rows;
                chunk.clear();

                runtime.gc();
                peak = Math.max(peak, usedHeap(runtime));
            }
            if (!chunk.isEmpty()) {
                ChunkOutcome out = processChunk(chunk, batchId, engine, verdictWriter, metricsWriter, nanos);
                total += out.total;
                consistent += out.consistent;
                verdictRows += out.rows;
                runtime.gc();
                peak = Math.max(peak, usedHeap(runtime));
            }

            long metricsStart = System.nanoTime();
            writeTotalRow(metricsWriter, batchId, total, consistent);
            nanos[3] += System.nanoTime() - metricsStart;
        }

        RecheckReport recheck = new FormulaVerifier().verifyOrThrow(metricsCsv);
        long sum = 0;
        for (long n : nanos) {
            sum += n;
        }
        Map<String, Long> stages = new LinkedHashMap<>();
        for (int i = 0; i < STAGES.size(); i++) {
            stages.put(STAGES.get(i), nanos[i]);
        }
        return new RunResult(batchId, total, chunkSize, stages, sum, baseline, peak,
                Math.max(0L, peak - baseline), consistent, verdictRows,
                recheck.rows(), recheck.differences().size());
    }

    /**
     * 多次重复取中位数，压掉 JVM 抖动；阶段耗时也逐阶段取中位数，
     * 保证报告里的分阶段占比之和为 100%。
     */
    public static RunResult medianOf(List<RunResult> results) {
        if (results.isEmpty()) {
            throw new IllegalArgumentException("至少要有一次运行结果");
        }
        RunResult base = results.get(0);
        Map<String, Long> stages = new LinkedHashMap<>();
        long total = 0;
        for (String stage : STAGES) {
            List<Long> values = results.stream().map(r -> r.stageNanos().get(stage)).sorted().toList();
            long median = values.get(values.size() / 2);
            stages.put(stage, median);
            total += median;
        }
        long peakGrowth = results.stream().mapToLong(RunResult::peakGrowthBytes).max().orElse(0L);
        return new RunResult(base.batchId(), base.total(), base.chunkSize(), stages, total,
                base.baselineHeapBytes(), base.baselineHeapBytes() + peakGrowth, peakGrowth,
                base.consistentCount(), base.verdictRows(), base.recheckRows(), base.recheckDifferences());
    }

    private ChunkOutcome processChunk(List<String> lines, String batchId, VerdictEngine engine,
                                      BufferedWriter verdictWriter, BufferedWriter metricsWriter,
                                      long[] nanos) throws IOException {
        long t = System.nanoTime();
        List<GoldCase> cases = new ArrayList<>(lines.size());
        for (String line : lines) {
            cases.add(MAPPER.readValue(line, GoldCase.class));
        }
        nanos[0] += System.nanoTime() - t;

        t = System.nanoTime();
        List<ReportTextParser.ReportExam> reports = new ArrayList<>();
        Map<String, List<AiAnnotation>> ais = new LinkedHashMap<>();
        for (GoldCase c : cases) {
            List<ReportFinding> findings = new ArrayList<>();
            for (GoldCase.Finding f : c.input().reportFindings()) {
                findings.add(GoldFixtureLoader.toReportFinding(c.input(), f));
            }
            reports.add(new ReportTextParser.ReportExam(c.input().examNo(), findings));
            List<AiAnnotation> list = new ArrayList<>();
            for (GoldCase.Finding f : c.input().aiAnnotations()) {
                list.add(GoldFixtureLoader.toAiAnnotation(c.input(), f));
            }
            ais.put(c.input().examNo(), list);
        }
        nanos[1] += System.nanoTime() - t;

        t = System.nanoTime();
        List<Verdict> verdicts = new ArrayList<>();
        for (ReportTextParser.ReportExam exam : reports) {
            verdicts.addAll(engine.compare(batchId, List.of(exam),
                    ais.getOrDefault(exam.examNo(), List.of())));
        }
        nanos[2] += System.nanoTime() - t;

        t = System.nanoTime();
        int consistent = 0;
        int rows = 0;
        for (Verdict v : verdicts) {
            rows++;
            verdictWriter.write(String.join(",",
                    csv(v.examNo()), csv(v.verdictId()), csv(v.overall().name()),
                    csv(v.reasonCode()), csv(v.examNo())) + "\n");
            boolean hit = v.overall() == OverallVerdict.CONSISTENT;
            if (hit) {
                consistent++;
            }
            int num = hit ? 1 : 0;
            String rate = hit ? "100.00%" : "0.00%";
            metricsWriter.write(String.join(",",
                    csv(batchId), csv(FORMULA), "1", String.valueOf(num), rate, "逐例",
                    csv("case=" + v.examNo() + ",planned=1,consistent=" + num), "-") + "\n");
        }
        nanos[4] += System.nanoTime() - t;
        return new ChunkOutcome(cases.size(), consistent, rows);
    }

    private record ChunkOutcome(int total, int consistent, int rows) {
    }

    private static void writeTotalRow(BufferedWriter writer, String batchId,
                                      int total, int consistent) throws IOException {
        double ratio = total == 0 ? 0.0 : (double) consistent / total;
        writer.write(String.join(",",
                csv(batchId), csv(FORMULA), String.valueOf(total), String.valueOf(consistent),
                String.format(Locale.ROOT, "%.2f%%", ratio * 100.0), "合计",
                csv("planned=" + total + ",consistent=" + consistent), "-") + "\n");
    }

    private static long usedHeap(Runtime runtime) {
        return runtime.totalMemory() - runtime.freeMemory();
    }

    private static String csv(String raw) {
        String s = raw == null ? "" : raw;
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }
}
