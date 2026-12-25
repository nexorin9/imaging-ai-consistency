package com.imagingai.consistency.writeback;

/** 有界指数退避策略：默认最多 3 次尝试，间隔 100ms → 200ms。 */
public record RetryPolicy(int maxAttempts, long initialBackoffMs, double multiplier) {

    public static final RetryPolicy DEFAULT = new RetryPolicy(3, 100, 2.0);

    public RetryPolicy {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts 至少为 1");
        }
        if (initialBackoffMs < 0 || multiplier < 1.0) {
            throw new IllegalArgumentException("退避间隔与倍率非法");
        }
    }

    /** @param retryNumber 第几次重试（1 起） */
    public long delayMs(int retryNumber) {
        return Math.round(initialBackoffMs * Math.pow(multiplier, Math.max(0, retryNumber - 1)));
    }
}
