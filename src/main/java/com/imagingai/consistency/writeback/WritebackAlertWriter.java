package com.imagingai.consistency.writeback;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

/** 写回失败时同步落盘：评估表状态行、评估卡、告警卡与群消息流，四处口径一致。 */
public final class WritebackAlertWriter {

    private WritebackAlertWriter() {
    }

    public static List<Path> write(Path outDir, WritebackAlertCard card) throws IOException {
        Files.createDirectories(outDir);
        Path table = outDir.resolve("writeback-assessment.csv");
        Path assessmentCard = outDir.resolve("card.json");
        Path alertCard = outDir.resolve("alert-card.json");
        Path stream = outDir.resolve("message-stream.jsonl");

        String header = "batch_id,writeback_status,error_code,retry_count,pending_count,reason\r\n";
        Files.writeString(table, '\uFEFF' + header + card.assessmentRow() + "\r\n", StandardCharsets.UTF_8);
        Files.writeString(assessmentCard, card.assessmentCardJson() + "\r\n", StandardCharsets.UTF_8);
        Files.writeString(alertCard, card.toJson() + "\r\n", StandardCharsets.UTF_8);
        Files.writeString(stream, card.toJson() + "\n", StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        return List.of(table, assessmentCard, alertCard, stream);
    }
}
