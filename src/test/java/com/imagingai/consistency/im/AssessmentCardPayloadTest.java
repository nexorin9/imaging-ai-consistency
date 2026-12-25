package com.imagingai.consistency.im;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.imagingai.consistency.model.DimensionVerdict;
import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.Verdict;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** 评估卡 payload 结构、5 计数、前 5 条分歧截断、按钮值与出站隐私护栏。 */
class AssessmentCardPayloadTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void payloadHasFiveCountsFirstFiveDiscrepanciesAndParseableButtons() throws Exception {
        List<Verdict> verdicts = new ArrayList<>();
        verdicts.add(verdict("V-1", "EXAM-0001", OverallVerdict.CONSISTENT, "R5|R6|R7"));
        verdicts.add(verdict("V-2", "EXAM-0002", OverallVerdict.PARTIAL, "R6"));
        verdicts.add(verdict("V-3", "EXAM-0003", OverallVerdict.INCONSISTENT, "R6"));
        verdicts.add(verdict("V-4", "EXAM-0004", OverallVerdict.NEEDS_REVIEW, "R11"));
        verdicts.add(verdict("V-5", "EXAM-0005", OverallVerdict.LISTED_SEPARATELY, "R8"));
        verdicts.add(verdict("V-6", "EXAM-0006", OverallVerdict.REJECTED, "R11"));
        verdicts.add(verdict("V-7", "EXAM-0007", OverallVerdict.PARTIAL, "R6"));
        verdicts.add(verdict("V-8", "EXAM-0008", OverallVerdict.NEEDS_REVIEW, "R5"));

        String json = AssessmentCardPayload.of("B-1", "CT 肺结节 AI", "v3.2", 120, verdicts).toJson();
        JsonNode root = MAPPER.readTree(json);
        assertEquals("interactive", root.get("msg_type").asText());
        assertTrue(root.get("card").get("header").get("title").get("content").asText().contains("草稿"));
        assertTrue(root.get("card").get("elements").isArray());
        assertTrue(root.get("card").get("elements").size() > 3);

        JsonNode content = root.get("content");
        assertEquals("B-1", content.get("batch_id").asText());
        assertEquals(120, content.get("planned_exams").asInt());
        assertEquals(8, content.get("verdict_rows").asInt());
        assertTrue(content.get("draft").asBoolean());

        JsonNode counts = content.get("counts");
        assertEquals(5, counts.size());
        assertEquals(1, counts.get(0).get("value").asInt()); // consistent
        assertEquals(2, counts.get(1).get("value").asInt()); // partial
        assertEquals(1, counts.get(2).get("value").asInt()); // inconsistent
        assertEquals(2, counts.get(3).get("value").asInt()); // manual
        assertEquals(1, counts.get(4).get("value").asInt()); // unlisted
        assertEquals(1, content.get("rejected").asInt());
        assertEquals(6, content.get("total_discrepancies").asInt());
        assertEquals(5, content.get("discrepancies").size());
        assertEquals("另有 1 条，见评估表", content.get("notice").asText());
        assertTrue(json.contains("另有 1 条，见评估表"));

        JsonNode first = content.get("discrepancies").get(0);
        assertEquals("V-2", first.get("verdict_id").asText());
        assertEquals("EXAM-0002", first.get("exam_no").asText());
        assertEquals("部分一致", first.get("verdict").asText());
        assertEquals("尺寸", first.get("diff_fields").get(0).asText());
        assertTrue(first.get("ai_evidence").asText().contains("右肺下叶"));
        assertTrue(first.get("report_evidence").asText().contains("右肺下叶"));

        JsonNode buttons = content.get("buttons");
        assertTrue(buttons.size() >= 12);
        assertEquals("确认", buttons.get(0).get("label").asText());
        assertEquals("CONFIRM|V-2|EXAM-0002", buttons.get(0).get("value").asText());
        assertEquals("改判", buttons.get(1).get("label").asText());
        assertEquals("AMEND|V-2|EXAM-0002", buttons.get(1).get("value").asText());
        assertEquals("DOWNLOAD|B-1|", buttons.get(buttons.size() - 1).get("value").asText());
        CardAction parsed = CardAction.parse(buttons.get(0).get("value").asText());
        assertEquals("CONFIRM", parsed.kind());
        assertEquals("V-2", parsed.verdictId());
        assertEquals("EXAM-0002", parsed.examNo());

        assertFalse(CardPrivacy.containsPatientIdentifier(json));
        assertFalse(json.contains("张三"));
        assertFalse(json.contains("住院号"));
        assertFalse(json.contains("1.2.840.10008"));
    }

    @Test
    void webhookReceivesSignedPayloadWithoutPatientIdentifiers() throws Exception {
        AtomicReference<String> captured = new AtomicReference<>();
        AtomicReference<String> signature = new AtomicReference<>();
        AtomicReference<String> timestamp = new AtomicReference<>();
        AtomicReference<String> appId = new AtomicReference<>();
        AtomicReference<String> appSecret = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            captured.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            signature.set(exchange.getRequestHeaders().getFirst(ImWebhookClient.SIGNATURE_HEADER));
            timestamp.set(exchange.getRequestHeaders().getFirst(ImWebhookClient.TIMESTAMP_HEADER));
            appId.set(exchange.getRequestHeaders().getFirst("X-Im-App-Id"));
            appSecret.set(exchange.getRequestHeaders().getFirst("X-Im-App-Secret"));
            byte[] response = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(response);
            }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            ImConfig cfg = ImConfig.fromEnv(Map.of(
                    "CF_IM_WEBHOOK_URL", base,
                    "CF_IM_SECRET", "env-im-secret",
                    "CF_IM_APP_ID", "app-001",
                    "CF_IM_APP_SECRET", "app-secret-002")::get);
            List<Verdict> verdicts = List.of(verdict("V-2", "EXAM-0002",
                    OverallVerdict.PARTIAL, "R6"));
            String json = AssessmentCardPayload.of("B-1", "CT 肺结节 AI", "v3.2", 120, verdicts).toJson();
            new ImWebhookClient(cfg).send(json);

            assertEquals(json, captured.get());
            assertTrue(ImWebhookClient.verify("env-im-secret", timestamp.get(), captured.get(), signature.get()));
            assertFalse(ImWebhookClient.verify("wrong-secret", timestamp.get(), captured.get(), signature.get()));
            assertEquals("app-001", appId.get());
            assertEquals("app-secret-002", appSecret.get());
            assertFalse(CardPrivacy.containsPatientIdentifier(captured.get()));
            assertFalse(captured.get().contains("\"patient_name\""));
            assertFalse(captured.get().contains("\"admission_no\""));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void cardPrivacyRejectsPatientIdentifierFieldsAndValues() {
        assertThrows(IllegalArgumentException.class, () -> CardPrivacy.assertClean(
                "{\"patient_name\":\"张三\",\"exam_no\":\"EXAM-0001\"}"));
        assertThrows(IllegalArgumentException.class, () -> CardPrivacy.assertClean(
                "{\"content\":\"住院号 12345678 右肺下叶 12mm\"}"));
        assertTrue(CardPrivacy.containsPatientIdentifier("{\"study_instance_uid\":\"1.2.840.10008.1.2\"}"));
        assertFalse(CardPrivacy.containsPatientIdentifier("{\"exam_no\":\"EXAM-0001\",\"value\":12}"));
    }

    private Verdict verdict(String id, String examNo, OverallVerdict overall, String rules) {
        return new Verdict(id, "B-1", examNo, "v3.2", "LOT-1", overall,
                DimensionVerdict.CONSISTENT, overall == OverallVerdict.PARTIAL
                        ? DimensionVerdict.INCONSISTENT : DimensionVerdict.CONSISTENT,
                DimensionVerdict.CONSISTENT, null, null, List.of(rules.split("\\|")),
                "DIMENSION_MISMATCH",
                "姓名 张三 住院号 12345678 UID 1.2.840.10008.1.2",
                "右肺下叶见结节影，最大径约 12mm", "report-findings.txt", 6,
                "EXAM-0002,v3.2,LOT-1,右肺下叶,13.6,mm,1", "vendor-ai.csv", 5);
    }
}
