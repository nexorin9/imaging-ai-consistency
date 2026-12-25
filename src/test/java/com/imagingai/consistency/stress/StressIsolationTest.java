package com.imagingai.consistency.stress;

import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.imagingai.consistency.compare.CriticalValueRules;
import com.imagingai.consistency.compare.VerdictEngine;
import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.model.Anchor;
import com.imagingai.consistency.model.ReportFinding;
import com.imagingai.consistency.model.Verdict;
import com.imagingai.consistency.parse.ReportTextParser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 压力集隔离断言：tests/gold 与 tests/stress 按输入哈希无交集；
 * 压力集只做鲁棒性与性能验证，结果不得写入 reports/gold-matrix.json，也不得声称准确率。
 */
class StressIsolationTest {

    // 压力集脏行含 NaN（Python json.dumps 的非标准字面量），只在此测试解析时放行。
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS.mappedFeature());
    private static final Path GOLD = Path.of("tests", "gold", "cases.json");
    private static final Path STRESS = Path.of("tests", "stress", "cases.ndjson");
    private static final Path GOLD_MATRIX = Path.of("reports", "gold-matrix.json");

    @Test
    void 压力集与金标准输入哈希无交集且边界齐全() throws Exception {
        List<String> stressLines = Files.readAllLines(STRESS, StandardCharsets.UTF_8).stream()
                .filter(l -> !l.isBlank()).toList();
        JsonNode header = MAPPER.readTree(stressLines.get(0));
        assertTrue(header.path("not_for_pass_decision").asBoolean(false),
                "压力集文件头必须标注不参与通过判定");
        assertTrue(header.path("notice").asText().contains("不参与通过判定"));

        Set<String> edges = new HashSet<>();
        List<JsonNode> stressCases = new ArrayList<>();
        for (int i = 1; i < stressLines.size(); i++) {
            JsonNode c = MAPPER.readTree(stressLines.get(i));
            assertTrue(c.path("not_for_pass_decision").asBoolean(false));
            if (c.path("edge_kind").isTextual() && !c.path("edge_kind").asText().isBlank()) {
                edges.add(c.path("edge_kind").asText());
            }
            stressCases.add(c);
        }
        assertTrue(stressCases.size() >= 300, "压力集例数不足: " + stressCases.size());
        assertTrue(edges.containsAll(Set.of("空集合", "超长文本", "缺列", "脏行", "极端尺寸")),
                "五类边界不全: " + edges);
        assertEquals(10, stressCases.stream().filter(c -> c.path("dirty_raw").isTextual()).count(),
                "脏行样例应有 10 条");

        JsonNode goldRoot = MAPPER.readTree(Files.readString(GOLD, StandardCharsets.UTF_8));
        Set<String> goldHashes = new HashSet<>();
        for (JsonNode c : goldRoot.path("cases")) {
            goldHashes.add(inputHash(c));
        }
        Set<String> stressHashes = new HashSet<>();
        for (JsonNode c : stressCases) {
            stressHashes.add(inputHash(c));
        }
        assertEquals(stressCases.size(), stressHashes.size(), "压力集内部输入哈希重复");
        assertTrue(goldHashes.stream().noneMatch(stressHashes::contains),
                "gold 与 stress 按输入哈希存在交集，违反三集隔离");
    }

    @Test
    void 压力集鲁棒性运行不污染金标准矩阵() throws Exception {
        byte[] before = Files.exists(GOLD_MATRIX) ? Files.readAllBytes(GOLD_MATRIX) : new byte[0];
        List<String> lines = Files.readAllLines(STRESS, StandardCharsets.UTF_8).stream()
                .filter(l -> !l.isBlank()).toList();

        List<ReportTextParser.ReportExam> reports = new ArrayList<>();
        List<AiAnnotation> annotations = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            JsonNode input = MAPPER.readTree(lines.get(i)).path("input");
            String examNo = input.path("exam_no").asText();
            List<ReportFinding> findings = new ArrayList<>();
            for (JsonNode f : input.path("report_findings")) {
                findings.add(new ReportFinding(examNo, text(f, "siteText"), text(f, "siteCode"),
                        !f.path("siteCode").isNull() && !f.path("siteCode").asText().isBlank(),
                        number(f, "sizeValue"), text(f, "sizeUnit"),
                        integer(f, "quantity"), false, "stress", new Anchor("stress", i, 0, 0)));
            }
            reports.add(new ReportTextParser.ReportExam(examNo, findings));
            for (JsonNode a : input.path("ai_annotations")) {
                annotations.add(new AiAnnotation(examNo, text(a, "modelVersion"),
                        text(a, "deliveryBatch"), text(a, "siteText"), text(a, "siteCode"),
                        !a.path("siteCode").isNull() && !a.path("siteCode").asText().isBlank(),
                        number(a, "sizeValue"), text(a, "sizeUnit"),
                        integer(a, "quantity"), false, "stress",
                        new Anchor("stress", i, 0, 0), ""));
            }
        }

        VerdictEngine engine = new VerdictEngine(1.0, CriticalValueRules.loadDefault());
        long start = System.nanoTime();
        List<Verdict> first = engine.compare("STRESS", reports, annotations);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        List<Verdict> second = engine.compare("STRESS", reports, annotations);

        assertFalse(first.isEmpty(), "压力集应产生结论，不应静默跳过");
        assertEquals(first.size(), second.size(), "同输入两次运行结果数应一致");
        for (int i = 0; i < first.size(); i++) {
            assertEquals(first.get(i).overall(), second.get(i).overall(),
                    "同输入两次判定应一致: " + first.get(i).verdictId());
        }
        assertTrue(elapsedMs < 10_000, "压力集鲁棒性运行超过 10s: " + elapsedMs + "ms");

        byte[] after = Files.exists(GOLD_MATRIX) ? Files.readAllBytes(GOLD_MATRIX) : new byte[0];
        assertArrayEquals(before, after, "压力集结果不得写入 reports/gold-matrix.json");
        System.out.println("STRESS_ROBUSTNESS cases=" + lines.size() + " verdicts=" + first.size()
                + " elapsed_ms=" + elapsedMs + " gold_matrix_unchanged=true");
    }

    /** 与 build_stress.py 的 input_hash 完全同口径： exam_no + 排序后的报告/标注 finding。 */
    private static String inputHash(JsonNode c) throws Exception {
        JsonNode input = c.path("input");
        TreeMap<String, Object> payload = new TreeMap<>();
        payload.put("exam_no", input.path("exam_no").asText());
        payload.put("report", sortedJson(input.path("report_findings")));
        payload.put("ai", sortedJson(input.path("ai_annotations")));
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        byte[] digest = sha.digest(pyJson(payload).getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) {
            hex.append(String.format("%02x", b & 0xff));
        }
        return hex.toString();
    }

    private static List<String> sortedJson(JsonNode array) {
        List<String> out = new ArrayList<>();
        for (JsonNode n : array) {
            out.add(pyJson(toSortedMap(n)));
        }
        out.sort(String::compareTo);
        return out;
    }

    private static TreeMap<String, Object> toSortedMap(JsonNode node) {
        TreeMap<String, Object> map = new TreeMap<>();
        node.fields().forEachRemaining(e -> {
            JsonNode v = e.getValue();
            if (v.isObject()) {
                map.put(e.getKey(), toSortedMap(v));
            } else if (v.isArray()) {
                List<Object> list = new ArrayList<>();
                for (JsonNode item : v) {
                    list.add(item.isObject() ? toSortedMap(item) : scalar(item));
                }
                map.put(e.getKey(), list);
            } else {
                map.put(e.getKey(), scalar(v));
            }
        });
        return map;
    }

    private static Object scalar(JsonNode v) {
        if (v.isNull() || v.isMissingNode()) {
            return null;
        }
        if (v.isTextual()) {
            return v.asText();
        }
        if (v.isBoolean()) {
            return v.asBoolean();
        }
        if (v.isIntegralNumber()) {
            return v.longValue();
        }
        if (v.isFloatingPointNumber()) {
            return v.doubleValue();
        }
        return v.asText();
    }

    /** Python json.dumps(ensure_ascii=False, sort_keys=True) 的默认分隔符口径。 */
    private static String pyJson(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof String s) {
            return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"")
                    .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\"";
        }
        if (value instanceof Boolean b) {
            return b ? "true" : "false";
        }
        if (value instanceof Long l) {
            return Long.toString(l);
        }
        if (value instanceof Double d) {
            return Double.toString(d);
        }
        if (value instanceof TreeMap<?, ?> map) {
            List<String> parts = new ArrayList<>();
            for (var entry : map.entrySet()) {
                parts.add(pyJson(entry.getKey()) + ": " + pyJson(entry.getValue()));
            }
            return "{" + String.join(", ", parts) + "}";
        }
        if (value instanceof List<?> list) {
            List<String> parts = new ArrayList<>();
            for (Object item : list) {
                parts.add(pyJson(item));
            }
            return "[" + String.join(", ", parts) + "]";
        }
        return String.valueOf(value);
    }

    private static String text(JsonNode node, String key) {
        JsonNode v = node.path(key);
        return v.isNull() || v.isMissingNode() ? null : v.asText();
    }

    private static Double number(JsonNode node, String key) {
        JsonNode v = node.path(key);
        if (!v.isNumber()) {
            return null;
        }
        double d = v.asDouble();
        return Double.isNaN(d) || Double.isInfinite(d) ? null : d;
    }

    private static Integer integer(JsonNode node, String key) {
        JsonNode v = node.path(key);
        return v.isIntegralNumber() ? v.asInt() : null;
    }
}
