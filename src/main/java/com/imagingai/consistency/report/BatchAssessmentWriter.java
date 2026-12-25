package com.imagingai.consistency.report;

import com.imagingai.consistency.binding.BatchAssessment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 批次状态产物：评估表状态行 + IM 卡片负载，二者同时落盘，作废提示不可能只出现在一处。
 */
public final class BatchAssessmentWriter {

    private BatchAssessmentWriter() {
    }

    /** 写出 batch-assessment.csv 与 card.json，返回落盘路径。 */
    public static List<Path> write(Path outDir, BatchAssessment assessment) throws IOException {
        Files.createDirectories(outDir);
        Path csv = outDir.resolve("batch-assessment.csv");
        Path card = outDir.resolve("card.json");

        String header = "batch_id,consistency_rate,reason_code,warning\r\n";
        Files.writeString(csv, '\uFEFF' + header + assessment.evaluationRow() + "\r\n", StandardCharsets.UTF_8);
        Files.writeString(card, assessment.cardJson() + "\r\n", StandardCharsets.UTF_8);
        return List.of(csv, card);
    }
}
