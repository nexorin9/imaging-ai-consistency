package com.imagingai.consistency.gold;

/** 金标准四分类：一致 / 不一致 / 拒判 / 需人工判定。 */
public enum GoldClass {
    CONSISTENT("一致"),
    INCONSISTENT("不一致"),
    REJECT("拒判"),
    REVIEW("需人工判定");

    private final String label;

    GoldClass(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
