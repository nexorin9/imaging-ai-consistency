package com.imagingai.consistency.im;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.imagingai.consistency.state.StateStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 群消息中文指令解析五类：标准句式、缺版本、缺例数、两个模型候选、低于下限。 */
class CommandParserTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    Path temp;

    @Test
    void standardSentenceBecomesBatchParametersAndDispatchIsIdempotent() throws Exception {
        String msg = "评估 CT 肺结节 AI v3.2，抽查 120 例，右下肺，2026-12-01 至 2026-12-24";
        CommandParser.CommandOutcome parsed = CommandParser.parse(msg);
        assertEquals(CommandParser.OutcomeStatus.READY, parsed.status());
        CommandParser.ParsedCommand c = parsed.command();
        assertEquals("CT 肺结节 AI", c.modelName());
        assertEquals("v3.2", c.modelVersion());
        assertEquals(120, c.plannedExams());
        assertTrue(c.siteScope().contains("右下肺"));
        assertEquals("2026-12-01", c.dateFrom());
        assertEquals("2026-12-24", c.dateTo());

        try (StateStore store = new StateStore("jdbc:sqlite:" + temp.resolve("cmd.db"))) {
            CommandParser.CommandOutcome first = CommandParser.dispatch(msg, store);
            CommandParser.CommandOutcome second = CommandParser.dispatch(msg, store);
            assertEquals(CommandParser.OutcomeStatus.READY, first.status());
            assertEquals(first.command().batchId(), second.command().batchId());
            assertEquals(1, store.countBatches());
            assertEquals(120, store.plannedCountOf(first.command().batchId()));

            JsonNode card = MAPPER.readTree(first.replyCardJson());
            assertEquals("INSTRUCTION", card.get("content").get("variant").asText());
            assertEquals(first.command().batchId(), card.get("content").get("batch_id").asText());
            assertEquals(120, card.get("content").get("planned_exams").asInt());
        }
    }

    @Test
    void missingVersionAsksForClarificationWithoutGuessing() throws Exception {
        CommandParser.CommandOutcome out = CommandParser.parse("评估 CT 肺结节 AI，抽查 120 例");
        assertEquals(CommandParser.OutcomeStatus.ASK_CLARIFICATION, out.status());
        assertTrue(out.message().contains("模型版本"));
        JsonNode card = MAPPER.readTree(out.replyCardJson());
        assertEquals("ASK_CLARIFICATION", card.get("content").get("variant").asText());
        assertTrue(card.get("content").get("body").asText().contains("模型版本"));
        try (StateStore store = new StateStore("jdbc:sqlite:" + temp.resolve("noversion.db"))) {
            assertEquals(out.status(), CommandParser.dispatch("评估 CT 肺结节 AI，抽查 120 例", store).status());
            assertEquals(0, store.countBatches());
        }
    }

    @Test
    void missingPlannedExamsAsksForClarification() throws Exception {
        CommandParser.CommandOutcome out = CommandParser.parse("评估 CT 肺结节 AI v3.2");
        assertEquals(CommandParser.OutcomeStatus.ASK_CLARIFICATION, out.status());
        assertTrue(out.message().contains("计划例数"));
        assertEquals("ASK_CLARIFICATION",
                MAPPER.readTree(out.replyCardJson()).get("content").get("variant").asText());
    }

    @Test
    void twoModelCandidatesAskForClarification() throws Exception {
        String msg = "评估 CT 肺结节 AI v3.2 和 MR 前列腺 AI v1.0，抽查 120 例";
        CommandParser.CommandOutcome out = CommandParser.parse(msg);
        assertEquals(CommandParser.OutcomeStatus.ASK_CLARIFICATION, out.status());
        assertTrue(out.message().contains("多个模型候选"));
        JsonNode card = MAPPER.readTree(out.replyCardJson());
        assertEquals(2, card.get("content").get("candidates").size());
        try (StateStore store = new StateStore("jdbc:sqlite:" + temp.resolve("twomodels.db"))) {
            CommandParser.dispatch(msg, store);
            assertEquals(0, store.countBatches());
        }
    }

    @Test
    void belowMinimumReturnsPromptWithStandardReference() throws Exception {
        String msg = "评估 CT 肺结节 AI v3.2，抽查 30 例";
        CommandParser.CommandOutcome out = CommandParser.parse(msg);
        assertEquals(CommandParser.OutcomeStatus.BELOW_MINIMUM, out.status());
        JsonNode card = MAPPER.readTree(out.replyCardJson());
        assertEquals("BELOW_MINIMUM", card.get("content").get("variant").asText());
        assertEquals(30, card.get("content").get("planned_exams").asInt());
        assertEquals(50, card.get("content").get("minimum_exams").asInt());
        assertEquals("YY/T 1858—2022", card.get("content").get("standard").asText());
        assertTrue(card.get("content").get("body").asText().contains("YY/T 1858—2022"));
        try (StateStore store = new StateStore("jdbc:sqlite:" + temp.resolve("below.db"))) {
            CommandParser.dispatch(msg, store);
            assertEquals(0, store.countBatches());
        }
    }
}
