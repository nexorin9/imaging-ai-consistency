package com.imagingai.consistency.model;

/**
 * 报告侧的一条病灶条目（部位 / 尺寸 / 数量）+ 原文锚点。
 *
 * @param examNo             院内检查号
 * @param siteText           报告中出现的部位表述片段
 * @param siteCode           归一后的解剖区域编码；未识别为 {@code null}
 * @param siteRecognized     部位是否命中部位同义词表
 * @param sizeValue          尺寸原始数值；报告中未写尺寸为 {@code null}（不以 0 代替）
 * @param sizeUnit           尺寸原始单位
 * @param quantity           病灶数量；不可确定为 {@code null}
 * @param quantityIndeterminate 数量是否不可确定（报告写「多发 / 散在」等）
 * @param rawText            报告原句片段
 * @param anchor             原文锚点（文件 + 行号 + 字符区间）
 */
public record ReportFinding(
        String examNo,
        String siteText,
        String siteCode,
        boolean siteRecognized,
        Double sizeValue,
        String sizeUnit,
        Integer quantity,
        boolean quantityIndeterminate,
        String rawText,
        Anchor anchor) {
}
