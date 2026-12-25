package com.imagingai.consistency.report;

import com.imagingai.consistency.im.CardPrivacy;
import com.imagingai.consistency.metrics.BatchMetrics;
import com.imagingai.consistency.metrics.ConfusionMatrix;
import com.imagingai.consistency.metrics.DenominatorBreakdown;
import com.imagingai.consistency.metrics.DimensionRate;
import com.imagingai.consistency.metrics.MetricsEngine;
import com.imagingai.consistency.model.DimensionVerdict;
import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.Verdict;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 评估表 XLSX / CSV 导出：表头、列数、BOM、分页、冻结、对齐与敏感字段扫描。 */
class AssessmentTableExporterTest {

    @TempDir
    Path temp;

    @Test
    void exportsMatchingColumnsBomFreezePanePaginationAndNoSensitiveData() throws Exception {
        BatchMetrics metrics = metrics();
        List<Verdict> verdicts = new ArrayList<>();
        for (int i = 1; i <= 205; i++) {
            String id = String.format("V-%04d", i);
            String exam = String.format("EXAM-%04d", i);
            String longEvidence = i == 1
                    ? "姓名 张三 住院号 12345678 UID 1.2.840.10008.1.2 右肺下叶见结节影最大径约 12mm，"
                            + "边界清，密度均匀，周围未见明显毛刺及胸膜牵拉，建议随访复查，".repeat(3)
                    : "右肺下叶见结节影，最大径约 12mm";
            verdicts.add(new Verdict(id, "B-1", exam, "v3.2", "LOT-1",
                    i % 5 == 0 ? OverallVerdict.PARTIAL : OverallVerdict.CONSISTENT,
                    DimensionVerdict.CONSISTENT, DimensionVerdict.CONSISTENT,
                    DimensionVerdict.CONSISTENT, null, null, List.of("R5", "R6", "R7"),
                    "DIMENSION_MISMATCH", "", longEvidence, "report-findings.txt", 6,
                    "EXAM-0001,v3.2,LOT-1,右肺下叶,12.0,mm,1", "vendor-ai.csv", 5));
        }
        Path out = temp.resolve("export");
        AssessmentTableExporter.ExportResult result = AssessmentTableExporter.export(
                out, "B-1", "v3.2", metrics, verdicts, "放射科医师-张");

        assertTrue(Files.exists(result.xlsx()));
        assertTrue(Files.exists(result.csv()));
        assertEquals(205, result.dataRows());
        assertEquals(2, result.sheetCount());
        assertTrue(result.xlsx().getFileName().toString().contains("B-1"));
        assertTrue(result.xlsx().getFileName().toString().contains("v3.2"));
        assertFalse(CardPrivacy.containsPatientIdentifier(result.xlsx().getFileName().toString()));

        String csv = Files.readString(result.csv(), StandardCharsets.UTF_8);
        assertTrue(csv.startsWith("\uFEFF"));
        String[] lines = csv.substring(1).split("\r\n");
        assertEquals(206, lines.length);
        assertEquals(String.join(",", AssessmentTableExporter.COLUMNS), lines[0]);
        assertTrue(lines[0].contains("公式"));
        assertTrue(lines[0].contains("分母"));
        assertEquals(AssessmentTableExporter.COLUMNS.length, lines[0].split(",").length);
        assertFalse(csv.contains("张三"));
        assertFalse(csv.contains("12345678"));
        assertFalse(csv.contains("1.2.840.10008"));
        assertFalse(CardPrivacy.containsPatientIdentifier(csv));

        try (InputStream in = Files.newInputStream(result.xlsx());
             XSSFWorkbook wb = new XSSFWorkbook(in)) {
            assertEquals(2, wb.getNumberOfSheets());
            Sheet first = wb.getSheetAt(0);
            assertNotNull(first.getPaneInformation());
            assertTrue(first.getPaneInformation().isFreezePane());
            assertEquals(1, first.getPaneInformation().getHorizontalSplitTopRow());
            Row header = first.getRow(0);
            for (int c = 0; c < AssessmentTableExporter.COLUMNS.length; c++) {
                assertEquals(AssessmentTableExporter.COLUMNS[c], header.getCell(c).getStringCellValue());
            }
            Row data = first.getRow(1);
            Cell denominator = data.getCell(1);
            assertEquals(HorizontalAlignment.RIGHT, denominator.getCellStyle().getAlignment());
            assertEquals("Consolas", wb.getFontAt(denominator.getCellStyle().getFontIndexAsInt()).getFontName());
            assertEquals(60, denominator.getNumericCellValue());

            // 长文本截断 + 批注（等同 title）
            Cell evidenceCell = data.getCell(10);
            assertTrue(evidenceCell.getStringCellValue().length() <= AssessmentTableExporter.MAX_TEXT_LENGTH + 1);
            assertNotNull(evidenceCell.getCellComment());
            assertTrue(evidenceCell.getCellComment().getString().getString().contains("右肺下叶"));

            CellStyle textStyle = data.getCell(9).getCellStyle();
            assertEquals(HorizontalAlignment.LEFT, textStyle.getAlignment());
            assertEquals(200, first.getPhysicalNumberOfRows() - 1);
            assertEquals(5, wb.getSheetAt(1).getPhysicalNumberOfRows() - 1);
        }
    }

    private BatchMetrics metrics() {
        DenominatorBreakdown breakdown = DenominatorBreakdown.of(60, 50, 5, 5);
        ConfusionMatrix matrix = new ConfusionMatrix(50, 0, 0, 0, 5);
        return new BatchMetrics("B-1", 60, 50, 0, 0, 5, 0, 0, 0, 5, 0, 0,
                50.0 / 60, matrix, breakdown,
                List.of(DimensionRate.of("部位", 48, 50),
                        DimensionRate.of("尺寸", 46, 50),
                        DimensionRate.of("数量", 49, 50)),
                List.of(), MetricsEngine.FORMULA, Instant.now());
    }
}
