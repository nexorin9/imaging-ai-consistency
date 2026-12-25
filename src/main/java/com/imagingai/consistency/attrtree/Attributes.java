package com.imagingai.consistency.attrtree;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 同一棵 DICOM 属性树 —— 产品内所有来源（QIDO-RS 的 DICOM JSON、WADO-RS 取回的 SR）
 * 都落到这棵树上，后续按属性路径取「部位 / 尺寸 / 数量」三类字段。
 *
 * <p>源产品机制对照（见 spec.md §12）：dcm4che 的 {@code Attributes} 是统一操作对象，
 * 本类按该语义自实现：tag → (VR, 值列表 或 嵌套 item 列表)。</p>
 *
 * <p>关键契约（对齐源产品 AttributeSelector 的「取不到返回默认值而不是抛错」语义）：
 * 缺 tag 一律返回空集 / null，<b>不抛异常、不返回 null 集合</b>，不中断整批。</p>
 */
public final class Attributes {

    /** 一个 tag 的值对象：VR + 字符串值列表 + 嵌套 item 列表（仅 SQ 用）。 */
    public record Element(String tag, String vr, List<String> values, List<Attributes> items) {
        public Element {
            values = values == null ? List.of() : List.copyOf(values);
            items = items == null ? List.of() : List.copyOf(items);
        }

        public boolean isSequence() {
            return "SQ".equals(vr);
        }

        /** 单值（取第 0 个）；无值返回 null。 */
        public String first() {
            return values.isEmpty() ? null : values.get(0);
        }
    }

    private final Map<String, Element> byTag;

    public Attributes() {
        this.byTag = new LinkedHashMap<>();
    }

    /** 放入一个元素（同 tag 覆盖，保持插入顺序便于稳定遍历）。 */
    public void put(String tag, String vr, List<String> values, List<Attributes> items) {
        byTag.put(normalizeTag(tag), new Element(normalizeTag(tag), vr, values, items));
    }

    /** 放入一个标量值元素。 */
    public void putString(String tag, String vr, String value) {
        put(tag, vr, value == null ? List.of() : List.of(value), null);
    }

    /** 精确取一个 tag；缺 tag 返回 null（不抛错）。 */
    public Element element(String tag) {
        return byTag.get(normalizeTag(tag));
    }

    /** 取一个 tag 的字符串值列表；缺 tag 返回空集（不是 null）。 */
    public List<String> strings(String tag) {
        Element e = element(tag);
        return e == null ? List.of() : e.values();
    }

    /** 取一个 tag 的首个字符串值；缺 tag 或无值返回 null。 */
    public String string(String tag) {
        Element e = element(tag);
        return e == null ? null : e.first();
    }

    /** 取一个 tag 的 VR；缺 tag 返回 null。 */
    public String vr(String tag) {
        Element e = element(tag);
        return e == null ? null : e.vr();
    }

    /** 取序列 tag 的嵌套 item；缺 tag 或非序列返回空集（不是 null）。 */
    public List<Attributes> items(String tag) {
        Element e = element(tag);
        return e == null ? List.of() : e.items();
    }

    /** 是否含该 tag。 */
    public boolean contains(String tag) {
        return byTag.containsKey(normalizeTag(tag));
    }

    /** tag 个数。 */
    public int size() {
        return byTag.size();
    }

    /** 只读遍历全部元素（按插入顺序）。 */
    public List<Element> elements() {
        return Collections.unmodifiableList(new ArrayList<>(byTag.values()));
    }

    /** 只读遍历全部 tag。 */
    public List<String> tags() {
        return Collections.unmodifiableList(new ArrayList<>(byTag.keySet()));
    }

    /** 递归下钻：按 tag 路径（如 0040A040 → 0040A043）取最后一个 tag 的元素；任一层缺则返回 null。 */
    public Element nested(String... path) {
        Attributes cur = this;
        for (int i = 0; i < path.length - 1; i++) {
            List<Attributes> items = cur.items(path[i]);
            if (items.isEmpty()) {
                return null;
            }
            cur = items.get(0);
        }
        return path.length == 0 ? null : cur.element(path[path.length - 1]);
    }

    /** DICOM tag 统一为 8 位大写十六进制（允许输入带 0x 前缀或小写）。 */
    static String normalizeTag(String tag) {
        if (tag == null) {
            return "";
        }
        String t = tag.trim();
        if (t.startsWith("0x") || t.startsWith("0X")) {
            t = t.substring(2);
        }
        return t.toUpperCase(java.util.Locale.ROOT);
    }
}
