package com.imagingai.consistency.report;

import com.imagingai.consistency.compare.CriticalHit;
import com.imagingai.consistency.compare.CriticalValueCase;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 危急值单列产物：评估表侧 critical-values.csv + 卡片负载 critical-card.json。
 * 文案固定为「须走院内危急值报告流程」，不写诊断/处置，不代发通知。
 */
public final class CriticalValueWriter {

    private CriticalValueWriter() {
    }

    public static List<Path> write(Path outDir, String batchId, List<CriticalValueCase> cases) throws IOException {
        Files.createDirectories(outDir);
        Path csv = outDir.resolve("critical-values.csv");
        Path card = outDir.resolve("critical-card.json");

        StringBuilder rows = new StringBuilder("\uFEFF");
        rows.append("batch_id,verdict_id,hit_kind,rule,evidence,anchor,note\r\n");
        for (CriticalValueCase c : cases) {
            rows.append(csvRow(batchId, c.verdictId(), c.hit().kind().label(), c.hit().rule(),
                    c.hit().display(), c.evidence(), c.anchor().toString(), c.note()));
        }
        Files.writeString(csv, rows.toString(), StandardCharsets.UTF_8);

        StringBuilder json = new StringBuilder("{\"title\":\"")
                .append(CriticalHit.PROMPT)
                .append("\",\"batch_id\":\"").append(escape(batchId))
                .append("\",\"count\":").append(cases.size()).append(",\"items\":[");
        for (int i = 0; i < cases.size(); i++) {
            CriticalValueCase c = cases.get(i);
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"verdict_id\":\"").append(escape(c.verdictId()))
                    .append("\",\"kind\":\"").append(c.hit().kind().label())
                    .append("\",\"note\":\"").append(CriticalHit.PROMPT).append("\"}");
        }
        json.append("]}\r\n");
        Files.writeString(card, json.toString(), StandardCharsets.UTF_8);
        return List.of(csv, card);
    }

    private static String csvRow(String... cells) {
        StringBuilder row = new StringBuilder();
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                row.append(',');
            }
            row.append(VerdictCsvWriter.escape(cells[i]));
        }
        return row.append("\r\n").toString();
    }

    private static String escape(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
