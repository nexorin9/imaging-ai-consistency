package com.imagingai.consistency.compare;

/**
 * 「判不了」清单的三类口径：在评估表单列，不混入一致率。
 */
public enum UnresolvableCategory {
    /** 口径冲突：容差未配置、绑定不唯一等，必须先统一口径再重跑。 */
    CRITERIA_CONFLICT("口径冲突"),
    /** 字段缺失：一侧数据缺席，不能补 0、不能硬配。 */
    FIELD_MISSING("字段缺失"),
    /** 需临床判断：指代不明或命中危急值，必须由人裁决。 */
    CLINICAL_JUDGMENT("需临床判断");

    private final String label;

    UnresolvableCategory(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
