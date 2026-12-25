package com.imagingai.consistency.compare;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 危急值阈值配置装载器。默认文件只有表头与说明，不内置任何医学阈值。
 */
public final class CriticalValueRules {

    public static final String RESOURCE = "/clinical/critical-value-rules.csv";

    private CriticalValueRules() {
    }

    public static List<CriticalValueRule> loadDefault() {
        try (InputStream in = CriticalValueRules.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("危急值阈值配置缺失: classpath:" + RESOURCE);
            }
            return parse(in);
        } catch (IOException e) {
            throw new IllegalStateException("危急值阈值配置读取失败: " + e.getMessage(), e);
        }
    }

    public static List<CriticalValueRule> parse(InputStream in) throws IOException {
        List<CriticalValueRule> rules = new ArrayList<>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        boolean headerSeen = false;
        while ((line = reader.readLine()) != null) {
            String trimmed = line.replace("\uFEFF", "").trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (!headerSeen || trimmed.startsWith("metric,")) {
                headerSeen = true;
                continue;
            }
            String[] cells = trimmed.split(",", -1);
            if (cells.length < 5) {
                throw new IllegalStateException("危急值阈值配置行列数不足: " + trimmed);
            }
            try {
                rules.add(new CriticalValueRule(cells[0].trim(), cells[1].trim(),
                        Double.parseDouble(cells[2].trim()), Double.parseDouble(cells[3].trim()),
                        cells[4].trim()));
            } catch (NumberFormatException e) {
                throw new IllegalStateException("危急值阈值配置数值非法: " + trimmed, e);
            }
        }
        return List.copyOf(rules);
    }
}
