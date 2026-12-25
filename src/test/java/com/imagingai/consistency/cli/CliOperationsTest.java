package com.imagingai.consistency.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 五个 CLI 子命令、结构化日志、每批一行摘要与 0 / 4 / 8 / 12 四档审计回溯。 */
class CliOperationsTest {

    @TempDir
    Path temp;

    @Test
    void fiveSubcommandsSupportHelp() {
        for (String sub : List.of("serve", "run", "batch", "verify", "audit")) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            int code = RunCommand.execute(new String[] {sub, "--help"},
                    new PrintStream(buf, true, StandardCharsets.UTF_8));
            assertEquals(0, code, sub + " --help");
            assertFalse(buf.toString(StandardCharsets.UTF_8).isBlank(), sub + " 帮助为空");
        }
    }

    @Test
    void runProducesStructuredLogSummaryAndAuditReadBack() throws Exception {
        Path out = temp.resolve("out");
        Path logDir = temp.resolve("logs");
        Path auditDb = temp.resolve("audit.db");
        String capture = run(new String[] {
                "run", "--batch", "B-CLI-1", "--samples", "tests/samples",
                "--out", out.toString(), "--log-dir", logDir.toString(),
                "--audit-db", auditDb.toString(), "--model-version", "v3.2",
                "--confirmed-by", "放射科医师-张", "--receipt", "RC-CLI-1"});
        assertEquals(0, runCode, capture);
        assertTrue(capture.contains("BATCH_SUMMARY batch_id=B-CLI-1"));

        String structured = Files.readString(logDir.resolve("structured.jsonl"), StandardCharsets.UTF_8);
        assertTrue(structured.contains("\"stage\":\"OBJECT_FETCH\""));
        assertTrue(structured.contains("\"stage\":\"BATCH_ASSESS\""));
        assertTrue(structured.contains("\"batch_id\":\"B-CLI-1\""));
        assertTrue(structured.contains("\"exam_no\""));
        assertTrue(structured.contains("\"error_code\""));
        assertTrue(structured.contains("\"at\""));

        String summary = Files.readString(logDir.resolve("batch-summary.log"), StandardCharsets.UTF_8);
        assertTrue(summary.contains("BATCH_SUMMARY batch_id=B-CLI-1"));
        assertTrue(summary.contains("fetched_rows="));
        assertTrue(summary.contains("compared="));
        assertTrue(summary.contains("confirmed="));
        assertTrue(summary.contains("failed="));
        assertTrue(summary.contains("degraded="));

        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int code = RunCommand.execute(new String[] {
                "audit", "--batch", "B-CLI-1", "--audit-db", auditDb.toString()},
                new PrintStream(buf, true, StandardCharsets.UTF_8));
        String audited = buf.toString(StandardCharsets.UTF_8);
        assertEquals(0, code, audited);
        assertTrue(audited.contains("event=OBJECT_FETCH"));
        assertTrue(audited.contains("event=BATCH_ASSESS"));
        assertTrue(audited.contains("event=WRITE_BACK"));
        assertTrue(audited.contains("receipt_no=RC-CLI-1"));
        assertTrue(audited.contains("model_version=v3.2"));
        assertTrue(audited.contains("AUDIT_SUMMARY batch_id=B-CLI-1 events=3"));
        for (String line : audited.lines().filter(l -> l.startsWith("AUDIT event=")).toList()) {
            String outcome = line.split(" outcome=")[1].split(" ")[0];
            assertTrue(List.of("0", "4", "8", "12").contains(outcome), "非法结果等级 " + outcome);
        }
        assertTrue(Files.exists(out.resolve("verdicts.csv")));
    }

    @Test
    void verifyAndCronBatchWork() throws Exception {
        ByteArrayOutputStream vbuf = new ByteArrayOutputStream();
        int vcode = RunCommand.execute(new String[] {"verify"},
                new PrintStream(vbuf, true, StandardCharsets.UTF_8));
        assertEquals(0, vcode);
        assertTrue(vbuf.toString(StandardCharsets.UTF_8).contains("conformance_cases=60 differences=0"));

        Path out = temp.resolve("cron-out");
        Path logDir = temp.resolve("cron-logs");
        Path auditDb = temp.resolve("cron-audit.db");
        String result = run(new String[] {
                "batch", "--cron", "--samples", "tests/samples",
                "--out", out.toString(), "--log-dir", logDir.toString(),
                "--audit-db", auditDb.toString()});
        assertEquals(0, runCode, result);
        assertTrue(result.contains("BATCH_SUMMARY batch_id=B-CRON-"));
        assertEquals(1, Files.readAllLines(logDir.resolve("batch-summary.log"), StandardCharsets.UTF_8).size());
    }

    private int runCode;

    private String run(String[] args) {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        runCode = RunCommand.execute(args, new PrintStream(buf, true, StandardCharsets.UTF_8));
        return buf.toString(StandardCharsets.UTF_8);
    }
}
