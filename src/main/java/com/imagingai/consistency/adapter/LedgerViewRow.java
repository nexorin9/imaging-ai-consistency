package com.imagingai.consistency.adapter;

/** 台账只读视图的一行：批次号 / 模型版本 / 检查号 / 判定 / 回执号。 */
public record LedgerViewRow(
        String batchId,
        String modelVersion,
        String examNo,
        String verdict,
        String receiptNo) {
}
