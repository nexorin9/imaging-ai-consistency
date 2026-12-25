package com.imagingai.consistency.metrics;

import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.Verdict;
import com.imagingai.consistency.report.MetricsWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 规则 R10：正常表复算一致、篡改分子/分母报错并定位行列。 */
class FormulaVerifierTest {

    @TempDir
    Path tempDir;

    private final FormulaVerifier verifier = new FormulaVerifier();

    @Test
    void 正常表复算逐位一致() throws Exception {
        RecheckReport report = verifier.verify(validTable());

        assertTrue(report.ok(), report.differences().toString());
        assertEquals(1, report.rows());
        assertTrue(report.totalLine().contains("denominator=10"));
        assertTrue(report.totalLine().contains("differences=0"));
        verifier.verifyOrThrow(validTable());
    }

    @Test
    void 篡改分子报错并定位到行列() throws Exception {
        Path table = tamper(",10,8,80.00%,", ",10,6,80.00%,");

        RecheckReport report = verifier.verify(table);
        assertFalseOk(report);
        assertTrue(report.differences().stream().anyMatch(d ->
                d.line() == 2 && d.column().equals("numerator")), report.differences().toString());

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> verifier.verifyOrThrow(table));
        assertTrue(e.getMessage().contains("line 2"));
        assertTrue(e.getMessage().contains("numerator"));
    }

    @Test
    void 篡改分母报错并定位到行列() throws Exception {
        Path table = tamper(",10,8,80.00%,", ",5,8,80.00%,");

        RecheckReport report = verifier.verify(table);
        assertFalseOk(report);
        assertTrue(report.differences().stream().anyMatch(d ->
                d.line() == 2 && d.column().equals("denominator")), report.differences().toString());

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> verifier.verifyOrThrow(table));
        assertTrue(e.getMessage().contains("line 2"));
        assertTrue(e.getMessage().contains("denominator"));
    }

    @Test
    void 小数呈现也能按呈现精度复算() throws Exception {
        Path table = tamper(",10,8,80.00%,", ",10,8,0.8000,");
        assertTrue(verifier.verify(table).ok(), "0.8000 与 80.00% 应按各自呈现位数据实复算");
    }

    private Path validTable() throws IOException {
        List<Verdict> verdicts = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            verdicts.add(verdict("V" + i, OverallVerdict.CONSISTENT));
        }
        for (int i = 9; i <= 10; i++) {
            verdicts.add(verdict("V" + i, OverallVerdict.INCONSISTENT));
        }
        BatchMetrics metrics = new MetricsEngine().calculate("B-RECHECK",
                PlannedDenominator.fromOrder(10, "复算单测"), verdicts, List.of(), Map.of());
        return MetricsWriter.write(tempDir.resolve("valid"), metrics).get(0);
    }

    private Path tamper(String from, String to) throws IOException {
        Path base = validTable();
        String csv = Files.readString(base, StandardCharsets.UTF_8);
        assertTrue(csv.contains(from), "测试基线应含片段: " + from + "\n" + csv);
        Path tampered = tempDir.resolve("tampered-" + from.hashCode() + ".csv");
        Files.writeString(tampered, csv.replace(from, to), StandardCharsets.UTF_8);
        return tampered;
    }

    private static void assertFalseOk(RecheckReport report) {
        assertEquals(false, report.ok(), "存在篡改时不得静默通过");
    }

    private static Verdict verdict(String id, OverallVerdict overall) {
        return new Verdict(id, "B-RECHECK", "EXAM-R", "v3.2", "LOT-R",
                overall, null, null, null, null, 1.0,
                List.of("R10"), "TEST", "test", "报告原句", "report.txt", 1,
                "标注原句", "ai.csv", 1);
    }
}
