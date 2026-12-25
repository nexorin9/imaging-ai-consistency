package com.imagingai.consistency.scale;

import com.imagingai.consistency.scale.ScaleBenchmarkRunner.RunResult;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** 规模基准报告：N 例耗时、堆内存峰值、分阶段占比与复算结论。 */
public final class ScaleReportWriter {

    public static Path write(Path dir, ScaleReport report) throws IOException {
        Files.createDirectories(dir);
        Path file = dir.resolve("scale-benchmark.md");
        RunResult first = report.timedRuns().get(0);
        RunResult second = report.timedRuns().get(1);
        StringBuilder sb = new StringBuilder();
        sb.append("# 数百例规模基准\n\n");
        sb.append("- 压力集：`tests/stress/cases.ndjson`，固定种子 20261219，无患者明细；与 `tests/gold/` 输入哈希无交集\n");
        sb.append("- 规模：N = ").append(report.n()).append(" 例；取回分块 ").append(report.chunkSize()).append(" 例/批\n");
        sb.append("- 计时口径：每组运行 15 遍取各阶段中位数，共两组，比较两组总耗时\n");
        sb.append("- 耗时：两次 ").append(sec(first.totalNanos())).append("s / ")
                .append(sec(second.totalNanos())).append("s，波动 ")
                .append(String.format(Locale.ROOT, "%.2f%%", report.timeVariance() * 100.0))
                .append("（阈值 20%）\n");
        sb.append("- 堆内存常驻增量：N/2 = ").append(mb(report.smallRun().peakGrowthBytes()))
                .append(" MB；N = ").append(mb(first.peakGrowthBytes()))
                .append(" MB，增长比 ").append(String.format(Locale.ROOT, "%.2f", report.memoryGrowthRatio()))
                .append("（阈值 1.5，即不随 N 线性增长）\n");
        sb.append("- 已用堆绝对值：N/2 基线 ").append(mb(report.smallRun().baselineHeapBytes()))
                .append(" MB → 峰值 ").append(mb(report.smallRun().peakHeapBytes()))
                .append(" MB；N 基线 ").append(mb(first.baselineHeapBytes()))
                .append(" MB → 峰值 ").append(mb(first.peakHeapBytes())).append(" MB\n");
        sb.append("- 复算校验：逐例 + 合计共 ").append(first.recheckRows()).append(" 行，差异 ")
                .append(first.recheckDifferences()).append(" 处；第二次 ").append(second.recheckRows())
                .append(" 行，差异 ").append(second.recheckDifferences()).append(" 处\n");
        sb.append("- 总判定：").append(report.passed() ? "PASS" : "FAIL").append("\n\n");

        sb.append("## 分阶段耗时（第一次计时运行）\n\n");
        sb.append("| 阶段 | 毫秒 | 占比 |\n| --- | ---: | ---: |\n");
        for (String stage : ScaleBenchmarkRunner.STAGES) {
            long nanos = first.stageNanos().get(stage);
            double share = first.totalNanos() == 0 ? 0.0 : (double) nanos / first.totalNanos();
            sb.append("| ").append(stage).append(" | ").append(String.format(Locale.ROOT, "%.2f", nanos / 1e6))
                    .append(" | ").append(String.format(Locale.ROOT, "%.2f%%", share * 100.0)).append(" |\n");
        }
        sb.append("\n## 分阶段耗时（第二次计时运行）\n\n");
        sb.append("| 阶段 | 毫秒 | 占比 |\n| --- | ---: | ---: |\n");
        for (String stage : ScaleBenchmarkRunner.STAGES) {
            long nanos = second.stageNanos().get(stage);
            double share = second.totalNanos() == 0 ? 0.0 : (double) nanos / second.totalNanos();
            sb.append("| ").append(stage).append(" | ").append(String.format(Locale.ROOT, "%.2f", nanos / 1e6))
                    .append(" | ").append(String.format(Locale.ROOT, "%.2f%%", share * 100.0)).append(" |\n");
        }
        sb.append("\n## 口径说明\n\n");
        sb.append("- 取数：按 chunk 读 NDJSON 并反序列化；取值：finding 归一到统一内部结构；对拍：三维判定；\n");
        sb.append("  指标：写合计行并用 R10 复算器读回；导出：逐例结论与逐例评估表行落临时文件。\n");
        sb.append("- 内存数字取自每个 chunk 结束后 `System.gc()` 的已用堆峰值减去运行前基线，\n");
        sb.append("  保留全批 verdict 的实现会随 N 线性增长，本实现只保留当前 chunk。\n");
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
        return file;
    }

    private static String sec(long nanos) {
        return String.format(Locale.ROOT, "%.3f", nanos / 1e9);
    }

    private static String mb(long bytes) {
        return String.format(Locale.ROOT, "%.2f", bytes / (1024.0 * 1024.0));
    }
}
