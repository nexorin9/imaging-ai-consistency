package com.imagingai.consistency.binding;

import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.report.BatchAssessmentWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 绑定歧义拒判、无候选未取数、错配一例整批判废四类断言。 */
class BindingGuardTest {

    @TempDir
    Path tempDir;

    private static final String UID = "1.2.840.10008.5.1.4.1.1.2.20261219.2";
    private static final String ACCESSION = "ACC-20261219-002";
    private static final String EXAM = "EXAM-LOCAL-002";
    private static final String DATE = "2026-12-19";
    private static final String DEPT = "放射科";

    private final BindingEngine engine = new BindingEngine();

    @Test
    void 唯一绑定成功计入已取数() {
        EntityRef pacs = EntityRef.pacs("PACS-1", UID, ACCESSION, EXAM, DATE, DEPT);
        EntityRef ris = EntityRef.ris("RIS-1", UID, ACCESSION, EXAM, DATE, DEPT);
        EntityRef ai = EntityRef.vendor("AI-1", UID, ACCESSION, EXAM, DATE, DEPT, "v3.2", "LOT-1");

        BindingOutcome outcome = BindingOutcome.from(engine.bind(pacs, List.of(ris), List.of(ai)));

        assertEquals(BindingOutcome.FetchBucket.FETCHED, outcome.bucket());
        assertEquals(null, outcome.verdict());
        assertEquals(null, outcome.reasonCode());
        assertTrue(outcome.candidates().isEmpty());
        assertFalse(outcome.countsAsInconsistency());
    }

    @Test
    void 两条候选歧义判需人工判定并列出全部候选() {
        EntityRef pacs = EntityRef.pacs("PACS-2", UID, ACCESSION, EXAM, DATE, DEPT);
        EntityRef risA = EntityRef.ris("RIS-2A", UID, ACCESSION, "EXAM-2A", DATE, DEPT, "右");
        EntityRef risB = EntityRef.ris("RIS-2B", UID, "ACC-OTHER", "EXAM-2B", DATE, DEPT, "左");
        EntityRef ai = EntityRef.vendor("AI-2", UID, ACCESSION, EXAM, DATE, DEPT, "v3.2", "LOT-2");

        BindingResult bound = engine.bind(pacs, List.of(risA, risB), List.of(ai));
        BindingOutcome outcome = BindingOutcome.from(bound);

        assertFalse(bound.bound());
        assertEquals(BindingOutcome.FetchBucket.NEEDS_REVIEW, outcome.bucket());
        assertEquals(OverallVerdict.NEEDS_REVIEW, outcome.verdict());
        assertEquals("BINDING_AMBIGUOUS", outcome.reasonCode());
        assertFalse(outcome.verdict().isComparable(), "需人工判定不进对拍结论");
        assertFalse(outcome.countsAsInconsistency());
        assertEquals(3, outcome.candidates().size(), "RIS 两条 + AI 一条，全部列出");
        String all = String.join("\n", outcome.candidates().stream().map(CandidateView::line).toList());
        assertTrue(all.contains("EXAM-2A") && all.contains("EXAM-2B"));
        assertTrue(all.contains("右") && all.contains("左"), "候选带侧别");
        assertTrue(all.contains(DATE) && all.contains(EntityRef.RIS) && all.contains(EntityRef.VENDOR_AI),
                "候选带日期与来源侧");
    }

    @Test
    void 无候选分别计入未取数且不计入不一致() {
        EntityRef pacs = EntityRef.pacs("PACS-3", UID, ACCESSION, EXAM, DATE, DEPT);
        EntityRef ris = EntityRef.ris("RIS-3", UID, ACCESSION, EXAM, DATE, DEPT);
        EntityRef ai = EntityRef.vendor("AI-3", UID, ACCESSION, EXAM, DATE, DEPT, "v3.2", "LOT-3");

        BindingOutcome noReport = BindingOutcome.from(engine.bind(pacs, List.of(), List.of(ai)));
        assertEquals(BindingOutcome.FetchBucket.NOT_FETCHED, noReport.bucket());
        assertEquals("REPORT_ABSENT", noReport.reasonCode());
        assertTrue(noReport.note().contains("未取数"));
        assertFalse(noReport.countsAsInconsistency());

        BindingOutcome noAi = BindingOutcome.from(engine.bind(pacs, List.of(ris), List.of()));
        assertEquals(BindingOutcome.FetchBucket.NOT_FETCHED, noAi.bucket());
        assertEquals("AI_ANNOTATION_ABSENT", noAi.reasonCode());
        assertTrue(noAi.note().contains("未取数"));
        assertFalse(noAi.countsAsInconsistency());
    }

    @Test
    void 错配一例使整批一致率作废并在评估表与卡片可见() {
        // UID 键唯一命中，但 RIS 与 AI 的 AccessionNumber 同时指向另一检查 → 跨侧错配。
        EntityRef pacs = EntityRef.pacs("PACS-4", UID, ACCESSION, EXAM, DATE, DEPT);
        EntityRef ris = EntityRef.ris("RIS-4", UID, "ACC-WRONG", "EXAM-4A", DATE, DEPT);
        EntityRef ai = EntityRef.vendor("AI-4", UID, "ACC-WRONG", "EXAM-4B", DATE, DEPT, "v3.2", "LOT-4");

        BindingResult bound = engine.bind(pacs, List.of(ris), List.of(ai));
        assertEquals("BINDING_MISMATCH", bound.reasonCode(), bound.reason());
        BindingOutcome mismatch = BindingOutcome.from(bound);
        assertEquals(BindingOutcome.FetchBucket.BATCH_INVALID, mismatch.bucket());

        BatchAssessment assessment = BatchAssessment.of(
                "BATCH-4", List.of(mismatch), 10, 8);

        assertTrue(assessment.invalidated());
        assertEquals("作废", assessment.consistencyRate());
        assertEquals(BatchAssessment.BATCH_INVALID_REASON, assessment.reasonCode());
        assertTrue(assessment.evaluationRow().contains("整批作废"));
        assertTrue(assessment.evaluationRow().contains(BatchAssessment.BATCH_INVALID_REASON));
        assertTrue(assessment.cardJson().contains("【整批作废】一致率不可用"));
        assertTrue(assessment.cardJson().contains("\"rate\":\"作废\""));
        assertTrue(assessment.cardJson().contains(BatchAssessment.BATCH_INVALID_REASON));
    }

    @Test
    void 正常批次仍给出分母一致率() {
        BatchAssessment assessment = BatchAssessment.of("BATCH-5", List.of(), 10, 8);

        assertFalse(assessment.invalidated());
        assertEquals("80.0%（8/10）", assessment.consistencyRate());
        assertTrue(assessment.cardJson().contains("\"title\":\"批次一致率\""));
        assertFalse(assessment.cardJson().contains("整批作废"));
    }

    @Test
    void 作废提示同时落盘到评估表与卡片() throws Exception {
        BindingResult bound = engine.bind(
                EntityRef.pacs("PACS-6", UID, ACCESSION, EXAM, DATE, DEPT),
                List.of(EntityRef.ris("RIS-6", UID, "ACC-WRONG", EXAM, DATE, DEPT)),
                List.of(EntityRef.vendor("AI-6", UID, "ACC-WRONG", EXAM, DATE, DEPT, "v3.2", "LOT-6")));
        BatchAssessment assessment = BatchAssessment.of(
                "BATCH-6", List.of(BindingOutcome.from(bound)), 10, 8);

        List<Path> files = BatchAssessmentWriter.write(tempDir, assessment);

        assertEquals(2, files.size());
        String csv = Files.readString(files.get(0), StandardCharsets.UTF_8);
        String card = Files.readString(files.get(1), StandardCharsets.UTF_8);
        assertTrue(csv.contains("整批作废"), "评估表状态行应显著提示");
        assertTrue(card.contains("整批作废"), "卡片负载应显著提示");
        assertTrue(csv.contains(BatchAssessment.BATCH_INVALID_REASON));
        assertTrue(card.contains(BatchAssessment.BATCH_INVALID_REASON));
    }
}
