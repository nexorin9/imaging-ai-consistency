package com.imagingai.consistency.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.imagingai.consistency.im.CardPrivacy;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;

/** 结构化日志：JSON 行（批次号 / 检查号 / 错误码 / 阶段 / 时间戳）+ 每批一行摘要。 */
public final class StructuredLogger {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private StructuredLogger() {
    }

    public record BatchSummary(String batchId, int fetchedRows, int compared, int confirmed,
                               int failed, int degraded, String outcome) {
        public String line() {
            return "BATCH_SUMMARY batch_id=" + batchId
                    + " fetched_rows=" + fetchedRows
                    + " compared=" + compared
                    + " confirmed=" + confirmed
                    + " failed=" + failed
                    + " degraded=" + degraded
                    + " outcome=" + outcome;
        }
    }

    public static void log(Path jsonl, String stage, String batchId, String examNo,
                           String errorCode, String message) throws IOException {
        Files.createDirectories(jsonl.toAbsolutePath().getParent());
        ObjectNode node = MAPPER.createObjectNode();
        node.put("at", Instant.now().toString());
        node.put("stage", stage);
        node.put("batch_id", batchId == null ? "" : batchId);
        node.put("exam_no", examNo == null ? "" : examNo);
        node.put("error_code", errorCode == null ? "" : errorCode);
        node.put("message", CardPrivacy.sanitize(message));
        try (BufferedWriter writer = Files.newBufferedWriter(jsonl, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            writer.write(MAPPER.writeValueAsString(node));
            writer.newLine();
        }
    }

    public static void summary(Path summaryLog, BatchSummary summary) throws IOException {
        Files.createDirectories(summaryLog.toAbsolutePath().getParent());
        try (BufferedWriter writer = Files.newBufferedWriter(summaryLog, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            writer.write(summary.line());
            writer.newLine();
        }
    }
}
