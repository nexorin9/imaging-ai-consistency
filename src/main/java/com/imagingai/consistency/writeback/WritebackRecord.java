package com.imagingai.consistency.writeback;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.imagingai.consistency.state.IdempotencyKey;

/** 台账写回请求体：按规格 12 字段逐字段赋值；一致率用分子分母原值计算，不先取整。 */
public record WritebackRecord(
        String batchId, String modelName, String modelVersion, String examNo,
        String verdict, String basisText, double consistencyRate,
        int numerator, int denominator, String reviewedBy, String reviewedAt,
        String idempotencyKey) {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static WritebackRecord of(String batchId, String modelName, String modelVersion,
                                     String examNo, String verdict, String basisText,
                                     int numerator, int denominator, String reviewedBy,
                                     String reviewedAt) {
        if (denominator <= 0) {
            throw new IllegalArgumentException("分母必须为正整数，拒绝写回无意义一致率");
        }
        if (numerator < 0 || numerator > denominator) {
            throw new IllegalArgumentException("分子必须落在 [0, denominator]");
        }
        double rate = (double) numerator / (double) denominator;
        return new WritebackRecord(batchId, modelName, modelVersion, examNo, verdict, basisText,
                rate, numerator, denominator, reviewedBy, reviewedAt,
                IdempotencyKey.of(batchId, modelVersion, examNo).value());
    }

    /** 从补偿队列落盘的 payload 还原写回请求体。 */
    public static WritebackRecord fromJson(String json) {
        try {
            JsonNode n = MAPPER.readTree(json);
            return new WritebackRecord(
                    n.get("batch_id").asText(), n.get("model_name").asText(),
                    n.get("model_version").asText(), n.get("exam_no").asText(),
                    n.get("verdict").asText(), n.get("basis_text").asText(),
                    n.get("consistency_rate").asDouble(),
                    n.get("numerator").asInt(), n.get("denominator").asInt(),
                    n.get("reviewed_by").asText(), n.get("reviewed_at").asText(),
                    n.get("idempotency_key").asText());
        } catch (Exception e) {
            throw new IllegalArgumentException("补偿队列写回 payload 损坏：" + e.getMessage(), e);
        }
    }

    public String toJson() {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("idempotency_key 不得为空");
        }
        ObjectNode node = MAPPER.createObjectNode();
        node.put("batch_id", batchId);
        node.put("model_name", modelName);
        node.put("model_version", modelVersion);
        node.put("exam_no", examNo);
        node.put("verdict", verdict);
        node.put("basis_text", basisText);
        node.put("consistency_rate", consistencyRate);
        node.put("numerator", numerator);
        node.put("denominator", denominator);
        node.put("reviewed_by", reviewedBy);
        node.put("reviewed_at", reviewedAt);
        node.put("idempotency_key", idempotencyKey);
        return node.toString();
    }
}
