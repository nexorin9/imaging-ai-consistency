package com.imagingai.consistency.parse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.model.Anchor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 厂商 AI 标注清单（JSON）解析 —— 厂商交付清单的第二种形态。
 *
 * <p>结构：{@code {"model_version": ..., "delivery_batch": ..., "annotations": [ ... ]}}，
 * 每条标注给 {@code exam_no / site_text / size_value / size_unit / quantity}。
 * 顶层也可以直接是一个标注数组。与 CSV 交付形态产出同一套内部结构。</p>
 */
public final class JsonAnnotationParser {

    /** 脏行（该条不可用，不参与对拍）。 */
    public record DirtyRow(int line, String reason, String rawText) {
    }

    /** 一次交付解析的结果。 */
    public record Delivery(
            String source,
            String encoding,
            List<AiAnnotation> annotations,
            List<DirtyRow> dirtyRows) {
    }

    private JsonAnnotationParser() {
    }

    /** 解析一份 JSON 交付清单。 */
    public static Delivery parse(Path file) throws IOException {
        return parse(file, SiteSynonyms.loadDefault());
    }

    /** 解析一份 JSON 交付清单（显式传入部位同义词表）。 */
    public static Delivery parse(Path file, SiteSynonyms synonyms) throws IOException {
        return parse(file.getFileName().toString(), Files.readAllBytes(file), synonyms);
    }

    /** 解析一份 JSON 交付清单（显式传入部位同义词表）。 */
    public static Delivery parse(String source, byte[] bytes, SiteSynonyms synonyms) throws IOException {
        String text = new String(bytes, StandardCharsets.UTF_8);
        JsonNode root = new ObjectMapper().readTree(text);

        JsonNode array = root.isArray() ? root : root.path("annotations");
        if (!array.isArray()) {
            throw new IOException("厂商标注清单 JSON 结构无法识别（应为数组或含 annotations 数组）: " + source);
        }

        String topModel = text(root, "model_version");
        String topBatch = text(root, "delivery_batch");

        List<AiAnnotation> annotations = new ArrayList<>();
        List<DirtyRow> dirtyRows = new ArrayList<>();

        int index = 0;
        for (JsonNode node : array) {
            int lineNo = index + 1;
            index++;
            String examNo = firstText(node, "exam_no", "study_instance_uid", "accession_no");
            String modelVersion = firstText(node, "model_version");
            String deliveryBatch = firstText(node, "delivery_batch");
            String siteText = firstText(node, "site_text", "site");
            String sizeUnit = firstText(node, "size_unit", "unit");

            if (examNo == null || examNo.isBlank()) {
                dirtyRows.add(new DirtyRow(lineNo, "缺检查号", node.toString()));
                continue;
            }
            if (modelVersion == null || modelVersion.isBlank()) {
                modelVersion = topModel;
            }
            if (deliveryBatch == null || deliveryBatch.isBlank()) {
                deliveryBatch = topBatch;
            }
            if (modelVersion == null || modelVersion.isBlank()) {
                dirtyRows.add(new DirtyRow(lineNo, "缺模型版本（厂商侧唯一可追溯线索）", node.toString()));
                continue;
            }
            if (deliveryBatch == null || deliveryBatch.isBlank()) {
                dirtyRows.add(new DirtyRow(lineNo, "缺交付批次（厂商侧唯一可追溯线索）", node.toString()));
                continue;
            }
            if (siteText == null || siteText.isBlank()) {
                dirtyRows.add(new DirtyRow(lineNo, "缺部位", node.toString()));
                continue;
            }

            Double sizeValue = null;
            JsonNode sizeNode = node.path("size_value");
            if (sizeNode.isNumber()) {
                sizeValue = sizeNode.asDouble();
            } else if (sizeNode.isTextual() && !sizeNode.asText().isBlank()) {
                try {
                    sizeValue = Double.valueOf(sizeNode.asText().trim());
                } catch (NumberFormatException e) {
                    dirtyRows.add(new DirtyRow(lineNo, "尺寸数值非数字: " + sizeNode.asText(), node.toString()));
                    continue;
                }
            }

            Integer quantity = null;
            boolean quantityIndeterminate = false;
            JsonNode qtyNode = node.path("quantity");
            if (qtyNode.isNumber()) {
                quantity = qtyNode.asInt();
            } else if (qtyNode.isTextual()) {
                String q = qtyNode.asText().trim();
                if (q.isEmpty()) {
                    quantityIndeterminate = true;
                } else if (isMultiMarker(q)) {
                    quantityIndeterminate = true;
                } else {
                    try {
                        quantity = Integer.valueOf(q);
                    } catch (NumberFormatException e) {
                        dirtyRows.add(new DirtyRow(lineNo, "数量列非数字: " + q, node.toString()));
                        continue;
                    }
                }
            } else {
                quantityIndeterminate = true;
            }

            SiteSynonyms.Match site = synonyms.normalize(siteText);
            String note = site.recognized() ? "" : "部位未命中同义词表";
            String raw = node.toString();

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
                    raw,
                    new Anchor(source, lineNo, 0, raw.length()),
                    note));
        }

        return new Delivery(source, "UTF-8", annotations, dirtyRows);
    }

    private static boolean isMultiMarker(String q) {
        String lower = q.toLowerCase(Locale.ROOT);
        return List.of("多发", "散在", "多个", "数个", "多枚").stream().anyMatch(lower::contains);
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() ? null : v.asText();
    }

    private static String firstText(JsonNode node, String... fields) {
        for (String f : fields) {
            JsonNode v = node.path(f);
            if (!v.isMissingNode() && !v.isNull() && !v.asText().isBlank()) {
                return v.asText();
            }
        }
        return null;
    }
}
