package com.imagingai.consistency.compare;

import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.Verdict;
import com.imagingai.consistency.report.ReviewListWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 规则 R11 六类拒判：原因码、说明、锚点、与不一致严格分离、清单产物。 */
class RejectionClassifierTest {

    @TempDir
    Path tempDir;

    @Test
    void 六类各一例都有原因码说明与锚点() {
        List<RejectionClassifier.Rejection> rs = six();

        assertEquals(List.of(
                "AI_ANNOTATION_ABSENT", "REPORT_NOT_MENTIONED", "AMBIGUOUS_REFERENCE",
                "TOLERANCE_NOT_CONFIGURED", "BINDING_AMBIGUOUS", "CRITICAL_VALUE_HIT"),
                rs.stream().map(r -> r.reason().code()).toList());
        for (RejectionClassifier.Rejection r : rs) {
            assertNotNull(r.reason().note());
            assertFalse(r.note().isBlank());
            assertFalse(r.rawText().isBlank());
            assertNotNull(r.anchor());
            assertTrue(r.anchorRef().contains(":"), "锚点应可点回来源：" + r.anchorRef());
        }
    }

    @Test
    void 否定式危急值不命中() {
        assertTrue(CriticalValueDetector.hit("右下肺见结节，发现危急值，立即报告"));
        assertFalse(CriticalValueDetector.hit("未见危急值，常规随访"));
        assertFalse(CriticalValueDetector.hit("无危急值"));
    }

    @Test
    void 拒判不进不一致分子也不改变既有不一致计数() {
        List<Verdict> batch = new java.util.ArrayList<>(six().stream()
                .map(r -> verdict(r.reason().code(), r.reason().overall(),
                        "报告原句", "标注原句", r.note()))
                .toList());
        batch.add(verdict("DIMENSION_MISMATCH", OverallVerdict.INCONSISTENT,
                "报告 8mm", "标注 12mm", "尺寸不一致"));
        long before = batch.stream().filter(v -> v.overall() == OverallVerdict.INCONSISTENT).count();

        List<RejectionClassifier.Rejection> classified = RejectionClassifier.fromBatch(batch);
        long after = batch.stream().filter(v -> v.overall() == OverallVerdict.INCONSISTENT).count();

        assertEquals(1, before);
        assertEquals(before, after, "分类拒判不应改变不一致计数");
        assertEquals(6, classified.size());
        assertTrue(classified.stream().noneMatch(r -> r.reason().countsAsInconsistency()));
        assertFalse(RejectionClassifier.fromVerdict(batch.get(6)).isPresent(), "真实不一致不应被当拒判");
    }

    @Test
    void 人工清单与判不了清单按批次落盘() throws Exception {
        List<RejectionClassifier.Rejection> rs = six();

        List<Path> files = ReviewListWriter.write(tempDir, "BATCH-R11", rs);

        assertEquals(2, files.size());
        String queue = Files.readString(files.get(0), StandardCharsets.UTF_8);
        String unresolved = Files.readString(files.get(1), StandardCharsets.UTF_8);
        for (String code : List.of("AI_ANNOTATION_ABSENT", "REPORT_NOT_MENTIONED", "AMBIGUOUS_REFERENCE",
                "TOLERANCE_NOT_CONFIGURED", "BINDING_AMBIGUOUS", "CRITICAL_VALUE_HIT")) {
            assertTrue(queue.contains(code), "人工清单应逐条含原因码：" + code);
        }
        assertTrue(queue.contains("binding-candidates:1"), "绑定歧义锚点应可追溯");
        assertTrue(queue.contains("report.txt:1"), "原文锚点应可点回来源");
        for (String category : List.of("口径冲突", "字段缺失", "需临床判断")) {
            assertTrue(unresolved.contains(category), "判不了清单应单列三类：" + category);
        }
    }

    private static List<RejectionClassifier.Rejection> six() {
        return List.of(
                RejectionClassifier.fromVerdict(verdict("AI_ANNOTATION_ABSENT",
                        OverallVerdict.NEEDS_REVIEW, "报告写了右下肺", null, "标注缺席")).orElseThrow(),
                RejectionClassifier.fromVerdict(verdict("REPORT_NOT_MENTIONED",
                        OverallVerdict.LISTED_SEPARATELY, null, "AI 写了右下肺", "报告未提及")).orElseThrow(),
                RejectionClassifier.fromVerdict(verdict("AMBIGUOUS_REFERENCE",
                        OverallVerdict.NEEDS_REVIEW, "部位表述不清", "右肺下叶", "指代不明")).orElseThrow(),
                RejectionClassifier.toleranceNotConfigured("sizeToleranceMm 未配置"),
                RejectionClassifier.bindingAmbiguous("候选 ACC-1 / ACC-2 / ACC-3"),
                RejectionClassifier.fromVerdict(verdict(null,
                        OverallVerdict.NEEDS_REVIEW, "发现危急值，立即报告", null, "机器不给结论")).orElseThrow());
    }

    private static Verdict verdict(String reasonCode, OverallVerdict overall,
                                   String reportEvidence, String aiEvidence, String note) {
        return new Verdict("V-R11", "BATCH-R11", "EXAM-R11", "v3.2", "LOT-R11",
                overall, null, null, null, null, 1.0,
                List.of("R11"), reasonCode, note,
                reportEvidence, reportEvidence == null ? null : "report.txt",
                reportEvidence == null ? null : 1,
                aiEvidence, aiEvidence == null ? null : "ai.csv",
                aiEvidence == null ? null : 1);
    }
}
