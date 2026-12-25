package com.imagingai.consistency.state;

/**
 * 幂等键：batch_id + model_version + exam_no 三段确定拼接，落 idempotency_keys 唯一索引。
 *
 * <p>三段均不得含分隔符，避免不同三元组拼出同一个键；批次级派发键为前两段。</p>
 */
public record IdempotencyKey(String batchId, String modelVersion, String examNo) {

    public static final String SEPARATOR = "|";

    public IdempotencyKey {
        requirePart("batch_id", batchId);
        requirePart("model_version", modelVersion);
        requirePart("exam_no", examNo);
    }

    public static IdempotencyKey of(String batchId, String modelVersion, String examNo) {
        return new IdempotencyKey(batchId, modelVersion, examNo);
    }

    public static String batchKey(String batchId, String modelVersion) {
        requirePart("batch_id", batchId);
        requirePart("model_version", modelVersion);
        return batchId + SEPARATOR + modelVersion;
    }

    public String value() {
        return batchId + SEPARATOR + modelVersion + SEPARATOR + examNo;
    }

    @Override
    public String toString() {
        return value();
    }

    private static void requirePart(String name, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " 不得为空（幂等键需三段齐全）");
        }
        if (value.contains(SEPARATOR)) {
            throw new IllegalArgumentException(name + " 不得包含分隔符 " + SEPARATOR);
        }
    }
}
