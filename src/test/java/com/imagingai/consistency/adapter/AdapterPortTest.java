package com.imagingai.consistency.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 取数端口 + 脚本化样例获取：脏形态覆盖、幂等、断网降级。 */
class AdapterPortTest {

    @TempDir
    Path tempDir;

    @Test
    void 统一结构与错误码容器可用() {
        ExamRecord exam = new ExamRecord("2.25.1", "ACC-1", "EXAM-1", "CT", "20260101", "BATCH-1");
        assertEquals("EXAM-1", exam.examNo());
        assertEquals("2.25.1", exam.studyInstanceUid());

        FetchResult<ExamRecord> result = new FetchResult<>(
                List.of(exam), List.of("EXAM-2 未取到"), List.of("CSV:7 缺列"), "local-synthetic");
        assertEquals(1, result.records().size());
        assertEquals(1, result.missing().size());
        assertEquals(1, result.dirty().size());

        FetchException e = new FetchException("FETCH_NETWORK_TIMEOUT", "超时");
        assertEquals("FETCH_NETWORK_TIMEOUT", e.errorCode());
        assertNotNull(new FetchQuery("B", Path.of("x"), Map.of()).options());
    }

    @Test
    void 合成器覆盖五类脏形态且两次生成哈希一致() throws Exception {
        Path a = tempDir.resolve("a");
        Path b = tempDir.resolve("b");
        String outA = run(a, "");
        String outB = run(b, "");
        assertEquals(outA, outB, "同参数两次运行输出必须一致");
        assertTrue(outA.contains("SAMPLE_SOURCE=local-synthetic"));
        assertTrue(outA.contains("SAMPLE_CASES=500"));
        assertNotNull(hash(a));

        Map<String, Object> manifest = new ObjectMapper().readValue(
                (a.resolve("manifest.json")).toFile(), Map.class);
        assertEquals(500, manifest.get("cases"));
        assertEquals("local-synthetic", manifest.get("source"));
        @SuppressWarnings("unchecked")
        List<String> forms = (List<String>) manifest.get("dirty_forms");
        for (String form : List.of("GB18030", "缺列", "多表头", "空行", "同一检查多行", "超长文本")) {
            assertTrue(forms.contains(form), "缺脏形态：" + form);
        }

        Path csv = a.resolve("vendor-ai-annotations-GB18030.csv");
        String text = new String(Files.readAllBytes(csv), Charset.forName("GB18030"));
        List<String> lines = text.lines().toList();
        assertEquals(2, lines.stream().filter(x -> x.startsWith("检查号,")).count(), "多表头");
        assertTrue(lines.stream().anyMatch(String::isBlank), "空行");
        assertTrue(lines.stream().anyMatch(x -> x.startsWith("EXAM-S0002,右下肺,8mm")), "缺列");
        assertTrue(lines.stream().anyMatch(x -> x.length() > 1000), "超长文本");
        assertEquals(3, lines.stream().filter(x -> x.startsWith("EXAM-S0001,")).count(), "同一检查多行");
        assertEquals(500, Files.readAllLines(a.resolve("dicom-json.ndjson")).size());
        assertEquals(500, Files.readAllLines(a.resolve("sr.ndjson")).size());
        assertEquals(502, Files.readAllLines(a.resolve("report-findings.jsonl")).size(),
                "500 例 + 同检查多行的 2 条补充 finding");
    }

    @Test
    void 公开源不可达时自动降级且命令仍成功() throws Exception {
        Path baseline = tempDir.resolve("baseline");
        run(baseline, "");
        Path out = tempDir.resolve("offline");
        String output = run(out, "http://127.0.0.1:9/never");
        assertTrue(output.contains("SAMPLE_SOURCE=local-synthetic"));
        assertTrue(output.contains("SAMPLE_FALLBACK reason=network_unavailable urls=1"));
        assertTrue(output.contains("SAMPLE_CASES=500"));
        assertEquals(hash(out), hash(baseline), "降级产物与正常合成路径应完全一致");
    }

    private static String run(Path out, String urls) throws Exception {
        ProcessBuilder pb = new ProcessBuilder("bash", "scripts/fetch-samples.sh");
        pb.environment().put("CF_SAMPLE_OUT", out.toAbsolutePath().toString());
        pb.environment().put("CF_SAMPLE_N", "500");
        pb.environment().put("CF_SAMPLE_URLS", urls);
        pb.environment().put("PYTHONIOENCODING", "UTF-8");
        Process process = pb.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int code = process.waitFor();
        assertEquals(0, code, stderr);
        return stdout;
    }

    private static String hash(Path dir) throws Exception {
        Map<String, Object> manifest = new ObjectMapper().readValue(
                dir.resolve("manifest.json").toFile(), Map.class);
        return String.valueOf(manifest.get("payload_sha256"));
    }
}
