package com.imagingai.consistency.compare;

import com.imagingai.consistency.model.OverallVerdict;

/**
 * 规则 R11 的六类拒判原因码。拒判不是沉默算不出，而是明确算不了并说明为什么。
 *
 * <p>六类一律不计入不一致分子；也不静默进分母（分母口径由一致率守护统一处理）。</p>
 */
public enum RejectReason {
    AI_ANNOTATION_ABSENT("AI_ANNOTATION_ABSENT", "AI 标注缺席",
            "报告写了本次检查，但厂商标注里没有对应条目 —— 判不了，不计入不一致",
            "R11", OverallVerdict.NEEDS_REVIEW, UnresolvableCategory.FIELD_MISSING),
    REPORT_NOT_MENTIONED("REPORT_NOT_MENTIONED", "报告未提及",
            "AI 标注未被报告采纳 —— 单列，不计入不一致",
            "R8", OverallVerdict.LISTED_SEPARATELY, UnresolvableCategory.FIELD_MISSING),
    AMBIGUOUS_REFERENCE("AMBIGUOUS_REFERENCE", "两侧指代不明",
            "两侧部位指代不明（同义词表未覆盖或编码不等），需人工裁决",
            "R11", OverallVerdict.NEEDS_REVIEW, UnresolvableCategory.CLINICAL_JUDGMENT),
    TOLERANCE_NOT_CONFIGURED("TOLERANCE_NOT_CONFIGURED", "容差未配置",
            "尺寸容差未配置，不能凭经验猜阈值 —— 需先统一口径再重跑",
            "R11", OverallVerdict.NEEDS_REVIEW, UnresolvableCategory.CRITERIA_CONFLICT),
    BINDING_AMBIGUOUS("BINDING_AMBIGUOUS", "绑定不唯一",
            "同一绑定键命中多条记录，不取第一个 —— 全部候选交人工裁决",
            "R11", OverallVerdict.NEEDS_REVIEW, UnresolvableCategory.CRITERIA_CONFLICT),
    CRITICAL_VALUE_HIT("CRITICAL_VALUE_HIT", "命中危急值描述",
            "原文命中危急值表述，须先走临床处置流程，机器不给一致性结论",
            "R11", OverallVerdict.NEEDS_REVIEW, UnresolvableCategory.CLINICAL_JUDGMENT);

    private final String code;
    private final String label;
    private final String note;
    private final String ruleId;
    private final OverallVerdict overall;
    private final UnresolvableCategory category;

    RejectReason(String code, String label, String note, String ruleId,
                 OverallVerdict overall, UnresolvableCategory category) {
        this.code = code;
        this.label = label;
        this.note = note;
        this.ruleId = ruleId;
        this.overall = overall;
        this.category = category;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    public String note() {
        return note;
    }

    public String ruleId() {
        return ruleId;
    }

    public OverallVerdict overall() {
        return overall;
    }

    public UnresolvableCategory category() {
        return category;
    }

    /** 六类拒判都不产生不一致结论。 */
    public boolean countsAsInconsistency() {
        return false;
    }

    public static RejectReason fromCode(String code) {
        if (code == null) {
            return null;
        }
        for (RejectReason r : values()) {
            if (r.code.equals(code.trim())) {
                return r;
            }
        }
        return null;
    }
}
