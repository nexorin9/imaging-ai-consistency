package com.imagingai.consistency.model;

/** 单个维度（部位 / 尺寸 / 数量）的判定结果。 */
public enum DimensionVerdict {

    /** 两侧指同一对象且该维度可比且相等。 */
    CONSISTENT("一致"),

    /** 该维度可比，但两侧不等。 */
    INCONSISTENT("不一致"),

    /** 该维度不可比（某一侧没有该信息，或信息本身不可确定）。不可比维度不进不一致分子，也不进分母。 */
    NOT_COMPARABLE("不可比"),

    /** 该维度判不了，需要人工裁决（两侧指代不明等）。 */
    NEEDS_REVIEW("需人工判定");

    private final String label;

    DimensionVerdict(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
