package com.imagingai.consistency.modelgateway;

import java.time.Instant;

/** 一次模型调用的可审计元数据：model / prompt_hash / latency_ms / usage / request_id / 是否降级。 */
public record AuditCallMetadata(
        String requestId,
        String model,
        String promptHash,
        long latencyMs,
        String usage,
        boolean degraded,
        String errorCode,
        Instant calledAt) {
}
