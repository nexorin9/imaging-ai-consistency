package com.imagingai.consistency.metrics;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 批次指标注册表：指标一旦生成即冻结；同批次重复冻结显式报错，重跑必须走新批次。
 */
public final class MetricsRegistry {

    private final Map<String, BatchMetrics> snapshots = new ConcurrentHashMap<>();

    /** 冻结一份不可变指标快照。 */
    public BatchMetrics freeze(BatchMetrics metrics) {
        if (metrics == null) {
            throw new IllegalArgumentException("指标快照不能为空");
        }
        BatchMetrics existing = snapshots.putIfAbsent(metrics.batchId(), metrics);
        if (existing != null) {
            throw new IllegalStateException("批次 " + metrics.batchId() + " 指标已冻结，重跑请使用新批次");
        }
        return metrics;
    }

    public BatchMetrics get(String batchId) {
        return snapshots.get(batchId);
    }

    public int size() {
        return snapshots.size();
    }
}
