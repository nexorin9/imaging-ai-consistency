package com.imagingai.consistency.adapter;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 逐字段差异报告器：任一字段不等输出「路径 / 期望值 / 实际值」，定位到具体索引与字段名。 */
public final class ConformanceDiff {

    private ConformanceDiff() {
    }

    /** 比较两个 record 列表的业务字段（忽略锚点 / 附注等非交付字段）。 */
    public static List<String> compare(String label, List<?> expected, List<?> actual, String... ignore) {
        Set<String> skipped = new HashSet<>(List.of(ignore));
        List<String> differences = new ArrayList<>();
        int size = Math.max(expected.size(), actual.size());
        for (int i = 0; i < size; i++) {
            Object exp = i < expected.size() ? expected.get(i) : null;
            Object act = i < actual.size() ? actual.get(i) : null;
            if (exp == null || act == null) {
                differences.add(label + "[" + i + "]: 期望=" + desc(exp) + " 实际=" + desc(act));
                continue;
            }
            if (!exp.getClass().equals(act.getClass())) {
                differences.add(label + "[" + i + "]: 类型不等 期望=" + exp.getClass().getSimpleName()
                        + " 实际=" + act.getClass().getSimpleName());
                continue;
            }
            for (RecordComponent component : exp.getClass().getRecordComponents()) {
                String name = component.getName();
                if (skipped.contains(name)) {
                    continue;
                }
                try {
                    Object ev = component.getAccessor().invoke(exp);
                    Object av = component.getAccessor().invoke(act);
                    if (ev == null ? av != null : !ev.equals(av)) {
                        differences.add(label + "[" + i + "]." + name + ": 期望=" + desc(ev)
                                + " 实际=" + desc(av));
                    }
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("字段读取失败：" + label + "." + name, e);
                }
            }
        }
        return differences;
    }

    private static String desc(Object value) {
        return value == null ? "null" : value.toString();
    }
}
