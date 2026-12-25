package com.imagingai.consistency.state;

/** 补偿队列条目：失败原因、已重试次数与下次重投时间均可查。 */
public record CompensationItem(String idemKey, String batchId, String examNo, String payload,
                               String errorCode, String reason, int retryCount,
                               String nextAttemptAt, String state) {
}
