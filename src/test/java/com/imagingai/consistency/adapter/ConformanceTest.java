package com.imagingai.consistency.adapter;

import com.imagingai.consistency.model.ReportFinding;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 三路取数 conformance：同一份 60 例分别走 QIDO-RS / 文件投递 / RIS REST，逐字段相等。 */
class ConformanceTest {

    @TempDir
    Path temp;

    private static Path goldCases() {
        return Path.of("tests/gold/cases.json");
    }

    @Test
    void threeChannelsProduceFieldByFieldEqualInternalStructures() throws Exception {
        ConformanceRunner.Result result = ConformanceRunner.run(goldCases(),
                Path.of("reports/conformance-diff.md"));
        assertEquals(60, result.expectedExams().size());
        assertEquals(60, result.qidoExams().size());
        assertEquals(56, result.expectedReports().size());
        assertEquals(56, result.risReports().size());
        assertEquals(56, result.expectedAnnotations().size());
        assertEquals(56, result.droppedAnnotations().size());
        assertTrue(result.differences().isEmpty(), () -> "differences=" + result.differences());

        String md = Files.readString(Path.of("reports/conformance-diff.md"));
        assertTrue(md.contains("差异条数：0"));
        assertTrue(md.contains("无差异"));
        assertTrue(md.contains("ExamRecord 60 / ReportFinding 56 / AiAnnotation 56"));
    }

    @Test
    void tamperedFieldIsLocatedByPathAndExpectedValue() {
        ConformanceRunner.Result reference = runWithoutReport();
        ReportFinding original = reference.expectedReports().get(0);
        ReportFinding tampered = new ReportFinding(original.examNo(), original.siteText(),
                original.siteCode(), original.siteRecognized(), 99.9,
                original.sizeUnit(), original.quantity(), original.quantityIndeterminate(),
                original.rawText(), original.anchor());
        List<ReportFinding> mutated = new ArrayList<>(reference.expectedReports());
        mutated.set(0, tampered);

        List<String> diffs = ConformanceDiff.compare("ReportFinding", mutated, reference.risReports(),
                "siteCode", "siteRecognized", "rawText", "anchor");
        assertEquals(1, diffs.size());
        assertTrue(diffs.get(0).contains("ReportFinding[0].sizeValue"));
        assertTrue(diffs.get(0).contains("期望=" + 99.9));
        assertTrue(diffs.get(0).contains("实际=" + original.sizeValue()));
    }

    @Test
    void tamperedAnnotationDeliveryIsLocated() throws Exception {
        ConformanceRunner.Result reference = runWithoutReport();
        List<String> diffs = ConformanceDiff.compare("AiAnnotation", reference.expectedAnnotations(),
                reference.droppedAnnotations(), "siteCode", "siteRecognized", "rawText", "anchor", "note");
        assertTrue(diffs.isEmpty());
        List<com.imagingai.consistency.model.AiAnnotation> changed =
                new ArrayList<>(reference.droppedAnnotations());
        var first = changed.get(0);
        changed.set(0, new com.imagingai.consistency.model.AiAnnotation(first.examNo(), "v9.9",
                first.deliveryBatch(), first.siteText(), first.siteCode(), first.siteRecognized(),
                first.sizeValue(), first.sizeUnit(), first.quantity(), first.quantityIndeterminate(),
                first.rawText(), first.anchor(), first.note()));
        List<String> located = ConformanceDiff.compare("AiAnnotation", reference.expectedAnnotations(),
                changed, "siteCode", "siteRecognized", "rawText", "anchor", "note");
        assertTrue(located.stream().anyMatch(s -> s.contains("AiAnnotation[0].modelVersion")
                && s.contains("期望=v3.2") && s.contains("实际=v9.9")));
    }

    private ConformanceRunner.Result runWithoutReport() {
        try {
            return ConformanceRunner.run(goldCases(), temp.resolve("conformance-diff.md"));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
