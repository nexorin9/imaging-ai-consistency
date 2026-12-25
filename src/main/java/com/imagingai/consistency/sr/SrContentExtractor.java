package com.imagingai.consistency.sr;

import com.imagingai.consistency.attrtree.AttributeSelector;
import com.imagingai.consistency.attrtree.Attributes;
import com.imagingai.consistency.attrtree.FetchLog;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * SR 内容序列提取 —— 从同一棵属性树上按属性路径取「部位 / 尺寸 / 数量」三类 finding 原料。
 *
 * <p>路径（spec.md §2.1）：0040A040 ContentSequence → 0040A043 ConceptNameCodeSequence
 * （00081140 CodeValue / 00081190 URValue）→ 0040A160 TextValue；
 * 测量值走 0040A30A → 0040A30B NumericValue + 0040A30C/0040A300 MeasurementUnitsCodeSequence。</p>
 *
 * <p>概念码命中映射表（concept-slots.csv）→ 直接归一到槽；未命中 → 按 TextValue 关键词回退匹配，
 * 回退命中与落空分别计数进摘要（不静默丢弃）。</p>
 */
public final class SrContentExtractor {

    /** 提取出的一条内容项。 */
    public record ExtractedItem(String slot, String text, String conceptCode,
                                Double numericValue, String unit, boolean fallbackHit) {
    }

    /** 提取摘要：各计数。 */
    public record Summary(int totalItems, int conceptHits, int fallbackHits,
                          int fallbackMisses, int measurementItems) {
        public String line() {
            return "SR_EXTRACT items=" + totalItems + " concept_hits=" + conceptHits
                    + " fallback_hits=" + fallbackHits + " fallback_misses=" + fallbackMisses
                    + " measurements=" + measurementItems;
        }
    }

    private final Map<String, String> conceptSlots;
    private final FetchLog fetchLog;

    public SrContentExtractor() {
        this(loadConceptSlots(), new FetchLog());
    }

    public SrContentExtractor(Map<String, String> conceptSlots, FetchLog fetchLog) {
        this.conceptSlots = Map.copyOf(conceptSlots);
        this.fetchLog = fetchLog;
    }

    public FetchLog fetchLog() {
        return fetchLog;
    }

    /** 从属性树提取 SR 内容序列。 */
    public List<ExtractedItem> extract(Attributes attrs) {
        List<ExtractedItem> out = new ArrayList<>();
        int conceptHits = 0;
        int fallbackHits = 0;
        int fallbackMisses = 0;
        int measurements = 0;

        for (Attributes item : attrs.items("0040A040")) {
            // 概念码：0040A043 → 00081140 CodeValue（本树用 00081140 承载 SNOMED 码）
            String conceptCode = null;
            for (Attributes name : item.items("0040A043")) {
                conceptCode = firstNonBlank(name.strings("00081140"));
                if (conceptCode == null) {
                    conceptCode = firstNonBlank(name.strings("00081190")); // URValue 兜底
                }
                if (conceptCode != null) {
                    break;
                }
            }

            // 文本内容：0040A160 TextValue
            String text = firstNonBlank(item.strings("0040A160"));

            // 槽判定
            String slot = conceptCode == null ? null : conceptSlots.get(conceptCode);
            boolean fallbackHit = false;
            if (slot != null) {
                conceptHits++;
            } else if (text != null) {
                String guessed = guessSlotByText(text);
                if (guessed != null) {
                    slot = guessed;
                    fallbackHit = true;
                    fallbackHits++;
                } else {
                    fallbackMisses++;
                }
            } else {
                fallbackMisses++;
            }

            // 测量值：0040A30A → 0040A30B NumericValue + 0040A300/0040A30C 单位码
            Double numeric = null;
            String unit = null;
            for (Attributes m : item.items("0040A30A")) {
                String numStr = firstNonBlank(m.strings("0040A30B"));
                if (numStr != null) {
                    try {
                        numeric = Double.valueOf(numStr);
                    } catch (NumberFormatException e) {
                        fetchLog.miss("0040A30B", FetchLog.TYPE_MISMATCH, "非数值: " + numStr);
                    }
                }
                // 单位是嵌套序列（MeasurementUnitsCodeSequence）：0040A300 / 0040A30C 的
                // 第一个 item 里取 00081140 CodeValue，而不是当标量直接取。
                unit = firstUnitCode(m, "0040A300");
                if (unit == null) {
                    unit = firstUnitCode(m, "0040A30C");
                }
                measurements++;
            }

            if (text != null || numeric != null) {
                out.add(new ExtractedItem(slot, text, conceptCode, numeric, unit, fallbackHit));
            }
        }
        lastSummary = new Summary(attrs.items("0040A040").size(), conceptHits,
                fallbackHits, fallbackMisses, measurements);
        return out;
    }

    private Summary lastSummary = new Summary(0, 0, 0, 0, 0);

    public Summary summary() {
        return lastSummary;
    }

    /** 概念码未命中时按 TextValue 关键词回退槽判定。 */
    static String guessSlotByText(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        if (t.contains("mm") || t.contains("cm") || t.contains("毫米") || t.contains("厘米")
                || t.matches(".*\\d+(\\.\\d+)?\\s*(mm|cm|毫米|厘米).*")) {
            return "尺寸";
        }
        if (t.contains("个") || t.contains("枚") || t.contains("多发") || t.contains("散在")) {
            return "数量";
        }
        if (t.contains("肺") || t.contains("叶") || t.contains("段") || t.contains("野")) {
            return "部位";
        }
        return null;
    }

    private static String firstNonBlank(List<String> values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }

    /** 从单位码序列（SQ）的第一个 item 里取 00081140 CodeValue。 */
    private static String firstUnitCode(Attributes m, String seqTag) {
        for (Attributes unitItem : m.items(seqTag)) {
            String code = firstNonBlank(unitItem.strings("00081140"));
            if (code != null) {
                return code;
            }
        }
        return null;
    }

    /** 从 classpath 装载概念码→槽映射表。 */
    static Map<String, String> loadConceptSlots() {
        Map<String, String> map = new LinkedHashMap<>();
        String resource = "/anatomy/concept-slots.csv";
        try (InputStream in = SrContentExtractor.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("概念码槽映射表缺失: classpath:" + resource);
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            reader.readLine(); // 表头
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] cells = line.split(",", -1);
                if (cells.length >= 2) {
                    map.put(cells[0].trim(), cells[1].trim());
                }
            }
            return new HashMap<>(map);
        } catch (IOException e) {
            throw new IllegalStateException("概念码槽映射表读取失败: " + e.getMessage(), e);
        }
    }
}
