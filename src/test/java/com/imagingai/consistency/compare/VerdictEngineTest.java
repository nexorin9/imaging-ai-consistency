package com.imagingai.consistency.compare;

import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.model.Anchor;
import com.imagingai.consistency.model.DimensionVerdict;
import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.Verdict;
import com.imagingai.consistency.parse.ReportTextParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 对拍内核：三维度判定、不可比维度、单列与拒判的边界。 */
class VerdictEngineTest {

    private static final String LUNG_LOWER_RIGHT = "T-D4003";

    private Verdict compare(String reportText, List<AiAnnotation> annotations, double toleranceMm) {
        List<ReportTextParser.ReportExam> exams = ReportTextParser.parse("report-findings.txt",
                reportText.lines().toList());
        return new VerdictEngine(toleranceMm).compare("demo", exams, annotations).get(0);
    }

    private AiAnnotation annotation(String examNo, String siteText, String code,
                                     Double size, String unit, Integer quantity, boolean qtyUnknown) {
        return new AiAnnotation(examNo, "v3.2", "<EXAMPLE_LOT>", siteText, code, true,
                size, unit, quantity, qtyUnknown, "标注原句",
                new Anchor("vendor-ai-annotations-GB18030.csv", 3, 0, 4), "");
    }

    @Test
    void 三维度全一致判一致() {
        Verdict v = compare("检查号: EXAM-0001\n所见: 右下肺见结节影，最大径约 8mm。",
                List.of(annotation("EXAM-0001", "右下肺", LUNG_LOWER_RIGHT, 8.2, "mm", 1, false)),
                1.0);

        assertEquals(OverallVerdict.CONSISTENT, v.overall());
        assertEquals(DimensionVerdict.CONSISTENT, v.site());
        assertEquals(DimensionVerdict.CONSISTENT, v.size());
        assertEquals(DimensionVerdict.CONSISTENT, v.quantity());
        assertEquals(0.2, v.sizeDiffMm().doubleValue(), 1e-9);
        assertEquals(1.0, v.sizeToleranceMm().doubleValue(), 1e-9);
        assertTrue(v.ruleIds().containsAll(List.of("R5", "R6", "R7")));
        assertEquals("report-findings.txt", v.reportSource());
        assertEquals(2, v.reportLine().intValue());
        assertEquals("vendor-ai-annotations-GB18030.csv", v.aiSource());
        assertEquals(3, v.aiLine().intValue());
    }

    @Test
    void 尺寸超容差判部分一致() {
        Verdict v = compare("检查号: EXAM-0002\n所见: 右肺下叶见结节影，最大径约 12mm。",
                List.of(annotation("EXAM-0002", "右肺下叶", LUNG_LOWER_RIGHT, 13.6, "mm", 1, false)),
                1.0);

        assertEquals(OverallVerdict.PARTIAL, v.overall());
        assertEquals(DimensionVerdict.CONSISTENT, v.site());
        assertEquals(DimensionVerdict.INCONSISTENT, v.size());
        assertEquals(1.6, v.sizeDiffMm().doubleValue(), 1e-9);
        assertTrue(v.note().contains("尺寸"));
    }

    @Test
    void 报告没写尺寸时该维度不可比且不判不一致() {
        Verdict v = compare("检查号: EXAM-0003\n所见: 右下肺见结节影。",
                List.of(annotation("EXAM-0003", "右下肺", LUNG_LOWER_RIGHT, 8.0, "mm", 1, false)),
                1.0);

        assertEquals(OverallVerdict.CONSISTENT, v.overall());
        assertEquals(DimensionVerdict.NOT_COMPARABLE, v.size());
        assertTrue(v.note().contains("不可比"));
    }

    @Test
    void 报告写了但厂商没标判需人工判定且不算不一致() {
        Verdict v = compare("检查号: EXAM-0005\n所见: 左肺下叶见磨玻璃结节影，最大径约 5mm。",
                List.of(), 1.0);

        assertEquals(OverallVerdict.NEEDS_REVIEW, v.overall());
        assertEquals("AI_ANNOTATION_ABSENT", v.reasonCode());
        assertTrue(v.ruleIds().contains("R11"));
        assertEquals(2, v.reportLine().intValue());
    }

    @Test
    void 厂商标了但报告没提单列不进不一致() {
        Verdict v = compare("检查号: EXAM-0001\n所见: 右下肺见结节影，最大径约 8mm。",
                List.of(annotation("EXAM-0004", "右肺中叶", "T-D4002", 5.0, "mm", 1, false)),
                1.0);

        Verdict listed = new VerdictEngine(1.0).compare("demo",
                ReportTextParser.parse("report-findings.txt",
                        "检查号: EXAM-0001\n所见: 右下肺见结节影，最大径约 8mm。".lines().toList()),
                List.of(annotation("EXAM-0004", "右肺中叶", "T-D4002", 5.0, "mm", 1, false)))
                .stream()
                .filter(x -> x.examNo().equals("EXAM-0004"))
                .findFirst().orElseThrow();

        assertEquals(OverallVerdict.LISTED_SEPARATELY, listed.overall());
        assertEquals("REPORT_NOT_MENTIONED", listed.reasonCode());
        assertTrue(listed.ruleIds().contains("R8"));
        assertEquals(OverallVerdict.NEEDS_REVIEW, v.overall(), "报告写了但厂商没标的例应判需人工判定");
    }

    @Test
    void 数量不可确定时该维度不可比() {
        Verdict v = compare("检查号: EXAM-0002\n所见: 右肺下叶见结节影，最大径约 12mm。",
                List.of(annotation("EXAM-0002", "右肺下叶", LUNG_LOWER_RIGHT, 12.6, "mm", null, true)),
                1.0);

        assertEquals(DimensionVerdict.NOT_COMPARABLE, v.quantity());
        assertEquals(OverallVerdict.CONSISTENT, v.overall());
    }

    @Test
    void 部位编码不同判需人工判定不判不一致() {
        Verdict v = compare("检查号: EXAM-0007\n所见: 右下肺见结节影，最大径约 8mm。",
                List.of(annotation("EXAM-0007", "左肺上叶", "T-D4004", 8.0, "mm", 1, false)),
                1.0);

        assertEquals(OverallVerdict.NEEDS_REVIEW, v.overall());
        assertEquals(DimensionVerdict.NEEDS_REVIEW, v.site());
        assertEquals("AMBIGUOUS_REFERENCE", v.reasonCode());
    }

    @Test
    void 配对与判定不受输入顺序影响() {
        String report = "检查号: EXAM-0002\n所见: 右肺下叶见结节影，最大径约 12mm；左肺上叶另见小结节影，最大径约 6mm。";
        List<AiAnnotation> annotations = new ArrayList<>(List.of(
                annotation("EXAM-0002", "右肺下叶", LUNG_LOWER_RIGHT, 13.6, "mm", 1, false),
                annotation("EXAM-0002", "左肺上叶", "T-D4004", 6.0, "mm", 1, false)));

        List<ReportTextParser.ReportExam> exams = ReportTextParser.parse("report-findings.txt",
                report.lines().toList());
        VerdictEngine engine = new VerdictEngine(1.0);
        List<Verdict> first = engine.compare("demo", exams, annotations);

        java.util.Collections.reverse(annotations);
        List<Verdict> second = engine.compare("demo", exams, annotations);

        assertEquals(first.size(), second.size());
        for (int i = 0; i < first.size(); i++) {
            assertEquals(first.get(i).examNo(), second.get(i).examNo());
            assertEquals(first.get(i).overall(), second.get(i).overall());
            assertEquals(first.get(i).site(), second.get(i).site());
            assertEquals(first.get(i).size(), second.get(i).size());
        }
    }
}
