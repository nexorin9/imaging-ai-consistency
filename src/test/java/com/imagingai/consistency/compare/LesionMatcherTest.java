package com.imagingai.consistency.compare;

import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.model.Anchor;
import com.imagingai.consistency.model.ReportFinding;
import com.imagingai.consistency.parse.SiteSynonyms;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 多病灶集合最大匹配：代价函数、一对一 / 多对一 / 单侧多出、顺序无关性。 */
class LesionMatcherTest {

    private static final String EXAM = "EXAM-MATCH-1";
    private final LesionMatcher matcher = new LesionMatcher(SiteSynonyms.loadDefault());

    @Test
    void 代价函数部位主代价与尺寸次级代价分离() {
        ReportFinding r = rf("R", "右下肺", "T-D4003", 8.2);
        AiAnnotation same = ann("A1", "右肺下叶", "T-D4003", 8.2);
        AiAnnotation near = ann("A2", "右下肺野", "T-D4003", 8.4);
        AiAnnotation far = ann("A3", "左下肺", "T-D4006", 8.2);

        assertEquals(0, matcher.pairCost(r, same), "同义归一后同码同侧 → 部位代价 0");
        assertTrue(matcher.pairCost(r, near) <= 1, "尺寸差 0.2mm 只作次级代价");
        assertTrue(matcher.pairCost(r, far) >= LesionMatcher.SITE_DIFFERENT, "不同部位给大额代价");
    }

    @Test
    void 一对一全配对按尺寸更接近者优先() {
        List<ReportFinding> reports = List.of(
                rf("R1", "右下肺", "T-D4003", 8.0),
                rf("R2", "右肺下叶", "T-D4003", 20.0));
        List<AiAnnotation> ais = List.of(
                ann("A1", "右下肺野", "T-D4003", 19.5),
                ann("A2", "右肺下叶", "T-D4003", 8.2));

        LesionMatcher.Result result = matcher.match(reports, ais);

        assertEquals(2, result.pairs().size());
        assertTrue(result.reportUnpaired().isEmpty());
        assertTrue(result.aiUnpaired().isEmpty());
        assertTrue(result.pairs().stream().anyMatch(p ->
                p.report().rawText().equals("R1") && p.ai().rawText().equals("A2")));
        assertTrue(result.pairs().stream().anyMatch(p ->
                p.report().rawText().equals("R2") && p.ai().rawText().equals("A1")));
    }

    @Test
    void 多对一时未配对报告进报告侧未配对集() {
        List<ReportFinding> reports = List.of(
                rf("R1", "右下肺", "T-D4003", 8.0),
                rf("R2", "左下肺", "T-D4006", 6.0));
        List<AiAnnotation> ais = List.of(ann("A1", "右肺下叶", "T-D4003", 8.2));

        LesionMatcher.Result result = matcher.match(reports, ais);

        assertEquals(1, result.pairs().size());
        assertEquals(1, result.reportUnpaired().size());
        assertEquals("R2", result.reportUnpaired().get(0).rawText());
        assertTrue(result.aiUnpaired().isEmpty());
    }

    @Test
    void 单侧多出时未配对标注进标注侧未配对集() {
        List<ReportFinding> reports = List.of(rf("R1", "右下肺", "T-D4003", 8.0));
        List<AiAnnotation> ais = List.of(
                ann("A1", "右下肺野", "T-D4003", 8.2),
                ann("A2", "左肺上叶", "T-D4004", 5.0));

        LesionMatcher.Result result = matcher.match(reports, ais);

        assertEquals(1, result.pairs().size());
        assertEquals("A1", result.pairs().get(0).ai().rawText());
        assertTrue(result.reportUnpaired().isEmpty());
        assertEquals(1, result.aiUnpaired().size());
        assertEquals("A2", result.aiUnpaired().get(0).rawText());
    }

    @Test
    void 顺序打乱十次配对与未配对逐条相等() {
        List<ReportFinding> reports = List.of(
                rf("R1", "右下肺", "T-D4003", 8.0),
                rf("R2", "左肺上叶", "T-D4004", 6.0),
                rf("R3", "右肺中叶", "T-D4002", 4.0));
        List<AiAnnotation> ais = List.of(
                ann("A1", "右上肺", "T-D4001", 7.0),
                ann("A2", "右肺下叶", "T-D4003", 8.3),
                ann("A3", "左下肺", "T-D4006", 6.1),
                ann("A4", "右肺中叶", "T-D4002", 4.2));
        String baseline = signature(matcher.match(reports, ais));

        for (int seed = 0; seed < 10; seed++) {
            List<ReportFinding> rs = new ArrayList<>(reports);
            List<AiAnnotation> as = new ArrayList<>(ais);
            Collections.shuffle(rs, new Random(seed));
            Collections.shuffle(as, new Random(seed + 100));
            assertEquals(baseline, signature(matcher.match(rs, as)), "打乱第 " + seed + " 次应逐条相等");
        }
    }

    private static String signature(LesionMatcher.Result result) {
        List<String> pairs = result.pairs().stream()
                .map(p -> LesionMatcher.reportKey(p.report()) + "=>" + LesionMatcher.aiKey(p.ai()))
                .sorted().toList();
        List<String> reportLeft = result.reportUnpaired().stream()
                .map(LesionMatcher::reportKey).sorted().toList();
        List<String> aiLeft = result.aiUnpaired().stream()
                .map(LesionMatcher::aiKey).sorted().toList();
        return "P:" + String.join(";", pairs)
                + "|R:" + String.join(";", reportLeft)
                + "|A:" + String.join(";", aiLeft);
    }

    private static ReportFinding rf(String id, String site, String code, double size) {
        return new ReportFinding(EXAM, site, code, true, size, "mm", null, false,
                id, new Anchor("report.txt", 1, 0, id.length()));
    }

    private static AiAnnotation ann(String id, String site, String code, double size) {
        return new AiAnnotation(EXAM, "v3.2", "LOT-M", site, code, true,
                size, "mm", null, false, id,
                new Anchor("ai.csv", 1, 0, id.length()), "");
    }
}
