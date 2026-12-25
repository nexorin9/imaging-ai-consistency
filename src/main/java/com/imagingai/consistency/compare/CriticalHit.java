package com.imagingai.consistency.compare;

/** 一次危急值命中：方式 + 规则/关键词 + 原文证据 + 可复述原因。 */
public record CriticalHit(
        CriticalHitKind kind,
        String rule,
        String evidence,
        String reason) {

    /** 固定提示文案：只提示流程，不给诊断、不给处置建议、不代发。 */
    public static final String PROMPT = "须走院内危急值报告流程";

    public String display() {
        return kind.label() + "：" + rule + "（" + reason + "）";
    }
}
