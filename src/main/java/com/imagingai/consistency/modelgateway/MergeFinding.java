package com.imagingai.consistency.modelgateway;

/** 结构化归并结论的一条 finding：模型只回答「是否同一对象」与理由。 */
public record MergeFinding(
        String aiText,
        String reportText,
        boolean sameObject,
        String reason) {
}
