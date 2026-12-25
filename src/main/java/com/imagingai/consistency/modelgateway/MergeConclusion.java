package com.imagingai.consistency.modelgateway;

/** 落库的归并结论：键 + 结论 + 模型名 + prompt_hash + 生成时间。 */
public record MergeConclusion(
        String cacheKey,
        String canonicalSite,
        String reason,
        String modelName,
        String promptHash,
        String generatedAt) {
}
