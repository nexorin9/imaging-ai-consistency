package com.imagingai.consistency.im;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.imagingai.consistency.compare.CriticalValueRules;
import com.imagingai.consistency.compare.VerdictEngine;
import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.model.Verdict;
import com.imagingai.consistency.parse.CsvAnnotationParser;
import com.imagingai.consistency.parse.ReportTextParser;
import com.imagingai.consistency.parse.SiteSynonyms;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 用真实样例跑出的对拍结论生成预览页 payload，保证预览页灌入的是产品真实 payload。 */
class RealPayloadFixtureTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void generateRealPayloadsFromSampleRun() throws Exception {
        SiteSynonyms synonyms = SiteSynonyms.loadDefault();
        List<ReportTextParser.ReportExam> exams = ReportTextParser.parse(
                Path.of("tests", "samples", "report-findings.txt"), synonyms);
        CsvAnnotationParser.Delivery delivery = CsvAnnotationParser.parse(
                Path.of("tests", "samples", "vendor-ai-annotations-GB18030.csv"), synonyms);
        List<AiAnnotation> annotations = delivery.annotations();
        assertFalse(exams.isEmpty());
        assertFalse(annotations.isEmpty());

        List<Verdict> verdicts = new VerdictEngine(1.0, CriticalValueRules.loadDefault())
                .compare("demo", exams, annotations);
        assertFalse(verdicts.isEmpty());

        String assessment = AssessmentCardPayload.of("demo", "CT 肺结节 AI", "v3.2", 120, verdicts).toJson();
        String instruction = CardVariants.instruction("B-2026-12-24-A1B2C3", "CT 肺结节 AI", "v3.2",
                120, "右下肺、左上肺，2026-12-01 至 2026-12-24");
        String daily = CardVariants.daily("2026-12-24", 120, 116, 100, 4, 2, 16);
        String alert = CardVariants.alert("B-2026-12-24-A1B2C3", "PACS_TIMEOUT", 12);

        for (String json : List.of(assessment, instruction, daily, alert)) {
            assertFalse(CardPrivacy.containsPatientIdentifier(json), json);
            assertEquals("interactive", MAPPER.readTree(json).get("msg_type").asText());
        }

        Path dir = Path.of("ui", "card-preview", "payloads");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("assessment.json"), assessment + "\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("instruction.json"), instruction + "\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("daily.json"), daily + "\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("alert.json"), alert + "\n", StandardCharsets.UTF_8);

        Map<String, Object> all = new LinkedHashMap<>();
        all.put("assessment", MAPPER.readTree(assessment));
        all.put("instruction", MAPPER.readTree(instruction));
        all.put("daily", MAPPER.readTree(daily));
        all.put("alert", MAPPER.readTree(alert));
        String js = "/* 由 im/RealPayloadFixtureTest 从真实样例跑出的结论生成，不含患者可识别明细。 */\n"
                + "window.REAL_PAYLOADS = " + MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(all) + ";\n";
        Files.writeString(Path.of("ui", "card-preview", "payloads.js"), js, StandardCharsets.UTF_8);
    }
}
