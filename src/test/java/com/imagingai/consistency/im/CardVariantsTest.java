package com.imagingai.consistency.im;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 指令卡 / 日报卡 / 告警卡三变体 payload 结构、文案与处置建议校验。 */
class CardVariantsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void instructionCardHasPlannedExamsScopeAndCancelButton() throws Exception {
        String json = CardVariants.instruction("B-1", "CT 肺结节 AI", "v3.2", 120,
                "2026-12-01 至 2026-12-24，右下肺与左上肺");
        JsonNode root = MAPPER.readTree(json);
        assertEquals("interactive", root.get("msg_type").asText());
        assertEquals(CardCopy.INSTRUCTION_TITLE, root.get("card").get("header").get("title").get("content").asText());
        assertTrue(root.get("card").get("elements").isArray());

        JsonNode content = root.get("content");
        assertEquals("INSTRUCTION", content.get("variant").asText());
        assertEquals("B-1", content.get("batch_id").asText());
        assertEquals("v3.2", content.get("model_version").asText());
        assertEquals(120, content.get("planned_exams").asInt());
        assertTrue(content.get("scope_summary").asText().contains("2026-12-01"));
        assertEquals("确认下达", content.get("buttons").get(0).get("label").asText());
        assertEquals("取消", content.get("buttons").get(1).get("label").asText());
        assertEquals(CardAction.cancel("B-1"), content.get("buttons").get(1).get("value").asText());
        assertEquals("CANCEL", CardAction.parse(content.get("buttons").get(1).get("value").asText()).kind());
        assertFalse(CardPrivacy.containsPatientIdentifier(json));
    }

    @Test
    void dailyCardHasFiveCountsAndPendingCount() throws Exception {
        String json = CardVariants.daily("2026-12-24", 120, 116, 100, 4, 2, 16);
        JsonNode root = MAPPER.readTree(json);
        assertEquals("interactive", root.get("msg_type").asText());
        assertEquals(CardCopy.DAILY_TITLE, root.get("card").get("header").get("title").get("content").asText());
        JsonNode content = root.get("content");
        assertEquals("DAILY", content.get("variant").asText());
        assertEquals(120, content.get("fetched_rows").asInt());
        assertEquals(116, content.get("compared").asInt());
        assertEquals(100, content.get("confirmed").asInt());
        assertEquals(4, content.get("failed").asInt());
        assertEquals(2, content.get("degraded").asInt());
        assertEquals(16, content.get("pending_count").asInt());
        assertTrue(content.get("body").asText().contains("16 条待处理"));
        assertFalse(CardPrivacy.containsPatientIdentifier(json));
    }

    @Test
    void alertCardHasErrorCodeAffectedCountAndAdviceWithOwner() throws Exception {
        String json = CardVariants.alert("B-1", "PACS_TIMEOUT", 12);
        JsonNode root = MAPPER.readTree(json);
        assertEquals("interactive", root.get("msg_type").asText());
        assertEquals(CardCopy.ALERT_TITLE, root.get("card").get("header").get("title").get("content").asText());
        JsonNode content = root.get("content");
        assertEquals("ALERT", content.get("variant").asText());
        assertEquals("B-1", content.get("batch_id").asText());
        assertEquals("PACS_TIMEOUT", content.get("error_code").asText());
        assertEquals(12, content.get("affected_count").asInt());
        assertEquals("信息科", content.get("owner").asText());
        assertEquals("未写回", content.get("writeback_status").asText());
        assertEquals(CardCopy.adviceOf("PACS_TIMEOUT"), content.get("advice").asText());
        assertTrue(content.get("advice").asText().contains("信息科"));
        assertTrue(content.get("body").asText().contains("PACS_TIMEOUT"));
        assertFalse(CardPrivacy.containsPatientIdentifier(json));
    }

    @Test
    void copyHasNoEngineeringJargonAndRejectsPlaceholders() {
        for (String title : CardCopy.copyFields()) {
            assertFalse(CardCopy.containsJargon(title), title);
        }
        assertFalse(CardCopy.containsJargon(
                CardCopy.instructionBody("CT 肺结节 AI", "v3.2", 120, "右下肺"),
                CardCopy.dailyBody(120, 116, 100, 4, 2, 16),
                CardCopy.alertBody("B-1", "PACS_TIMEOUT", 12),
                CardCopy.adviceOf("WRITEBACK_SERVER_ERROR")));
        assertThrows(IllegalArgumentException.class,
                () -> CardCopy.assertNoJargon("调用 HTTP API 接口，TBD"));
        assertEquals("信息科", CardCopy.ownerOf("UNKNOWN_CODE"));
    }
}
