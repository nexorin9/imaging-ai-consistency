package com.imagingai.consistency.model;

/**
 * 厂商 AI 标注侧的一条标注（部位 / 尺寸 / 数量）+ 原文锚点 + 交付追溯字段。
 *
 * @param examNo              院内检查号（厂商侧可能给的是原始 UID，本轮竖切按检查号对齐）
 * @param modelVersion        模型版本 —— 厂商侧没有权威系统，这是唯一可追溯线索之一
 * @param deliveryBatch       交付批次号
 * @param siteText            部位表述
 * @param siteCode            归一后的解剖区域编码；未识别为 {@code null}
 * @param siteRecognized      部位是否命中部位同义词表
 * @param sizeValue           尺寸原始数值；缺为 {@code null}
 * @param sizeUnit            尺寸原始单位
 * @param quantity            病灶数量；不可确定为 {@code null}
 * @param quantityIndeterminate 数量是否不可确定（厂商写「多发」等）
 * @param rawText             标注原句片段
 * @param anchor              原文锚点（文件 + 行号 + 字符区间）
 * @param note                该行附注（缺列、脏行原因等）；无附注为空串
 */
public record AiAnnotation(
        String examNo,
        String modelVersion,
        String deliveryBatch,
        String siteText,
        String siteCode,
        boolean siteRecognized,
        Double sizeValue,
        String sizeUnit,
        Integer quantity,
        boolean quantityIndeterminate,
        String rawText,
        Anchor anchor,
        String note) {
}
