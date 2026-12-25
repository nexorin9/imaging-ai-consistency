package com.imagingai.consistency.modelgateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 归并结论结构契约：{"findings":[{"ai_text","report_text","same_object","reason"}]}。
 *
 * <p>逐字段类型与必填校验；出现一致率 / 分母 / 判定字段视为模型越权，
 * 按 MODEL_SCHEMA 拒绝并走降级，绝不让模型触碰指标与业务状态。</p>
 */
public final class MergeShape {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> FORBIDDEN_FIELDS = Set.of(
            "consistency_rate", "denominator", "numerator", "verdict", "ratio", "rate", "样本量");

    private MergeShape() {
    }

    public static List<MergeFinding> parse(String json) {
        JsonNode root;
        try {
            root = MAPPER.readTree(json);
        } catch (IOException e) {
            throw new ModelGatewayException("MODEL_SCHEMA", "模型响应不是合法 JSON", e);
        }
        if (root == null || !root.isObject() || !root.has("findings") || !root.get("findings").isArray()) {
            throw new ModelGatewayException("MODEL_SCHEMA", "模型响应缺少 findings 数组");
        }
        rejectForbidden(root);
        JsonNode arr = root.get("findings");
        List<MergeFinding> findings = new ArrayList<>();
        for (int i = 0; i < arr.size(); i++) {
            JsonNode f = arr.get(i);
            if (!f.isObject()) {
                throw new ModelGatewayException("MODEL_SCHEMA", "findings[" + i + "] 不是对象");
            }
            rejectForbidden(f);
            requireString(f, "ai_text", i);
            requireString(f, "report_text", i);
            requireString(f, "reason", i);
            JsonNode same = f.get("same_object");
            if (same == null || !same.isBoolean()) {
                throw new ModelGatewayException("MODEL_SCHEMA", "findings[" + i + "].same_object 必须是布尔值");
            }
            findings.add(new MergeFinding(
                    f.get("ai_text").asText(),
                    f.get("report_text").asText(),
                    same.asBoolean(),
                    f.get("reason").asText()));
        }
        return findings;
    }

    private static void requireString(JsonNode node, String field, int index) {
        JsonNode v = node.get(field);
        if (v == null || !v.isTextual()) {
            throw new ModelGatewayException("MODEL_SCHEMA",
                    "findings[" + index + "]." + field + " 必须是字符串");
        }
    }

    private static void rejectForbidden(JsonNode node) {
        var fields = node.fieldNames();
        while (fields.hasNext()) {
            String name = fields.next();
            if (FORBIDDEN_FIELDS.contains(name)) {
                throw new ModelGatewayException("MODEL_PROTOCOL",
                        "模型输出越权字段 " + name + "（模型不得输出一致率/分母/判定），视为协议错误并降级");
            }
        }
    }
}
