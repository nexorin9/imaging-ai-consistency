package com.imagingai.consistency.report;

import com.imagingai.consistency.im.CardPrivacy;
import com.imagingai.consistency.metrics.BatchMetrics;
import com.imagingai.consistency.metrics.DenominatorBreakdown;
import com.imagingai.consistency.metrics.DimensionRate;
import com.imagingai.consistency.model.Verdict;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Comment;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 评审方可带走的评估表：XLSX 与 CSV 两份，列结构一致。
 *
 * <p>XLSX 表头冻结、数值右对齐（等宽数字字体）、长文本截断并加批注（等同 title 提示）、
 * 超过 200 行自动分页；CSV 带 UTF-8 BOM 便于院内 Excel 直接打开。
 * 两份产物均不含原始 UID 与患者标识。</p>
 */
public final class AssessmentTableExporter {

    public static final int ROWS_PER_SHEET = 200;
    public static final int MAX_TEXT_LENGTH = 60;

    /** 约定列：公式 / 分母 / 判定 / 依据 / 原句 / 原检查号 / 模型版本 / 确认人 + 分母三段 + 分项一致率。 */
    public static final String[] COLUMNS = {
            "公式", "分母", "分母构成_已判定", "分母构成_拒判", "分母构成_未取数",
            "分项一致率_部位", "分项一致率_尺寸", "分项一致率_数量",
            "判定", "依据", "原句", "原检查号", "模型版本", "确认人", "批次号", "结论号"
    };

    private static final int[] NUMERIC_COLUMNS = {1, 2, 3, 4, 5, 6, 7};

    private AssessmentTableExporter() {
    }

    public record ExportResult(Path xlsx, Path csv, int sheetCount, int dataRows) {
    }

    public static ExportResult export(Path outDir, String batchId, String modelVersion,
                                      BatchMetrics metrics, List<Verdict> verdicts, String reviewer)
            throws IOException {
        Files.createDirectories(outDir);
        String safeBatch = safeName(batchId);
        String safeModel = safeName(modelVersion);
        Path xlsx = outDir.resolve("评估表-" + safeBatch + "-" + safeModel + ".xlsx");
        Path csv = outDir.resolve("评估表-" + safeBatch + "-" + safeModel + ".csv");
        List<List<String>> rows = buildRows(batchId, modelVersion, metrics,
                verdicts == null ? List.of() : verdicts, reviewer);
        writeCsv(csv, rows);
        int sheets = writeXlsx(xlsx, rows);
        return new ExportResult(xlsx, csv, sheets, rows.size());
    }

    private static List<List<String>> buildRows(String batchId, String modelVersion,
                                                BatchMetrics metrics, List<Verdict> verdicts,
                                                String reviewer) {
        DenominatorBreakdown breakdown = metrics == null
                ? DenominatorBreakdown.of(0, 0, 0, 0) : metrics.denominatorBreakdown();
        String formula = metrics == null || metrics.formula() == null ? "" : metrics.formula();
        List<DimensionRate> rates = metrics == null ? List.of() : metrics.dimensionRates();
        String siteRate = rateOf(rates, "部位");
        String sizeRate = rateOf(rates, "尺寸");
        String qtyRate = rateOf(rates, "数量");
        String approver = reviewer == null || reviewer.isBlank() ? "待人工确认" : reviewer;

        List<List<String>> rows = new ArrayList<>();
        for (Verdict v : verdicts) {
            String evidence = CardPrivacy.sanitize(v.reportEvidence());
            String ai = CardPrivacy.sanitize(v.aiEvidence());
            String basis = String.join("|", v.ruleIds()) + (v.reasonCode() == null ? "" : " " + v.reasonCode());
            rows.add(List.of(
                    formula,
                    String.valueOf(breakdown.planned()),
                    String.valueOf(breakdown.decided()),
                    String.valueOf(breakdown.rejected()),
                    String.valueOf(breakdown.notFetched()),
                    siteRate, sizeRate, qtyRate,
                    v.overall().label(),
                    CardPrivacy.sanitize(basis),
                    "AI：" + ai + " / 报告：" + evidence,
                    v.examNo(),
                    v.modelVersion() == null ? modelVersion : v.modelVersion(),
                    approver,
                    v.batchId() == null ? batchId : v.batchId(),
                    v.verdictId()));
        }
        return rows;
    }

    private static String rateOf(List<DimensionRate> rates, String dimension) {
        for (DimensionRate r : rates) {
            if (dimension.equals(r.dimension())) {
                return r.rate() == null ? "-" : String.format(Locale.ROOT, "%.4f", r.rate());
            }
        }
        return "-";
    }

    private static void writeCsv(Path file, List<List<String>> rows) throws IOException {
        try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            writer.write('\uFEFF');
            writer.write(String.join(",", COLUMNS));
            writer.write("\r\n");
            for (List<String> row : rows) {
                List<String> escaped = new ArrayList<>();
                for (String cell : row) {
                    escaped.add(VerdictCsvWriter.escape(cell));
                }
                writer.write(String.join(",", escaped));
                writer.write("\r\n");
            }
        }
        assertClean(Files.readString(file, StandardCharsets.UTF_8));
    }

    private static int writeXlsx(Path file, List<List<String>> rows) throws IOException {
        int pages = Math.max(1, (rows.size() + ROWS_PER_SHEET - 1) / ROWS_PER_SHEET);
        try (Workbook wb = new XSSFWorkbook()) {
            CellStyle headerStyle = headerStyle(wb);
            CellStyle textStyle = textStyle(wb);
            CellStyle numberStyle = numberStyle(wb);
            for (int page = 0; page < pages; page++) {
                Sheet sheet = wb.createSheet(pages == 1 ? "评估表" : "评估表-第" + (page + 1) + "页");
                Row header = sheet.createRow(0);
                for (int c = 0; c < COLUMNS.length; c++) {
                    Cell cell = header.createCell(c);
                    cell.setCellValue(COLUMNS[c]);
                    cell.setCellStyle(headerStyle);
                    sheet.setColumnWidth(c, Math.min(60, Math.max(12, COLUMNS[c].length() * 2 + 6)) * 256);
                }
                sheet.createFreezePane(0, 1);
                int from = page * ROWS_PER_SHEET;
                int to = Math.min(rows.size(), from + ROWS_PER_SHEET);
                for (int r = from; r < to; r++) {
                    Row row = sheet.createRow(r - from + 1);
                    List<String> values = rows.get(r);
                    for (int c = 0; c < COLUMNS.length; c++) {
                        String value = values.get(c);
                        Cell cell = row.createCell(c);
                        boolean numeric = isNumericColumn(c);
                        cell.setCellStyle(numeric ? numberStyle : textStyle);
                        if (value.length() > MAX_TEXT_LENGTH) {
                            cell.setCellValue(value.substring(0, MAX_TEXT_LENGTH) + "…");
                            Comment comment = sheet.createDrawingPatriarch().createCellComment(
                                    new org.apache.poi.xssf.usermodel.XSSFClientAnchor(0, 0, 0, 0, c, r - from + 1, c + 1, r - from + 2));
                            comment.setString(new org.apache.poi.xssf.usermodel.XSSFRichTextString(value));
                        } else if (numeric && isDouble(value)) {
                            cell.setCellValue(Double.parseDouble(value));
                        } else if (numeric && isInteger(value)) {
                            cell.setCellValue(Integer.parseInt(value));
                        } else {
                            cell.setCellValue(value);
                        }
                    }
                }
            }
            try (OutputStream out = Files.newOutputStream(file)) {
                wb.write(out);
            }
        }
        assertClean(readXlsxText(file));
        return pages;
    }

    private static String readXlsxText(Path file) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (Workbook wb = new XSSFWorkbook(Files.newInputStream(file))) {
            for (Sheet sheet : wb) {
                for (Row row : sheet) {
                    for (Cell cell : row) {
                        sb.append(cell.toString()).append('\n');
                    }
                }
            }
        }
        return sb.toString();
    }

    private static void assertClean(String content) {
        if (CardPrivacy.containsPatientIdentifier(content)) {
            throw new IllegalStateException("评估表含原始 UID 或患者标识，拒绝导出");
        }
    }

    private static boolean isNumericColumn(int c) {
        for (int n : NUMERIC_COLUMNS) {
            if (n == c) {
                return true;
            }
        }
        return false;
    }

    private static boolean isInteger(String s) {
        try {
            Integer.parseInt(s);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean isDouble(String s) {
        try {
            Double.parseDouble(s);
            return s.contains(".");
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static CellStyle headerStyle(Workbook wb) {
        CellStyle style = wb.createCellStyle();
        Font font = wb.createFont();
        font.setBold(true);
        style.setFont(font);
        style.setAlignment(HorizontalAlignment.CENTER);
        return style;
    }

    private static CellStyle textStyle(Workbook wb) {
        CellStyle style = wb.createCellStyle();
        style.setAlignment(HorizontalAlignment.LEFT);
        style.setWrapText(false);
        return style;
    }

    private static CellStyle numberStyle(Workbook wb) {
        CellStyle style = wb.createCellStyle();
        Font font = wb.createFont();
        font.setFontName("Consolas"); // 等宽数字字体，等效 tabular-nums
        style.setFont(font);
        style.setAlignment(HorizontalAlignment.RIGHT);
        style.setDataFormat(wb.createDataFormat().getFormat("0.####"));
        return style;
    }

    private static String safeName(String value) {
        if (value == null || value.isBlank()) {
            return "UNKNOWN";
        }
        return value.replaceAll("[^A-Za-z0-9._\\u4e00-\\u9fa5-]", "_");
    }
}
