package com.imagingai.consistency.model;

import java.util.List;

/**
 * 一条对拍结论 —— 产品真正交付的东西。
 *
 * <p>每条结论都必须能回答四个问题：判成什么（overall）、凭什么判（ruleIds + 依据原句）、
 * 从哪一句话判的（锚点）、这个结论是不是草稿（须人工确认后才进台账，规则 R9）。</p>
 */
public record Verdict(
        String verdictId,
        String batchId,
        String examNo,
        String modelVersion,
        String deliveryBatch,
        OverallVerdict overall,
        DimensionVerdict site,
        DimensionVerdict size,
        DimensionVerdict quantity,
        Double sizeDiffMm,
        Double sizeToleranceMm,
        List<String> ruleIds,
        String reasonCode,
        String note,
        String reportEvidence,
        String reportSource,
        Integer reportLine,
        String aiEvidence,
        String aiSource,
        Integer aiLine) {
}
