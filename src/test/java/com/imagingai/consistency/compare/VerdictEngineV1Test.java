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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 对拍内核 v1：R5 部位 / R6 尺寸 / R7 数量逐条判定，结论必须带原句锚点与规则编号。 */
class VerdictEngineV1Test {

    private static final String EXAM = "EXAM-V1-1";
    private static final String REPORT_SENTENCE = "右下肺见结节影，最大径约 8mm，共 1 枚。";
    private static final String AI_SENTENCE = "右下肺结节 1 枚，最大径 8.2mm。";

    private static final VerdictEngine ENGINE = new VerdictEngine(ToleranceConfig.absolute(1.0), List.of());

    @Test
    void 三维度全一致且结论带双原句锚点() {
        Verdict v = one(ENGINE.compare(EXAM, exams(rf("右下肺", "T-D4003", true, 8.0, 1, REPORT_SENTENCE)),
                List.of(ai("右肺下叶", "T-D4003", true, 8.2, 1, AI_SENTENCE))));

        assertEquals(OverallVerdict.CONSISTENT, v.overall());
        assertEquals(DimensionVerdict.CONSISTENT, v.site());
        assertEquals(DimensionVerdict.CONSISTENT, v.size());
        assertEquals(DimensionVerdict.CONSISTENT, v.quantity());
        assertTrue(v.ruleIds().containsAll(List.of("R5", "R6", "R7")));
        assertEquals(REPORT_SENTENCE, v.reportEvidence());
        assertEquals(AI_SENTENCE, v.aiEvidence());
        assertEquals("report-v1.txt", v.reportSource());
        assertEquals("ai-v1.csv", v.aiSource());
        assertEquals(12, v.reportLine().intValue());
        assertEquals(34, v.aiLine().intValue());
        assertTrue(v.note().contains("ABS_ONLY") && v.note().contains("abs=1.0"),
                "R6 口径与阈值原值必须写进结论供第三方复算");
    }

    @Test
    void 部位归一后编码不同判需人工判定不是不一致() {
        Verdict v = one(ENGINE.compare(EXAM, exams(rf("右下肺", "T-D4003", true, 8.0, 1, REPORT_SENTENCE)),
                List.of(ai("左肺上叶", "T-D4004", true, 8.2, 1, AI_SENTENCE))));

        assertEquals(OverallVerdict.NEEDS_REVIEW, v.overall());
        assertEquals(DimensionVerdict.NEEDS_REVIEW, v.site());
        assertEquals("AMBIGUOUS_REFERENCE", v.reasonCode());
        assertTrue(v.ruleIds().contains("R11"));
        assertEquals(REPORT_SENTENCE, v.reportEvidence());
        assertEquals(AI_SENTENCE, v.aiEvidence());
    }

    @Test
    void 尺寸超容差判不一致且列出维度() {
        Verdict v = one(ENGINE.compare(EXAM, exams(rf("右下肺", "T-D4003", true, 8.0, 1, REPORT_SENTENCE)),
                List.of(ai("右肺下叶", "T-D4003", true, 11.0, 1, AI_SENTENCE))));

        assertEquals(DimensionVerdict.INCONSISTENT, v.size());
        assertEquals(OverallVerdict.PARTIAL, v.overall());
        assertEquals("DIMENSION_MISMATCH", v.reasonCode());
        assertTrue(v.note().contains("尺寸"));
        assertTrue(v.ruleIds().contains("R6"));
        assertNotNull(v.reportEvidence());
        assertNotNull(v.aiEvidence());
    }

    @Test
    void 数量两侧不等判不一致() {
        Verdict v = one(ENGINE.compare(EXAM, exams(rf("右下肺", "T-D4003", true, 8.0, 1, REPORT_SENTENCE)),
                List.of(ai("右肺下叶", "T-D4003", true, 8.2, 2, AI_SENTENCE))));

        assertEquals(DimensionVerdict.INCONSISTENT, v.quantity());
        assertEquals(OverallVerdict.PARTIAL, v.overall());
        assertTrue(v.note().contains("数量"));
        assertTrue(v.ruleIds().containsAll(List.of("R5", "R7")));
        assertEquals(REPORT_SENTENCE, v.reportEvidence());
        assertEquals(AI_SENTENCE, v.aiEvidence());
    }

    @Test
    void 容差未配置判拒判不默认放行() {
        VerdictEngine unconfigured = new VerdictEngine(ToleranceConfig.unconfigured(), List.of());
        Verdict v = one(unconfigured.compare(EXAM,
                exams(rf("右下肺", "T-D4003", true, 8.0, 1, REPORT_SENTENCE)),
                List.of(ai("右肺下叶", "T-D4003", true, 8.2, 1, AI_SENTENCE)),
                ToleranceConfig.unconfigured()));

        assertEquals(OverallVerdict.NEEDS_REVIEW, v.overall());
        assertEquals(DimensionVerdict.NEEDS_REVIEW, v.size(), "未配置不能落成一致或不一致");
        assertEquals(SizeComparator.TOLERANCE_NOT_CONFIGURED, v.reasonCode());
        assertTrue(v.ruleIds().contains("R6"), "R6 必须出现在依据编号里");
        assertTrue(v.ruleIds().contains("R11"));
        assertTrue(v.note().contains("未显式配置"));
        assertTrue(v.note().contains("abs=null,rel=null"));
        assertEquals(REPORT_SENTENCE, v.reportEvidence());
        assertEquals(AI_SENTENCE, v.aiEvidence());
    }

    @Test
    void 显式相对口径按配置生效不靠默认经验值() {
        VerdictEngine relative = new VerdictEngine(ToleranceConfig.relative(0.05, null), List.of());
        Verdict v = one(relative.compare(EXAM,
                exams(rf("右下肺", "T-D4003", true, 8.0, 1, REPORT_SENTENCE)),
                List.of(ai("右肺下叶", "T-D4003", true, 8.4, 1, AI_SENTENCE)),
                ToleranceConfig.relative(0.05, null)));

        assertEquals(DimensionVerdict.CONSISTENT, v.size());
        assertEquals(OverallVerdict.CONSISTENT, v.overall());
        assertTrue(v.note().contains("REL_ONLY") && v.note().contains("rel=0.05"));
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
                quantity, false, raw, new Anchor("report-v1.txt", 12, 0, raw.length()));
    }

    private static AiAnnotation ai(String site, String code, boolean recognized,
                                   Double size, Integer quantity, String raw) {
        return new AiAnnotation(EXAM, "v3.2", "LOT-V1", site, code, recognized,
                size, size == null ? null : "mm", quantity, false, raw,
                new Anchor("ai-v1.csv", 34, 0, raw.length()), "");
    }
}
