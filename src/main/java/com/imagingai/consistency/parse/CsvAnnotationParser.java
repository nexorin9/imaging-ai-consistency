package com.imagingai.consistency.parse;

import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.model.Anchor;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 厂商 AI 标注清单（CSV）解析 —— 厂商最常见的交付形态：往目录里丢一份表。
 *
 * <p>现场真实形态：GB18030 编码、表格上方有交付说明（多表头）、列名各厂商不一、
 * 缺列、空行、同一检查多行、数量列写「多发」或写错。本解析器逐行处理：
 * 脏行被标出来并计入不可判定，<b>不</b>中断整批，也<b>不</b>被静默补齐。</p>
 */
public final class CsvAnnotationParser {

    /** 标准字段名。 */
    private static final String F_EXAM = "examNo";
    private static final String F_MODEL = "modelVersion";
    private static final String F_BATCH = "deliveryBatch";
    private static final String F_SITE = "siteText";
    private static final String F_SIZE_VALUE = "sizeValue";
    private static final String F_SIZE_UNIT = "sizeUnit";
    private static final String F_QUANTITY = "quantity";

    /** 数量不可确定的表述。 */
    private static final List<String> MULTI_MARKERS = List.of("多发", "散在", "多个", "数个", "多枚");

    /** 脏行（该行不可用，不参与对拍）。 */
    public record DirtyRow(int line, String reason, String rawLine) {
    }

    /** 一次交付解析的结果。 */
    public record Delivery(
            String source,
            String encoding,
            List<AiAnnotation> annotations,
            List<DirtyRow> dirtyRows,
            int blankLines,
            int preambleLines) {
    }

    private static final Map<String, String> COLUMN_ALIASES = buildAliases();

    private CsvAnnotationParser() {
    }

    private static Map<String, String> buildAliases() {
        Map<String, String> m = new HashMap<>();
        m.put("检查号", F_EXAM);
        m.put("exam_no", F_EXAM);
        m.put("examno", F_EXAM);
        m.put("study_instance_uid", F_EXAM);
        m.put("accession_no", F_EXAM);
        m.put("模型版本", F_MODEL);
        m.put("model_version", F_MODEL);
        m.put("模型名称", F_MODEL);
        m.put("交付批次", F_BATCH);
        m.put("delivery_batch", F_BATCH);
        m.put("批次号", F_BATCH);
        m.put("部位", F_SITE);
        m.put("site", F_SITE);
        m.put("site_text", F_SITE);
        m.put("尺寸数值", F_SIZE_VALUE);
        m.put("size_value", F_SIZE_VALUE);
        m.put("尺寸", F_SIZE_VALUE);
        m.put("尺寸单位", F_SIZE_UNIT);
        m.put("size_unit", F_SIZE_UNIT);
        m.put("单位", F_SIZE_UNIT);
        m.put("数量", F_QUANTITY);
        m.put("quantity", F_QUANTITY);
        m.put("病灶数量", F_QUANTITY);
        return m;
    }

    /** 解析一份交付清单。 */
    public static Delivery parse(Path file) throws IOException {
        return parse(file, SiteSynonyms.loadDefault());
    }

    /** 解析一份交付清单（显式传入部位同义词表）。 */
    public static Delivery parse(Path file, SiteSynonyms synonyms) throws IOException {
        return parse(file.getFileName().toString(), Files.readAllBytes(file), synonyms);
    }

    /** 解析一份交付清单（显式传入部位同义词表）。 */
    public static Delivery parse(String source, byte[] bytes, SiteSynonyms synonyms) throws IOException {
        String text;
        String encoding;
        try {
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            text = decoder.decode(ByteBuffer.wrap(bytes)).toString();
            encoding = "UTF-8";
        } catch (CharacterCodingException e) {
            // 厂商交付普遍是 GB18030 —— 逐行标记由调用方按脏行处理，不抛异常中断整批。
            text = new String(bytes, Charset.forName("GB18030"));
            encoding = "GB18030";
        }

        String[] lines = text.split("\r\n|\n|\r", -1);
        List<AiAnnotation> annotations = new ArrayList<>();
        List<DirtyRow> dirtyRows = new ArrayList<>();
        int blankLines = 0;
        int preambleLines = 0;

        int headerIndex = -1;
        int headerCellCount = 0;
        Map<String, Integer> headerMap = null;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.trim().isEmpty()) {
                if (headerIndex >= 0) {
                    blankLines++;
                }
                continue;
            }
            List<String> cells = splitCsvLine(line);
            Map<String, Integer> candidate = mapHeader(cells);
            if (candidate != null && candidate.containsKey(F_EXAM) && candidate.containsKey(F_SITE)) {
                headerIndex = i;
                headerMap = candidate;
                headerCellCount = cells.size();
                break;
            }
            preambleLines++;
        }

        if (headerMap == null) {
            throw new IOException("厂商标注清单未找到表头（需含「检查号」与「部位」列）: " + source);
        }

        for (int i = headerIndex + 1; i < lines.length; i++) {
            String line = lines[i];
            if (line.trim().isEmpty()) {
                blankLines++;
                continue;
            }
            List<String> cells = splitCsvLine(line);
            int lineNo = i + 1;

            if (cells.size() > headerCellCount) {
                dirtyRows.add(new DirtyRow(lineNo, "列数多于表头", line));
                continue;
            }

            String examNo = cell(cells, headerMap, F_EXAM);
            String modelVersion = cell(cells, headerMap, F_MODEL);
            String deliveryBatch = cell(cells, headerMap, F_BATCH);
            String siteText = cell(cells, headerMap, F_SITE);
            String sizeRaw = cell(cells, headerMap, F_SIZE_VALUE);
            String sizeUnit = cell(cells, headerMap, F_SIZE_UNIT);
            String quantityRaw = cell(cells, headerMap, F_QUANTITY);

            List<String> notes = new ArrayList<>();
            if (cells.size() < headerCellCount) {
                notes.add("缺 " + (headerCellCount - cells.size()) + " 列");
            }
            if (examNo == null || examNo.isBlank()) {
                dirtyRows.add(new DirtyRow(lineNo, "缺检查号", line));
                continue;
            }
            if (modelVersion == null || modelVersion.isBlank()) {
                dirtyRows.add(new DirtyRow(lineNo, "缺模型版本（厂商侧唯一可追溯线索）", line));
                continue;
            }
            if (deliveryBatch == null || deliveryBatch.isBlank()) {
                dirtyRows.add(new DirtyRow(lineNo, "缺交付批次（厂商侧唯一可追溯线索）", line));
                continue;
            }
            if (siteText == null || siteText.isBlank()) {
                dirtyRows.add(new DirtyRow(lineNo, "缺部位", line));
                continue;
            }

            Double sizeValue = null;
            if (sizeRaw != null && !sizeRaw.isBlank()) {
                try {
                    sizeValue = Double.valueOf(sizeRaw.trim());
                } catch (NumberFormatException e) {
                    dirtyRows.add(new DirtyRow(lineNo, "尺寸数值非数字: " + sizeRaw.trim(), line));
                    continue;
                }
            }

            Integer quantity = null;
            boolean quantityIndeterminate = false;
            if (quantityRaw == null || quantityRaw.isBlank()) {
                quantityIndeterminate = true;
                notes.add("数量缺列，按不可确定处理");
            } else {
                String q = quantityRaw.trim();
                String lower = q.toLowerCase(Locale.ROOT);
                if (MULTI_MARKERS.stream().anyMatch(lower::contains)) {
                    quantityIndeterminate = true;
                } else {
                    try {
                        quantity = Integer.valueOf(q);
                    } catch (NumberFormatException e) {
                        dirtyRows.add(new DirtyRow(lineNo, "数量列非数字: " + q, line));
                        continue;
                    }
                }
            }

            SiteSynonyms.Match site = synonyms.normalize(siteText);
            if (!site.recognized()) {
                notes.add("部位未命中同义词表");
            }

            String rawText = line;
            int charStart = 0;
            annotations.add(new AiAnnotation(
                    examNo.trim(),
                    modelVersion.trim(),
                    deliveryBatch.trim(),
                    site.recognized() ? site.rawText() : siteText.trim(),
                    site.code(),
                    site.recognized(),
                    sizeValue,
                    sizeUnit == null ? null : sizeUnit.trim(),
                    quantity,
                    quantityIndeterminate,
                    rawText,
                    new Anchor(source, lineNo, charStart, rawText.length()),
                    String.join("；", notes)));
        }

        return new Delivery(source, encoding, annotations, dirtyRows, blankLines, preambleLines);
    }

    private static Map<String, Integer> mapHeader(List<String> cells) {
        Map<String, Integer> mapped = new HashMap<>();
        for (int i = 0; i < cells.size(); i++) {
            String key = cells.get(i).trim().toLowerCase(Locale.ROOT);
            String std = COLUMN_ALIASES.get(key);
            if (std != null && !mapped.containsKey(std)) {
                mapped.put(std, i);
            }
        }
        return mapped.isEmpty() ? null : mapped;
    }

    private static String cell(List<String> cells, Map<String, Integer> headerMap, String field) {
        Integer idx = headerMap.get(field);
        if (idx == null || idx >= cells.size()) {
            return null;
        }
        String v = cells.get(idx).trim();
        return v.isEmpty() ? null : v;
    }

    /** 简单但支持双引号包裹的 CSV 行拆分。 */
    static List<String> splitCsvLine(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        cur.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    cur.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                cells.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        cells.add(cur.toString());
        return cells;
    }
}
