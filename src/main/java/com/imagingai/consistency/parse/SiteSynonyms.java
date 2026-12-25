package com.imagingai.consistency.parse;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 部位同义词表 —— 报告写「右下肺」、AI 写「右肺下叶」，指的是同一个解剖位置。
 *
 * <p>归一是确定性的：命中词表 → 归一到解剖区域编码；未命中 → 归一到「未识别」，
 * 由上层判「需人工判定」，不产生伪一致结论。词表缺失时显式报错，不静默用空表。</p>
 */
public final class SiteSynonyms {

    /** 词表在 classpath 中的位置。 */
    public static final String RESOURCE = "/anatomy/site-synonyms.csv";

    /** 词表的一行：原始表述 / 侧别 / 部位 / 解剖编码 / 来源。 */
    public record Entry(String rawText, String side, String region, String code, String source) {
    }

    /** 归一结果。未命中时 {@code code} 为 {@code null}。 */
    public record Match(boolean recognized, String rawText, String side, String region, String code) {
    }

    private final Map<String, Entry> byRawText;
    private final List<Entry> byLengthDesc;

    private SiteSynonyms(Map<String, Entry> byRawText) {
        this.byRawText = byRawText;
        this.byLengthDesc = new ArrayList<>(byRawText.values());
        this.byLengthDesc.sort(Comparator.comparingInt((Entry e) -> e.rawText().length()).reversed());
    }

    /**
     * 从 classpath 装载部位同义词表。
     *
     * @throws IllegalStateException 词表缺失时显式报错（不静默降级为空表）
     */
    public static SiteSynonyms loadDefault() {
        try (InputStream in = SiteSynonyms.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("部位同义词表缺失: classpath:" + RESOURCE + " 未找到");
            }
            return load(in);
        } catch (IOException e) {
            throw new IllegalStateException("部位同义词表读取失败: " + e.getMessage(), e);
        }
    }

    /** 从输入流装载（UTF-8，带表头）。 */
    public static SiteSynonyms load(InputStream in) throws IOException {
        Map<String, Entry> map = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String header = reader.readLine();
            if (header == null) {
                throw new IllegalStateException("部位同义词表为空");
            }
            String line;
            int lineNo = 1;
            while ((line = reader.readLine()) != null) {
                lineNo++;
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                List<String> cells = splitCsvLine(trimmed);
                if (cells.size() < 4) {
                    throw new IllegalStateException("部位同义词表第 " + lineNo + " 行列数不足: " + trimmed);
                }
                Entry entry = new Entry(cells.get(0).trim(), cells.get(1).trim(), cells.get(2).trim(),
                        cells.get(3).trim(), cells.size() > 4 ? cells.get(4).trim() : "");
                map.put(entry.rawText(), entry);
            }
        }
        return new SiteSynonyms(map);
    }

    /**
     * 在一段文本里找部位表述。最长表述优先，避免「右下肺野」被「右下肺」抢先命中。
     */
    public Match normalize(String text) {
        if (text == null) {
            return new Match(false, null, null, null, null);
        }
        String trimmed = text.trim();
        for (Entry entry : byLengthDesc) {
            if (trimmed.contains(entry.rawText())) {
                return new Match(true, entry.rawText(), entry.side(), entry.region(), entry.code());
            }
        }
        return new Match(false, trimmed, null, null, null);
    }

    /** 词表条数。 */
    public int size() {
        return byRawText.size();
    }

    /**
     * 整串精确命中词表时返回解剖编码；不做子串扫描或语义归并。
     * 供基线对比用：基线只做「词表精确匹配」，本产品才做最长表述归一化与人工判定分流。
     */
    public String exactCode(String text) {
        if (text == null) {
            return null;
        }
        Entry entry = byRawText.get(text.trim());
        return entry == null ? null : entry.code();
    }

    /** 按解剖编码取侧别（右 / 左 / 双）；未命中返回 null。 */
    public String sideOfCode(String code) {
        if (code == null) {
            return null;
        }
        for (Entry e : byRawText.values()) {
            if (code.equals(e.code())) {
                return e.side();
            }
        }
        return null;
    }

    /**
     * 两侧归一结果是否指同一部位（规则 R5 的确定性基线）：
     * 两侧都命中 + 解剖编码相等 + 侧别相容（同为单侧同侧，或含「双」）才算同一部位。
     * 侧别相反（左 vs 右）即使部位名相同也不是同一位置，判「需人工判定」而非伪一致。
     */
    public boolean sameSite(Match a, Match b) {
        if (a == null || b == null || !a.recognized() || !b.recognized()) {
            return false;
        }
        if (a.code() == null || !a.code().equals(b.code())) {
            return false;
        }
        // 侧别取 Match 自身携带的 side（归一时就确定），不从 code 反查 ——
        // 反查会在「左右被误配成同一码」的坏词表上取到同一侧别，失去防御意义。
        String sa = a.side();
        String sb = b.side();
        if (sa == null || sb == null) {
            return false;
        }
        if ("双".equals(sa) || "双".equals(sb)) {
            return true;
        }
        return sa.equals(sb);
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
}
