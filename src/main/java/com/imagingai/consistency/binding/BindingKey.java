package com.imagingai.consistency.binding;

/**
 * 三方实体绑定键与优先级表（spec.md §9）。
 *
 * <p>顺序即优先级：StudyInstanceUID &gt; AccessionNumber + 检查日期 &gt; 院内检查号 + 日期 + 科别。
 * 高优先级键在锚点侧可用时，引擎不再回落到低优先级键；精确相等才算命中，不取第一个、不做模糊硬配。</p>
 */
public enum BindingKey {
    /** PACS 检查的权威键；两侧均给出非空 StudyInstanceUID 时使用。 */
    STUDY_UID(1, "StudyInstanceUID", "PACS 权威键；两侧 StudyInstanceUID 非空且精确相等"),
    /** UID 不可用时，用 AccessionNumber + 检查日期精确匹配。 */
    ACCESSION_DATE(2, "AccessionNumber + 检查日期", "UID 缺失时，AccessionNumber 与检查日期同时精确相等"),
    /** 前两键都不可用时，用院内检查号 + 日期 + 科别精确匹配。 */
    LOCAL_EXAM(3, "院内检查号 + 日期 + 科别", "前两键均不可用，检查号、日期、科别三项精确相等");

    private final int priority;
    private final String label;
    private final String applicable;

    BindingKey(int priority, String label, String applicable) {
        this.priority = priority;
        this.label = label;
        this.applicable = applicable;
    }

    public int priority() {
        return priority;
    }

    public String label() {
        return label;
    }

    public String applicable() {
        return applicable;
    }

    /** 从权威锚点（PACS 检查）选出唯一可用的最高优先级键。 */
    public static BindingKey of(EntityRef anchor) {
        if (anchor == null) {
            return null;
        }
        if (has(anchor.studyUid())) {
            return STUDY_UID;
        }
        if (has(anchor.accessionNo()) && has(anchor.examDate())) {
            return ACCESSION_DATE;
        }
        if (has(anchor.examNo()) && has(anchor.examDate()) && has(anchor.department())) {
            return LOCAL_EXAM;
        }
        return null;
    }

    private static boolean has(String value) {
        return value != null && !value.isBlank();
    }
}
