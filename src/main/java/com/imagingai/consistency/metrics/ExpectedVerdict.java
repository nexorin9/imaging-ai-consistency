package com.imagingai.consistency.metrics;

/** 金标准期望标签，用于混淆矩阵；拒判/需人工判定单独计数，不进二分类。 */
public enum ExpectedVerdict {
    CONSISTENT("一致"),
    INCONSISTENT("不一致"),
    REJECT("拒判/需人工判定");

    private final String label;

    ExpectedVerdict(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
