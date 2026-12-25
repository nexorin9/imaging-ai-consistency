package com.imagingai.consistency.model;

/** 一条对拍结论的整体判定。 */
public enum OverallVerdict {

    /** 可比维度全部一致。 */
    CONSISTENT("一致"),

    /** 部分维度一致、部分维度不一致。 */
    PARTIAL("部分一致"),

    /** 可比维度全部不一致。 */
    INCONSISTENT("不一致"),

    /** 判不了：需要人工裁决（AI 标注缺席、两侧指代不明等）。 */
    NEEDS_REVIEW("需人工判定"),

    /** 单列：AI 标注未被报告采纳，不计入不一致（规则 R8）。 */
    LISTED_SEPARATELY("单列-报告未提及"),

    /** 拒判：输入本身就不可用（脏行、缺列不可补等），不参与对拍（规则 R11）。 */
    REJECTED("拒判");

    private final String label;

    OverallVerdict(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 是否进入「对拍结论」主产物（一致 / 部分一致 / 不一致）。 */
    public boolean isComparable() {
        return this == CONSISTENT || this == PARTIAL || this == INCONSISTENT;
    }
}
