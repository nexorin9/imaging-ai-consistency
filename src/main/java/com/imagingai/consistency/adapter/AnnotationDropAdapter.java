package com.imagingai.consistency.adapter;

import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.parse.CsvAnnotationParser;
import com.imagingai.consistency.parse.JsonAnnotationParser;
import com.imagingai.consistency.parse.SiteSynonyms;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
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
import java.util.stream.Stream;

/**
 * 厂商 AI 标注清单目录投递适配器。
 *
 * <p>按 delivery_batch 递归扫描投递目录（文件名含批次号），优先 UTF-8、失败回退 GB18030，
 * 两者都失败标 ANNOTATION_BAD_ENCODING 并逐行登记；缺必需列 → ANNOTATION_MISSING_COLUMN；
 * 空行 / 数量列非数字 / 关键字段空逐行标脏行并落 reports/dirty-rows.md，不中断整批；
 * 目录为空或该批次无文件 → 显式报「该批次无标注交付」。</p>
 */
public final class AnnotationDropAdapter implements FetchAdapter<AiAnnotation> {

    private static final Map<String, String> ALIASES = aliases();
    private static final List<String> REQUIRED = List.of("examNo", "siteText", "modelVersion", "deliveryBatch");

    private final Path dropDir;
    private final SiteSynonyms synonyms;

    public AnnotationDropAdapter(Path dropDir) {
        this(dropDir, SiteSynonyms.loadDefault());
    }

    public AnnotationDropAdapter(Path dropDir, SiteSynonyms synonyms) {
        this.dropDir = dropDir;
        this.synonyms = synonyms;
    }

    public static Path fromEnv() {
        String raw = System.getenv("CF_AI_ANNOTATION_DROP_DIR");
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("缺少必需环境变量：CF_AI_ANNOTATION_DROP_DIR（不提供默认值）");
        }
        return Path.of(raw);
    }

    @Override
    public FetchResult<AiAnnotation> fetch(FetchQuery query) throws FetchException {
        Path root = query.source() != null ? query.source() : dropDir;
        String batch = query.options().get("delivery_batch");
        if (batch == null || batch.isBlank()) {
            throw new FetchException("ANNOTATION_MISSING_COLUMN", "缺少必需查询参数 delivery_batch");
        }
        if (root == null || !Files.isDirectory(root)) {
            throw new FetchException("ANNOTATION_NO_DELIVERY", "该批次无标注交付：目录不存在 " + root);
        }
        List<Path> files;
        try (Stream<Path> walk = Files.walk(root)) {
            files = walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().contains(batch))
                    .filter(p -> {
                        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                        return n.endsWith(".csv") || n.endsWith(".json");
                    })
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new FetchException("ANNOTATION_IO_ERROR", "扫描标注投递目录失败：" + e.getMessage(), e);
        }
        if (files.isEmpty()) {
            throw new FetchException("ANNOTATION_NO_DELIVERY", "该批次无标注交付：batch=" + batch + ", dir=" + root);
        }

        List<AiAnnotation> annotations = new ArrayList<>();
        List<String> dirty = new ArrayList<>();
        List<String> encodings = new ArrayList<>();
        for (Path file : files) {
            String source = root.relativize(file).toString().replace('\\', '/');
            byte[] bytes;
            try {
                bytes = Files.readAllBytes(file);
            } catch (IOException e) {
                throw new FetchException("ANNOTATION_IO_ERROR", "读取标注文件失败：" + source, e);
            }
            Encoding detected = detectEncoding(bytes);
            encodings.add(detected.name().replace('_', '-'));
            if (detected == Encoding.UNDECODABLE) {
                String[] lines = new String(bytes, StandardCharsets.ISO_8859_1)
                        .split("\r\n|\n|\r", -1);
                for (int i = 0; i < lines.length; i++) {
                    if (!lines[i].trim().isEmpty()) {
                        dirty.add(source + ":" + (i + 1) + " ANNOTATION_BAD_ENCODING 编码既非 UTF-8 也非 GB18030");
                    }
                }
                continue;
            }
            String text = detected == Encoding.UTF_8
                    ? new String(bytes, StandardCharsets.UTF_8)
                    : new String(bytes, java.nio.charset.Charset.forName("GB18030"));
            if (source.toLowerCase(Locale.ROOT).endsWith(".json")) {
                try {
                    JsonAnnotationParser.Delivery d = JsonAnnotationParser.parse(
                            source, text.getBytes(StandardCharsets.UTF_8), synonyms);
                    annotations.addAll(d.annotations());
                    d.dirtyRows().forEach(r -> dirty.add(source + ":" + r.line() + " " + r.reason() + " " + r.rawText()));
                } catch (IOException e) {
                    throw new FetchException("ANNOTATION_BAD_JSON", "JSON 清单不可解析：" + source + "，" + e.getMessage(), e);
                }
            } else {
                List<String> missingColumns = missingColumns(text);
                if (!missingColumns.isEmpty()) {
                    throw new FetchException("ANNOTATION_MISSING_COLUMN",
                            "清单缺必需列：" + String.join("、", missingColumns) + "（" + source + "）");
                }
                try {
                    CsvAnnotationParser.Delivery d = CsvAnnotationParser.parse(
                            source, text.getBytes(StandardCharsets.UTF_8), synonyms);
                    annotations.addAll(d.annotations());
                    d.dirtyRows().forEach(r -> dirty.add(source + ":" + r.line() + " " + r.reason() + " " + r.rawLine()));
                } catch (IOException e) {
                    throw new FetchException("ANNOTATION_MISSING_COLUMN",
                            "CSV 清单解析失败：" + source + "，" + e.getMessage(), e);
                }
            }
        }
        Path report = query.options().containsKey("reportDir")
                ? Path.of(query.options().get("reportDir")).resolve("dirty-rows.md")
                : root.resolve("reports/dirty-rows.md");
        writeDirtyRows(report, batch, encodings, dirty);
        return new FetchResult<>(annotations, List.of(), dirty, "annotation-drop", null);
    }

    private static List<String> missingColumns(String text) {
        String[] lines = text.split("\r\n|\n|\r", -1);
        for (String line : lines) {
            List<String> cells = splitCsvLine(line);
            Map<String, Integer> mapped = new HashMap<>();
            for (int i = 0; i < cells.size(); i++) {
                String std = ALIASES.get(cells.get(i).trim().toLowerCase(Locale.ROOT));
                if (std != null) {
                    mapped.putIfAbsent(std, i);
                }
            }
            if (mapped.containsKey("examNo") && mapped.containsKey("siteText")) {
                List<String> missing = new ArrayList<>();
                for (String field : REQUIRED) {
                    if (!mapped.containsKey(field)) {
                        missing.add(field);
                    }
                }
                return missing;
            }
        }
        return List.of("examNo", "siteText");
    }

    private static Encoding detectEncoding(byte[] bytes) {
        try {
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            decoder.decode(ByteBuffer.wrap(bytes));
            return Encoding.UTF_8;
        } catch (CharacterCodingException ignored) {
            // 回退 GB18030
        }
        try {
            CharsetDecoder decoder = java.nio.charset.Charset.forName("GB18030").newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            decoder.decode(ByteBuffer.wrap(bytes));
            return Encoding.GB18030;
        } catch (CharacterCodingException e) {
            return Encoding.UNDECODABLE;
        }
    }

    private static void writeDirtyRows(Path report, String batch, List<String> encodings, List<String> dirty) {
        try {
            Files.createDirectories(report.getParent());
            StringBuilder md = new StringBuilder();
            md.append("# 厂商标注清单脏行记录\n\n");
            md.append("- 交付批次：").append(batch).append('\n');
            md.append("- 编码探测：").append(String.join(", ", encodings)).append('\n');
            md.append("- 脏行数：").append(dirty.size()).append('\n');
            md.append("- 处置：脏行隔离，计入「不可判定」，不中断整批、不回写该行\n\n");
            if (dirty.isEmpty()) {
                md.append("本批无脏行。\n");
            } else {
                for (String row : dirty) {
                    md.append("- ").append(row).append('\n');
                }
            }
            Files.writeString(report, md.toString(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // 脏行报告落盘失败不覆盖已解析的有效标注，但异常仍由 FetchResult.dirty 携带
        }
    }

    private static List<String> splitCsvLine(String line) {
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

    private static Map<String, String> aliases() {
        Map<String, String> m = new HashMap<>();
        m.put("检查号", "examNo");
        m.put("exam_no", "examNo");
        m.put("examno", "examNo");
        m.put("study_instance_uid", "examNo");
        m.put("accession_no", "examNo");
        m.put("模型版本", "modelVersion");
        m.put("model_version", "modelVersion");
        m.put("交付批次", "deliveryBatch");
        m.put("delivery_batch", "deliveryBatch");
        m.put("批次号", "deliveryBatch");
        m.put("部位", "siteText");
        m.put("site", "siteText");
        m.put("site_text", "siteText");
        m.put("尺寸数值", "sizeValue");
        m.put("size_value", "sizeValue");
        m.put("尺寸单位", "sizeUnit");
        m.put("size_unit", "sizeUnit");
        m.put("数量", "quantity");
        m.put("quantity", "quantity");
        return Map.copyOf(m);
    }

    private enum Encoding { UTF_8, GB18030, UNDECODABLE }
}
