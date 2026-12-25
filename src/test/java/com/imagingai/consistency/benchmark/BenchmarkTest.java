package com.imagingai.consistency.benchmark;

import com.imagingai.consistency.gold.GoldCase;
import com.imagingai.consistency.gold.GoldFixtureLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 基线对比：同一批输入输出差异明细，且两次运行报告完全一致。 */
class BenchmarkTest {

    @TempDir
    Path tempDir;

    private static GoldCase.Fixture fixture() throws IOException {
        return GoldFixtureLoader.load(Path.of("tests", "gold", "cases.json"));
    }

    @Test
    void 同批对比产出差异与错误类型分布() throws IOException {
        BenchmarkReport r = new BenchmarkRunner().run(fixture());
        System.out.println("BENCHMARK_TEST cases=" + r.total()
                + " baseline_correct=" + r.baselineCorrect()
                + " product_correct=" + r.productCorrect()
                + " delta=" + String.format("%.4f", r.accuracyDelta())
                + " error_types=" + r.baselineErrorTypes());

        assertEquals(60, r.total());
        assertEquals(60, r.productCorrect(), "本产品须在 60 例金标准上全对");
        assertEquals(0, r.productMisjudged());
        assertTrue(r.baselineCorrect() < r.productCorrect(), "基线必须比产品差");
        assertTrue(r.accuracyDelta() > 0);
        assertTrue(r.baselineMisjudged() > 0);
        assertTrue(r.baselineErrorTypes().containsKey("SYNONYM_PARAPHRASE_AS_INCONSISTENT"),
                "基线把同义异述判成不一致的条数必须被统计");
        assertTrue(r.baselineErrorTypes().containsKey("BINDING_AMBIGUITY_IGNORED"));
        assertTrue(r.baselineErrorTypes().containsKey("DEFAULT_TOLERANCE_APPLIED"));
        assertTrue(r.baselineErrorTypes().containsKey("SITE_UNRECOGNIZED_AS_INCONSISTENT"));
        assertTrue(r.baselineErrorTypes().containsKey("AI_ABSENT_IGNORED"));
        assertTrue(r.cases().stream().anyMatch(c -> c.baseline() != c.product()));
        assertTrue(r.cases().stream().allMatch(c -> c.productHit()));
        assertTrue(r.fingerprint().matches("[0-9a-f]{64}"));
    }

    @Test
    void 两次运行指纹一致且产物逐字节相同() throws IOException {
        BenchmarkRunner runner = new BenchmarkRunner();
        GoldCase.Fixture fx = fixture();
        BenchmarkReport first = runner.run(fx);
        BenchmarkReport second = runner.run(fx);

        assertEquals(first.fingerprint(), second.fingerprint());
        assertEquals(first, second);

        Path a = tempDir.resolve("a");
        Path b = tempDir.resolve("b");
        List<Path> firstFiles = BenchmarkReportWriter.write(a, first);
        List<Path> secondFiles = BenchmarkReportWriter.write(b, second);
        assertEquals(2, firstFiles.size());
        for (int i = 0; i < firstFiles.size(); i++) {
            String name = firstFiles.get(i).getFileName().toString();
            assertEquals(name, secondFiles.get(i).getFileName().toString());
            assertArrayEquals(Files.readAllBytes(firstFiles.get(i)),
                    Files.readAllBytes(secondFiles.get(i)), name + " 两次运行应逐字节相同");
            String text = Files.readString(firstFiles.get(i));
            assertTrue(text.contains(first.fingerprint()), name + " 必须含报告指纹");
        }
    }
}
