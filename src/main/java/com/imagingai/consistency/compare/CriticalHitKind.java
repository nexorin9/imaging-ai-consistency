package com.imagingai.consistency.compare;

/** 危急值命中的两种方式，命中原因必须写明是哪一种。 */
public enum CriticalHitKind {
    KEYWORD("关键词命中"),
    NUMERIC_THRESHOLD("数值阈值命中");

    private final String label;

    CriticalHitKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
