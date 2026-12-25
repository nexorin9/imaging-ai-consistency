package com.imagingai.consistency.adapter;

/** 取数适配层统一检查记录：只留绑定所需占位标识，不含患者明细。 */
public record ExamRecord(
        String studyInstanceUid,
        String accessionNo,
        String examNo,
        String modality,
        String studyDate,
        String sourceBatch) {
}
