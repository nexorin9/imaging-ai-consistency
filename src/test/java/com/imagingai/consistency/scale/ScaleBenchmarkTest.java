package com.imagingai.consistency.scale;

import com.imagingai.consistency.scale.ScaleBenchmarkRunner.RunResult;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 数百例规模基准：复算一致、分块内存不线性、两次耗时波动有数。 */
class ScaleBenchmarkTest {

    private static Path stress() {
        return Path.of("tests", "stress", "cases.ndjson");
    }

    @Test
    void 六百例分块跑通且复算无差异() throws IOException {
        ScaleBenchmarkRunner runner = new ScaleBenchmarkRunner();
        runner.run(stress(), 50, "scale-test-warmup");

        Path small = Files.createTempFile("scale-test-small", ".ndjson");
        List<String> lines = Files.readAllLines(stress(), StandardCharsets.UTF_8).stream()
                .filter(l -> !l.isBlank() && !l.contains("\"_meta\"")).toList();
        int totalCases = lines.size();
        int emptyCases = (int) lines.stream()
                .filter(l -> l.contains("\"report_findings\": []") && l.contains("\"ai_annotations\": []"))
                .count();
        Files.write(small, lines.stream().limit(300).toList(), StandardCharsets.UTF_8);
        RunResult smallRun = runner.run(small, 50, "scale-test-small");
        List<RunResult> a = new ArrayList<>();
        List<RunResult> b = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            a.add(runner.run(stress(), 50, "scale-test-1-" + i));
            b.add(runner.run(stress(), 50, "scale-test-2-" + i));
        }
        RunResult first = ScaleBenchmarkRunner.medianOf(a);
        RunResult second = ScaleBenchmarkRunner.medianOf(b);
        ScaleReport report = ScaleReport.of(totalCases, 50, smallRun, first, second);
        System.out.println("SCALE_TEST n=" + totalCases + " seconds=" + String.format("%.3f", first.totalNanos() / 1e9)
                + "/" + String.format("%.3f", second.totalNanos() / 1e9)
                + " variance=" + String.format("%.4f", report.timeVariance())
                + " peak_mb=" + String.format("%.2f", first.peakGrowthBytes() / 1048576.0)
                + " small_peak_mb=" + String.format("%.2f", smallRun.peakGrowthBytes() / 1048576.0)
                + " memory_ratio=" + String.format("%.2f", report.memoryGrowthRatio()));

        assertEquals(300, smallRun.total());
        assertEquals(totalCases, first.total());
        assertEquals(totalCases - emptyCases + 1, first.recheckRows(),
                "逐例行（空集合不产结论）+ 1 条合计行");
        assertEquals(0, first.recheckDifferences());
        assertEquals(0, second.recheckDifferences());
        assertTrue(report.correctnessOk());
        assertTrue(report.memoryOk(), "堆常驻增量不应随 N 线性增长");
        assertTrue(report.passed(), "耗时波动也须在 20% 内");
        assertEquals(5, first.stageNanos().size());
    }
}
