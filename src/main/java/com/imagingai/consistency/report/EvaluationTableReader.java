package com.imagingai.consistency.report;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 评估表读取器：从导出的 CSV / XLSX 读回公式列、分母列、分子列、判定列。
 *
 * <p>XLSX 走标准 Zip + XML 解析，不依赖第三方 Excel 库；只读取第一张表。</p>
 */
public final class EvaluationTableReader {

    /** 一行可复算评估表。 */
    public record EvaluationRow(
            int lineNo,
            String batchId,
            String formula,
            int denominator,
            int numerator,
            String rate,
            String verdict,
            String evaluationLine) {
    }

    private EvaluationTableReader() {
    }

    public static List<EvaluationRow> read(Path file) throws IOException {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".csv")) {
            return fromCsv(VerdictCsvWriter.readLines(file));
        }
        if (name.endsWith(".xlsx")) {
            return fromXlsx(file);
        }
        throw new IOException("不支持的评估表格式（仅 CSV / XLSX）: " + file);
    }

    private static List<EvaluationRow> fromCsv(List<String> lines) throws IOException {
        if (lines.isEmpty()) {
            throw new IOException("评估表为空");
        }
        Map<String, Integer> header = headerMap(split(lines.get(0)));
        List<EvaluationRow> rows = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank()) {
                continue;
            }
            rows.add(toRow(i + 1, split(line), header));
        }
        return rows;
    }

    private static List<EvaluationRow> fromXlsx(Path file) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            List<String> shared = readSharedStrings(zip);
            ZipEntry sheet = zip.getEntry("xl/worksheets/sheet1.xml");
            if (sheet == null) {
                throw new IOException("XLSX 缺少第一张工作表: " + file);
            }
            Document doc = parse(zip.getInputStream(sheet).readAllBytes());
            NodeList rowNodes = doc.getElementsByTagName("row");
            List<List<String>> table = new ArrayList<>();
            for (int i = 0; i < rowNodes.getLength(); i++) {
                Element rowElement = (Element) rowNodes.item(i);
                NodeList cells = rowElement.getElementsByTagName("c");
                List<String> cellsText = new ArrayList<>();
                for (int j = 0; j < cells.getLength(); j++) {
                    Element cell = (Element) cells.item(j);
                    String ref = cell.getAttribute("r");
                    int column = columnIndex(ref);
                    while (cellsText.size() <= column) {
                        cellsText.add("");
                    }
                    cellsText.set(column, cellText(cell, shared));
                }
                table.add(cellsText);
            }
            if (table.isEmpty()) {
                throw new IOException("XLSX 工作表为空: " + file);
            }
            Map<String, Integer> header = headerMap(table.get(0));
            List<EvaluationRow> rows = new ArrayList<>();
            for (int i = 1; i < table.size(); i++) {
                List<String> cells = table.get(i);
                if (cells.stream().allMatch(String::isBlank)) {
                    continue;
                }
                rows.add(toRow(i + 1, cells, header));
            }
            return rows;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("XLSX 读取失败: " + e.getMessage(), e);
        }
    }

    private static List<String> readSharedStrings(ZipFile zip) throws Exception {
        ZipEntry entry = zip.getEntry("xl/sharedStrings.xml");
        List<String> out = new ArrayList<>();
        if (entry == null) {
            return out;
        }
        Document doc = parse(zip.getInputStream(entry).readAllBytes());
        NodeList items = doc.getElementsByTagName("si");
        for (int i = 0; i < items.getLength(); i++) {
            NodeList texts = ((Element) items.item(i)).getElementsByTagName("t");
            StringBuilder sb = new StringBuilder();
            for (int j = 0; j < texts.getLength(); j++) {
                sb.append(texts.item(j).getTextContent());
            }
            out.add(sb.toString());
        }
        return out;
    }

    private static Document parse(byte[] bytes) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
    }

    private static String cellText(Element cell, List<String> shared) {
        String type = cell.getAttribute("t");
        NodeList values = cell.getElementsByTagName("v");
        if ("inlineStr".equals(type)) {
            NodeList texts = cell.getElementsByTagName("t");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < texts.getLength(); i++) {
                sb.append(texts.item(i).getTextContent());
            }
            return sb.toString();
        }
        if (values.getLength() == 0) {
            return "";
        }
        String raw = values.item(0).getTextContent();
        if ("s".equals(type)) {
            int index = Integer.parseInt(raw);
            return index >= 0 && index < shared.size() ? shared.get(index) : "";
        }
        return raw;
    }

    private static int columnIndex(String ref) {
        int index = 0;
        for (int i = 0; i < ref.length(); i++) {
            char c = Character.toUpperCase(ref.charAt(i));
            if (c < 'A' || c > 'Z') {
                break;
            }
            index = index * 26 + (c - 'A' + 1);
        }
        return Math.max(0, index - 1);
    }

    private static EvaluationRow toRow(int lineNo, List<String> cells, Map<String, Integer> header) throws IOException {
        try {
            return new EvaluationRow(
                    lineNo,
                    cell(cells, header, "batch_id"),
                    cell(cells, header, "formula"),
                    Integer.parseInt(cell(cells, header, "denominator")),
                    Integer.parseInt(cell(cells, header, "numerator")),
                    cell(cells, header, "rate"),
                    cell(cells, header, "verdict"),
                    cell(cells, header, "evaluation_line"));
        } catch (NumberFormatException e) {
            throw new IOException("评估表第 " + lineNo + " 行分母/分子不是整数", e);
        }
    }

    private static Map<String, Integer> headerMap(List<String> header) throws IOException {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (int i = 0; i < header.size(); i++) {
            map.put(header.get(i).replace("\uFEFF", "").trim(), i);
        }
        for (String required : List.of("formula", "denominator", "numerator", "rate", "verdict")) {
            if (!map.containsKey(required)) {
                throw new IOException("评估表缺列: " + required);
            }
        }
        return map;
    }

    private static String cell(List<String> cells, Map<String, Integer> header, String name) {
        Integer index = header.get(name);
        if (index == null || index >= cells.size()) {
            return "";
        }
        return cells.get(index).trim();
    }

    /** 支持双引号包裹与转义逗号的 CSV 行拆分。 */
    private static List<String> split(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    current.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                cells.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        cells.add(current.toString());
        return cells;
    }
}
