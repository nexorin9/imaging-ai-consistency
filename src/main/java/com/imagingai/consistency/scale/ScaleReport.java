package com.imagingai.consistency.scale;

import com.imagingai.consistency.scale.ScaleBenchmarkRunner.RunResult;

import java.util.List;

/** 两次同规模运行 + 一次半规模运行的汇总，含时间与内存实测数字。 */
public record ScaleReport(
        int n,
        int chunkSize,
        RunResult smallRun,
        List<RunResult> timedRuns,
        double timeVariance,
        double memoryGrowthRatio,
        boolean memoryOk,
        boolean correctnessOk,
        boolean passed) {

    private static final long MIN_HEAP_FLOOR = 1024L * 1024L;
    private static final double MAX_TIME_VARIANCE = 0.20;
    private static final double MAX_MEMORY_GROWTH = 1.5;

    public static ScaleReport of(int n, int chunkSize, RunResult small, RunResult first, RunResult second) {
        long a = Math.max(1L, first.totalNanos());
        long b = Math.max(1L, second.totalNanos());
        double variance = (double) Math.max(a, b) / Math.min(a, b) - 1.0;
        double ratio = (double) Math.max(0L, first.peakGrowthBytes())
                / Math.max(MIN_HEAP_FLOOR, Math.max(0L, small.peakGrowthBytes()));
        boolean correctness = first.recheckDifferences() == 0 && second.recheckDifferences() == 0
                && first.recheckRows() == first.verdictRows() + 1
                && second.recheckRows() == second.verdictRows() + 1;
        boolean memory = ratio <= MAX_MEMORY_GROWTH;
        return new ScaleReport(n, chunkSize, small, List.of(first, second),
                variance, ratio, memory, correctness,
                memory && correctness && variance <= MAX_TIME_VARIANCE);
    }
}
