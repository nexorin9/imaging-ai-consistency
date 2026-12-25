package com.imagingai.consistency.compare;

import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.model.Anchor;
import com.imagingai.consistency.model.DimensionVerdict;
import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.ReportFinding;
import com.imagingai.consistency.model.Verdict;
import com.imagingai.consistency.parse.ReportTextParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 对拍内核 v2：部分一致、不可比维度、空集合 / null / 0 / 负值 / 超长输入的明确结论。 */
class VerdictEngineV2Test {

    private static final String EXAM = "EXAM-V2-1";
    private static final String SITE = "右下肺";
    private static final String CODE = "T-D4003";

    private final VerdictEngine engine = new VerdictEngine(1.0);

    @Test
    void 部分一致列明不一致维度() {
        ReportFinding rf = rf(SITE, CODE, true, 8.2, 1, "报告原句");
        AiAnnotation ai = ann("右肺下叶", CODE, true, 12.0, 1, "标注原句");

        Verdict v = one(engine.compare(EXAM, exams(rf), List.of(ai)));

        assertEquals(OverallVerdict.PARTIAL, v.overall());
        assertEquals(DimensionVerdict.CONSISTENT, v.site());
        assertEquals(DimensionVerdict.INCONSISTENT, v.size());
        assertEquals(DimensionVerdict.CONSISTENT, v.quantity());
        assertTrue(v.note().contains("尺寸"));
        assertTrue(v.ruleIds().containsAll(List.of("R5", "R6", "R7")));
    }

    @Test
    void 报告未提尺寸时维度不可比且不拉低一致率() {
        ReportFinding rf = rf(SITE, CODE, true, null, 1, "报告只写部位与数量");
        AiAnnotation ai = ann("右下肺野", CODE, true, 8.2, 1, "标注原句");

        Verdict v = one(engine.compare(EXAM, exams(rf), List.of(ai)));

        assertEquals(OverallVerdict.CONSISTENT, v.overall());
        assertEquals(DimensionVerdict.NOT_COMPARABLE, v.size());
        assertTrue(v.overall().isComparable(), "不可比维度不把结论踢出对拍主表");
        assertTrue(v.note().contains("不可比") && v.note().contains("不计入不一致分子"));
    }

    @Test
    void 空集合与null尺寸不抛异常且给出明确结论() {
        assertTrue(engine.compare("EMPTY", List.of(), List.of()).isEmpty());

        ReportFinding rf = rf("未识别部位", null, false, null, null, "无部位无尺寸无数量");
        AiAnnotation ai = ann("右下肺", CODE, true, null, null, "无尺寸无数量");
        Verdict v = one(engine.compare(EXAM, exams(rf), List.of(ai)));

        assertEquals(OverallVerdict.NEEDS_REVIEW, v.overall());
        assertEquals(DimensionVerdict.NOT_COMPARABLE, v.size());
        assertEquals(DimensionVerdict.NOT_COMPARABLE, v.quantity());
        assertEquals("AMBIGUOUS_REFERENCE", v.reasonCode(), "部位指代不明优先于无可比维度");
    }

    @Test
    void 零尺寸与负尺寸不抛异常且判不可比() {
        for (double bad : new double[]{0.0, -5.0}) {
            ReportFinding rf = rf(SITE, CODE, true, bad, 1, "尺寸=" + bad);
            AiAnnotation ai = ann("右下肺", CODE, true, 8.2, 1, "标注原句");

            Verdict v = one(engine.compare(EXAM, exams(rf), List.of(ai)));

            assertEquals(DimensionVerdict.NOT_COMPARABLE, v.size(), "尺寸 " + bad + " 不应参与比较");
            assertTrue(v.note().contains("尺寸值非正不可比"), v.note());
            assertFalse(v.overall() == OverallVerdict.INCONSISTENT, "非法尺寸不应被算成不一致");
        }
    }

    @Test
    void 超长部位与超长段落不抛异常且结论字段完整() {
        String longSite = "右".repeat(600);
        String longParagraph = "病灶描述".repeat(16000); // 64000+ 字符
        ReportFinding rf = rf(longSite, null, false, 8.2, 1, longParagraph);
        AiAnnotation ai = ann(SITE, CODE, true, 8.2, 1, "标注原句");

        Verdict v = one(engine.compare(EXAM, exams(rf), List.of(ai)));

        assertEquals(OverallVerdict.NEEDS_REVIEW, v.overall());
        assertEquals(DimensionVerdict.NEEDS_REVIEW, v.site());
        assertNotNull(v.verdictId());
        assertNotNull(v.batchId());
        assertNotNull(v.overall());
        assertNotNull(v.site());
        assertNotNull(v.size());
        assertNotNull(v.quantity());
        assertNotNull(v.reportEvidence());
        assertEquals(longParagraph, v.reportEvidence());
        assertNotNull(v.aiEvidence());
        assertFalse(v.ruleIds().isEmpty());
        assertTrue(v.ruleIds().contains("R11"));
    }

    private static List<ReportTextParser.ReportExam> exams(ReportFinding rf) {
        return List.of(new ReportTextParser.ReportExam(EXAM, List.of(rf)));
    }

    private static Verdict one(List<Verdict> verdicts) {
        assertEquals(1, verdicts.size());
        return verdicts.get(0);
    }

    private static ReportFinding rf(String site, String code, boolean recognized,
                                    Double size, Integer quantity, String raw) {
        return new ReportFinding(EXAM, site, code, recognized, size, size == null ? null : "mm",
                quantity, false, raw,
                new Anchor("report.txt", 1, 0, Math.min(raw.length(), 20)));
    }

    private static AiAnnotation ann(String site, String code, boolean recognized,
                                    Double size, Integer quantity, String raw) {
        return new AiAnnotation(EXAM, "v3.2", "LOT-V2", site, code, recognized,
                size, size == null ? null : "mm", quantity, false, raw,
                new Anchor("ai.csv", 1, 0, Math.min(raw.length(), 20)), "");
    }
}
