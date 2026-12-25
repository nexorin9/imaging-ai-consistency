package com.imagingai.consistency.parse;

import com.imagingai.consistency.model.ReportFinding;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 报告正文切分：半结构化中文段落 → 可对拍的病灶条目 + 原文锚点。 */
class ReportTextParserTest {

    private final SiteSynonyms synonyms = SiteSynonyms.loadDefault();

    private List<ReportTextParser.ReportExam> parse(String text) {
        return ReportTextParser.parse("report-findings.txt", text.lines().toList(), synonyms);
    }

    @Test
    void 一段一个病灶() {
        List<ReportTextParser.ReportExam> exams = parse(String.join("\n",
                "检查号: EXAM-0001",
                "所见: 右下肺见类圆形结节影，边界清楚，最大径约 8mm。"));

        assertEquals(1, exams.size());
        ReportFinding f = exams.get(0).findings().get(0);
        assertEquals("右下肺", f.siteText());
        assertTrue(f.siteRecognized());
        assertEquals(8.0, f.sizeValue().doubleValue());
        assertEquals("mm", f.sizeUnit());
        assertEquals(1, f.quantity().intValue());
        assertFalse(f.quantityIndeterminate());
    }

    @Test
    void 一句两个病灶拆成两条() {
        List<ReportTextParser.ReportExam> exams = parse(String.join("\n",
                "检查号: EXAM-0002",
                "所见: 右肺下叶见结节影，最大径约 12mm；左肺上叶另见小结节影，最大径约 6mm。"));

        List<ReportFinding> findings = exams.get(0).findings();
        assertEquals(2, findings.size());
        assertEquals("右肺下叶", findings.get(0).siteText());
        assertEquals(12.0, findings.get(0).sizeValue().doubleValue());
        assertEquals("左肺上叶", findings.get(1).siteText());
        assertEquals(6.0, findings.get(1).sizeValue().doubleValue());
    }

    @Test
    void 只写部位不写尺寸时尺寸为null而不是0() {
        List<ReportTextParser.ReportExam> exams = parse(String.join("\n",
                "检查号: EXAM-0003",
                "所见: 双肺散在多发小结节影。"));

        ReportFinding f = exams.get(0).findings().get(0);
        assertNull(f.sizeValue(), "报告没写尺寸就不能补 0");
        assertTrue(f.quantityIndeterminate(), "「多发」按数量不可确定处理");
        assertEquals("双肺散在", f.siteText(), "「散在」属于部位表述的一部分，不是数量标志");
    }

    @Test
    void 明确数量N个按数量槽抽取() {
        List<ReportTextParser.ReportExam> exams = parse(String.join("\n",
                "检查号: EXAM-0022",
                "所见: 右肺上叶见 2 个小结节影，最大径约 5mm；左肺下叶见 3 枚结节。"));
        List<ReportFinding> findings = exams.get(0).findings();
        assertEquals(2, findings.size());
        assertEquals(2, findings.get(0).quantity().intValue(), "「2 个」→ 数量槽 2");
        assertEquals(5.0, findings.get(0).sizeValue().doubleValue());
        assertEquals(3, findings.get(1).quantity().intValue(), "「3 枚」→ 数量槽 3");
        assertFalse(findings.get(0).quantityIndeterminate());
    }

    @Test
    void 原文锚点能切回同一片段() {
        String line = "所见: 右下肺见类圆形结节影，边界清楚，最大径约 8mm。";
        List<ReportTextParser.ReportExam> exams = parse(String.join("\n",
                "检查号: EXAM-0001",
                line));

        ReportFinding f = exams.get(0).findings().get(0);
        String source = "所见: 右下肺见类圆形结节影，边界清楚，最大径约 8mm。";
        assertEquals(f.rawText(), source.substring(f.anchor().charStart(), f.anchor().charEnd()));
        assertEquals(2, f.anchor().line());
    }

    @Test
    void 所见前没有检查号时不猜归属() {
        List<ReportTextParser.ReportExam> exams = parse(String.join("\n",
                "所见: 右下肺见结节影。",
                "检查号: EXAM-0001",
                "所见: 左肺上叶见小结节影。"));

        assertEquals(1, exams.size());
        assertEquals("EXAM-0001", exams.get(0).examNo());
        assertEquals(1, exams.get(0).findings().size());
    }

    private static void assertFalse(boolean value) {
        org.junit.jupiter.api.Assertions.assertFalse(value);
    }
}
