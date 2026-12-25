package com.imagingai.consistency.compare;

import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.model.Anchor;
import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.ReportFinding;
import com.imagingai.consistency.model.Verdict;
import com.imagingai.consistency.parse.ReportTextParser;
import com.imagingai.consistency.report.CriticalValueWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 危急值双重检测、单列产物与台账写回边界。 */
class CriticalValueTest {

    private static final String EXAM = "EXAM-CRIT-1";
    private static final String SITE = "右下肺";
    private static final String CODE = "T-D4003";

    @TempDir
    Path tempDir;

    @Test
    void 关键词命中打标并只提示院内流程() {
        Verdict v = one(new VerdictEngine(1.0, List.of()).compare(EXAM,
                exams(rf("右下肺见结节，发现危急值，立即报告")),
                List.of(ann("右下肺见结节，发现危急值，立即报告"))));

        assertEquals("CRITICAL_VALUE_HIT", v.reasonCode());
        assertEquals(OverallVerdict.NEEDS_REVIEW, v.overall());
        assertTrue(v.note().contains(CriticalHit.PROMPT));
        assertEquals(CriticalHitKind.KEYWORD, CriticalValueCase.fromVerdict(v, List.of())
                .orElseThrow().hit().kind());
    }

    @Test
    void 数值阈值命中写明是阈值方式() {
        CriticalValueRule rule = new CriticalValueRule("血小板计数", "血小板计数", 20, 1000, "10^9/L");
        String text = "血小板计数 15";

        Verdict v = one(new VerdictEngine(1.0, List.of(rule)).compare(EXAM,
                exams(rf(text)), List.of(ann(text))));
        CriticalHit hit = CriticalValueCase.fromVerdict(v, List.of(rule)).orElseThrow().hit();

        assertEquals("CRITICAL_VALUE_HIT", v.reasonCode());
        assertEquals(CriticalHitKind.NUMERIC_THRESHOLD, hit.kind());
        assertTrue(hit.display().contains("数值阈值命中"));
        assertTrue(hit.display().contains("15"));
    }

    @Test
    void 未命中保持普通对拍结论() {
        Verdict v = one(new VerdictEngine(1.0, List.of()).compare(EXAM,
                exams(rf("右下肺见结节，直径约8mm")),
                List.of(ann("右肺下叶见结节，8.2mm"))));

        assertFalse("CRITICAL_VALUE_HIT".equals(v.reasonCode()));
        assertFalse(CriticalValueCase.fromVerdict(v, List.of()).isPresent());
    }

    @Test
    void 默认阈值配置不内置医学数值() {
        assertTrue(CriticalValueRules.loadDefault().isEmpty(),
                "阈值须由本院配置，产品不得内置未经校验的医学阈值");
    }

    @Test
    void 命中结论被排除出自动写回集合() {
        Verdict critical = verdict("V-C1", OverallVerdict.NEEDS_REVIEW, "CRITICAL_VALUE_HIT",
                "发现危急值，" + CriticalHit.PROMPT);
        Verdict forced = verdict("V-C2", OverallVerdict.CONSISTENT, "CRITICAL_VALUE_HIT",
                "血小板计数 15");
        Verdict textHit = verdict("V-C3", OverallVerdict.CONSISTENT, "MATCHED",
                "报告发现危急值，须人工处理");
        Verdict normal = verdict("V-C4", OverallVerdict.CONSISTENT, "MATCHED", "右下肺见结节");

        List<Verdict> candidates = LedgerWritePolicy.autoWriteCandidates(
                List.of(critical, forced, textHit, normal));

        assertEquals(List.of(normal), candidates);
        assertFalse(LedgerWritePolicy.allowed(critical));
        assertFalse(LedgerWritePolicy.allowed(forced), "即使误标成可比，命中原因码也必须拦住");
        assertFalse(LedgerWritePolicy.allowed(textHit), "未打标但原文命中同样拦住");
    }

    @Test
    void 单列评估表与卡片文案不含诊断或处置建议() throws Exception {
        CriticalValueRule rule = new CriticalValueRule("血小板计数", "血小板计数", 20, 1000, "10^9/L");
        Verdict keyword = one(new VerdictEngine(1.0, List.of()).compare(EXAM,
                exams(rf("发现危急值，立即报告")), List.of(ann("发现危急值，立即报告"))));
        Verdict threshold = one(new VerdictEngine(1.0, List.of(rule)).compare(EXAM,
                exams(rf("血小板计数 15")), List.of(ann("血小板计数 15"))));
        List<CriticalValueCase> cases = List.of(
                CriticalValueCase.fromVerdict(keyword, List.of()).orElseThrow(),
                CriticalValueCase.fromVerdict(threshold, List.of(rule)).orElseThrow());

        List<Path> files = CriticalValueWriter.write(tempDir, "BATCH-CRIT", cases);
        String csv = Files.readString(files.get(0), StandardCharsets.UTF_8);
        String card = Files.readString(files.get(1), StandardCharsets.UTF_8);
        String output = csv + card;

        assertTrue(csv.contains("关键词命中"));
        assertTrue(csv.contains("数值阈值命中"));
        assertTrue(output.contains(CriticalHit.PROMPT));
        for (String forbidden : List.of("诊断", "治疗", "建议", "处置", "通知患者", "代发", "手术", "服药")) {
            assertFalse(output.contains(forbidden), "产物不应出现临床指令：" + forbidden);
        }
    }

    private static List<ReportTextParser.ReportExam> exams(ReportFinding rf) {
        return List.of(new ReportTextParser.ReportExam(EXAM, List.of(rf)));
    }

    private static Verdict one(List<Verdict> verdicts) {
        assertEquals(1, verdicts.size());
        return verdicts.get(0);
    }

    private static ReportFinding rf(String raw) {
        return new ReportFinding(EXAM, SITE, CODE, true, 8.2, "mm", 1, false,
                raw, new Anchor("report.txt", 1, 0, raw.length()));
    }

    private static AiAnnotation ann(String raw) {
        return new AiAnnotation(EXAM, "v3.2", "LOT-CRIT", SITE, CODE, true,
                8.2, "mm", 1, false, raw,
                new Anchor("ai.csv", 1, 0, raw.length()), "");
    }

    private static Verdict verdict(String id, OverallVerdict overall, String reasonCode, String evidence) {
        return new Verdict(id, "BATCH-CRIT", EXAM, "v3.2", "LOT-CRIT",
                overall, null, null, null, null, 1.0,
                List.of("R11"), reasonCode, evidence,
                evidence, "report.txt", 1, null, null, null);
    }
}
