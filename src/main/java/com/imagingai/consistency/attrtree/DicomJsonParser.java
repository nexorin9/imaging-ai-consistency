package com.imagingai.consistency.attrtree;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * DICOM JSON（PS3.18 Annex F.2）→ 同一棵属性树。
 *
 * <p>JSON 形态：每个 tag 映射到 {@code {"vr":"...","Value":[...]}}；
 * 序列型 tag（vr=SQ）的 Value 是 item 对象数组，每个 item 又是一组 tag。
 * 本解析器按 VR 归型：字符串 / 数值 / 序列；多值保留为值列表；
 * 嵌套序列保留 item 序号（列表顺序）。InlineBinary / BulkDataURI 只登记为值不解析像素。</p>
 */
public final class DicomJsonParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private DicomJsonParser() {
    }

    /** 从文件解析（UTF-8）。 */
    public static Attributes parse(Path file) throws IOException {
        return parse(Files.readAllBytes(file));
    }

    /** 从 classpath 资源解析。 */
    public static Attributes parseResource(String resource) throws IOException {
        try (InputStream in = DicomJsonParser.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("DICOM JSON 资源不存在: classpath:" + resource);
            }
            return parse(in.readAllBytes());
        }
    }

    /** 从字节解析。 */
    public static Attributes parse(byte[] bytes) throws IOException {
        JsonNode root = MAPPER.readTree(new String(bytes, StandardCharsets.UTF_8));
        return parseObject(root);
    }

    /** 从 JSON 字符串解析。 */
    public static Attributes parse(String json) throws IOException {
        return parseObject(MAPPER.readTree(json));
    }

    private static Attributes parseObject(JsonNode obj) {
        Attributes attrs = new Attributes();
        if (obj == null || !obj.isObject()) {
            return attrs;
        }
        Iterator<Map.Entry<String, JsonNode>> fields = obj.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            String tag = entry.getKey();
            JsonNode node = entry.getValue();
            if (!node.isObject()) {
                continue;
            }
            String vr = node.hasNonNull("vr") ? node.get("vr").asText() : "UN";
            JsonNode valueNode = node.get("Value");
            List<String> values = new ArrayList<>();
            List<Attributes> items = new ArrayList<>();

            if (valueNode != null && valueNode.isArray()) {
                for (JsonNode v : valueNode) {
                    if ("SQ".equals(vr)) {
                        // 序列型：每个 item 是一组 tag 的对象
                        items.add(parseObject(v));
                    } else if (v.isValueNode()) {
                        // 字符串 / 数值按 VR 归型为字符串值；InlineBinary 等也登记其文本
                        values.add(v.asText());
                    }
                }
            }
            // BulkDataURI / InlineBinary 无 Value 时只保留 VR，不解析像素
            attrs.put(tag, vr, values, items);
        }
        return attrs;
    }
}
