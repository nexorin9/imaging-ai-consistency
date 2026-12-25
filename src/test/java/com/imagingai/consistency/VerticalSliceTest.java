package com.imagingai.consistency;

import com.imagingai.consistency.cli.RunCommand;
import com.imagingai.consistency.report.VerdictCsvWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 端到端竖切：真实形态输入（GB18030 交付清单 + 报告正文）→ 第一条带依据的对拍判定 → 落盘产物。
 */
class VerticalSliceTest {

    @TempDir
    Path tempDir;

    private Path samples() {
        return Path.of("tests", "samples").toAbsolutePath();
    }

    @Test
    void 一条命令跑出带依据的判定与落盘产物() throws Exception {
        Path outDir = tempDir.resolve("out");
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int code = RunCommand.execute(new String[]{
                "run", "--batch", "demo", "--samples", samples().toString(), "--out", outDir.toString()},
                new PrintStream(buffer, true, StandardCharsets.UTF_8));

        String stdout = buffer.toString(StandardCharsets.UTF_8);
        assertEquals(0, code, "运行应成功，输出：\n" + stdout);

        Path verdicts = outDir.resolve("verdicts.csv");
        assertTrue(Files.exists(verdicts), "应产出 out/verdicts.csv");
        List<String> lines = VerdictCsvWriter.readLines(verdicts);
        assertTrue(lines.size() >= 2, "至少 1 行判定，实际 " + (lines.size() - 1) + " 行");

        String header = lines.get(0);
        for (String column : List.of("verdict", "report_evidence", "report_line", "rule_ids", "ai_evidence", "ai_line")) {
            assertTrue(header.contains(column), "产物表头应含 " + column + " 列：" + header);
        }

        String firstRow = lines.get(1);
        assertFalse(firstRow.isBlank());
        assertTrue(firstRow.contains("EXAM-0001"), "首条判定应指向第一例检查：" + firstRow);
        assertTrue(firstRow.contains("R5") || firstRow.contains("R6") || firstRow.contains("R7"),
                "首条判定应带规则编号：" + firstRow);
        assertTrue(firstRow.contains("report-findings.txt"), "首条判定应指回报告文件：" + firstRow);
        assertTrue(firstRow.contains("vendor-ai-annotations-GB18030.csv"), "首条判定应指回交付清单：" + firstRow);
        assertTrue(firstRow.contains("右下肺"), "首条判定应带报告原句片段：" + firstRow);

        assertTrue(Files.exists(outDir.resolve("pending-review.csv")), "应产出需人工判定清单");
        assertTrue(stdout.contains("首条结论"), "终端应打印首条结论：" + stdout);
    }
}
