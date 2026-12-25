package com.imagingai.consistency.attrtree;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 属性路径选择器 —— 按 tag 与 item 路径从同一棵属性树取值，取不到返回默认值而不是崩。
 *
 * <p>源产品机制对照（spec.md §12）：dcm4che AttributeSelector 的
 * {@code selectStringValue(attrs, valueIndex, defVal)} / {@code getNestedDataset(itemPointers)} /
 * {@code valueOf(String)}（XPath 风格反解）。本类按该语义自实现：
 * 缺路径 / 多值序号越界 / item 序号越界 / 类型不符四态都返回 defVal，<b>并在 FetchLog 登记原因码</b>，
 * 不抛异常中断整批。</p>
 */
public final class AttributeSelector {

    /** 一个 item 指针：序列 tag + item 序号（0 基）。 */
    public record ItemPointer(String sequenceTag, int itemIndex) {
    }

    /** 选择器：目标 tag + item 路径。 */
    private final String tag;
    private final List<ItemPointer> itemPointers;
    private final FetchLog log;

    public AttributeSelector(String tag, List<ItemPointer> itemPointers, FetchLog log) {
        this.tag = Attributes.normalizeTag(tag);
        this.itemPointers = List.copyOf(itemPointers);
        this.log = log == null ? new FetchLog() : log;
    }

    public AttributeSelector(String tag, FetchLog log) {
        this(tag, List.of(), log);
    }

    public String tag() {
        return tag;
    }

    public List<ItemPointer> itemPointers() {
        return itemPointers;
    }

    public FetchLog log() {
        return log;
    }

    /** 按 item 指针序列下钻到嵌套数据集；任一层缺 tag / item 越界返回 null。 */
    public Attributes getNestedDataset(Attributes attrs) {
        Attributes cur = attrs;
        for (ItemPointer ip : itemPointers) {
            if (cur == null) {
                return null;
            }
            List<Attributes> items = cur.items(ip.sequenceTag());
            if (items.isEmpty()) {
                log.miss(path(), FetchLog.PATH_MISSING, "缺序列 tag " + ip.sequenceTag());
                return null;
            }
            if (ip.itemIndex() < 0 || ip.itemIndex() >= items.size()) {
                log.miss(path(), FetchLog.ITEM_OUT_OF_RANGE,
                        "item 序号 " + ip.itemIndex() + " 越界（含 " + items.size() + " 项）");
                return null;
            }
            cur = items.get(ip.itemIndex());
        }
        return cur;
    }

    /**
     * 按 tag 取值；多值时取 valueIndex 指定序号。
     *
     * @return 取到的字符串；缺路径 / 越界 / 类型不符一律返回 defVal，并登记原因码
     */
    public String selectStringValue(Attributes attrs, int valueIndex, String defVal) {
        Attributes target = getNestedDataset(attrs);
        if (target == null) {
            return defVal;
        }
        Attributes.Element element = target.element(tag);
        if (element == null || element.values().isEmpty()) {
            log.miss(path(), FetchLog.PATH_MISSING, "缺 tag " + tag);
            return defVal;
        }
        if (valueIndex < 0 || valueIndex >= element.values().size()) {
            log.miss(path(), FetchLog.INDEX_OUT_OF_RANGE,
                    "值序号 " + valueIndex + " 越界（含 " + element.values().size() + " 值）");
            return defVal;
        }
        // 数值型 VR 若请求字符串路径仍可返回值文本；类型不符由 selectDoubleValue 判定
        return element.values().get(valueIndex);
    }

    /**
     * 数值路径：要求 VR 为数值型（DS/IS/FL/FD/SL/UL 等），否则登记类型不符并返回 defVal。
     */
    public Double selectDoubleValue(Attributes attrs, int valueIndex, Double defVal) {
        Attributes target = getNestedDataset(attrs);
        if (target == null) {
            return defVal;
        }
        Attributes.Element element = target.element(tag);
        if (element == null || element.values().isEmpty()) {
            log.miss(path(), FetchLog.PATH_MISSING, "缺 tag " + tag);
            return defVal;
        }
        if (!NUMERIC_VRS.contains(element.vr().toUpperCase(Locale.ROOT))) {
            log.miss(path(), FetchLog.TYPE_MISMATCH,
                    "数值路径 " + tag + " 的 VR 是 " + element.vr() + "（非数值型）");
            return defVal;
        }
        if (valueIndex < 0 || valueIndex >= element.values().size()) {
            log.miss(path(), FetchLog.INDEX_OUT_OF_RANGE, "值序号 " + valueIndex + " 越界");
            return defVal;
        }
        try {
            return Double.valueOf(element.values().get(valueIndex));
        } catch (NumberFormatException e) {
            log.miss(path(), FetchLog.TYPE_MISMATCH, "值非数值: " + element.values().get(valueIndex));
            return defVal;
        }
    }

    private static final List<String> NUMERIC_VRS = List.of("DS", "IS", "FL", "FD", "SL", "UL", "SS", "US");

    /** XPath 风格路径串：DicomAttribute[@tag="..."]/Item[@number="n"]/... */
    public String path() {
        StringBuilder sb = new StringBuilder();
        for (ItemPointer ip : itemPointers) {
            sb.append("DicomAttribute[@tag=\"").append(ip.sequenceTag()).append("\"]/Item");
            if (ip.itemIndex() >= 0) {
                sb.append("[@number=\"").append(ip.itemIndex() + 1).append("\"]");
            }
            sb.append('/');
        }
        sb.append("DicomAttribute[@tag=\"").append(tag).append("\"]");
        return sb.toString();
    }

    private static final Pattern TAG_PATTERN = Pattern.compile("@tag=\"([0-9A-Fa-f]{8})\"");
    private static final Pattern NUMBER_PATTERN = Pattern.compile("@number=\"(\\d+)\"");

    /**
     * XPath 风格路径反解（对齐源 valueOf(String)）。
     * 支持：{@code 0020000D}（简写单个 tag）与
     * {@code DicomAttribute[@tag="0040A040"]/Item[@number="1"]/DicomAttribute[@tag="0040A160"]}。
     */
    public static AttributeSelector valueOf(String spec, FetchLog log) {
        if (spec == null || spec.isBlank()) {
            throw new IllegalArgumentException("属性路径为空");
        }
        String s = spec.trim();
        if (!s.contains("DicomAttribute")) {
            // 简写：单个 8 位十六进制 tag
            return new AttributeSelector(Attributes.normalizeTag(s), List.of(), log);
        }
        Matcher tagMatcher = TAG_PATTERN.matcher(s);
        List<String> tags = new ArrayList<>();
        while (tagMatcher.find()) {
            tags.add(tagMatcher.group(1));
        }
        if (tags.isEmpty()) {
            throw new IllegalArgumentException("属性路径缺 @tag: " + spec);
        }
        String targetTag = tags.get(tags.size() - 1);
        List<ItemPointer> pointers = new ArrayList<>();
        // 路径形如 tag0/Item[n]/tag1/Item[n]/.../targetTag：除最后一个 tag 外，
        // 每个 tag 与其后的 Item 序号组成一个 item 指针；无 Item 的 tag 默认序号 0。
        Matcher numMatcher = NUMBER_PATTERN.matcher(s);
        List<Integer> numbers = new ArrayList<>();
        while (numMatcher.find()) {
            numbers.add(Integer.valueOf(numMatcher.group(1)) - 1); // XPath number 是 1 基
        }
        for (int i = 0; i < tags.size() - 1; i++) {
            int idx = i < numbers.size() ? numbers.get(i) : 0;
            pointers.add(new ItemPointer(Attributes.normalizeTag(tags.get(i)), idx));
        }
        return new AttributeSelector(targetTag, pointers, log);
    }

    /** valueOf 便捷重载（无日志）。 */
    public static AttributeSelector valueOf(String spec) {
        return valueOf(spec, new FetchLog());
    }
}
