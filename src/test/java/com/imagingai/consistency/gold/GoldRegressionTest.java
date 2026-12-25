package com.imagingai.consistency.gold;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 60 例人工金标准回归：三个数达标，误判清单落盘。 */
class GoldRegressionTest {

    @Test
    void 六十例全跑通且三个数达阈值() throws Exception {
        Path fixtureFile = Path.of("tests", "gold", "cases.json").toAbsolutePath();
        GoldRegressionReport report = new GoldRegressionRunner()
                .run(GoldFixtureLoader.load(fixtureFile));

        assertEquals(60, report.total());
        assertEquals(30, report.negative());
        assertTrue(report.metrics().precision() >= GoldRegressionRunner.MIN_PRECISION,
                "precision 未达标: " + report.metrics().precision());
        assertTrue(report.metrics().recall() >= GoldRegressionRunner.MIN_RECALL,
                "recall 未达标: " + report.metrics().recall());
        assertTrue(report.metrics().rejectRate() >= GoldRegressionRunner.MIN_REJECT_RATE,
                "拒判率未达标: " + report.metrics().rejectRate());
        assertTrue(report.passed(), report.misjudged().toString());
        assertEquals(4, report.matrixLabels().size());
        assertEquals(4, report.matrix().size());
        assertEquals(60, report.matrix().stream().flatMap(List::stream).mapToInt(Integer::intValue).sum());

        List<Path> files = GoldReportWriter.write(Path.of("reports"), report);
        assertTrue(Files.exists(files.get(0)), "reports/gold-matrix.json 应落盘");
        assertTrue(Files.exists(files.get(1)), "reports/misjudged.md 应落盘");
        String json = Files.readString(files.get(0));
        assertTrue(json.contains("\"precision\""));
        assertTrue(json.contains("\"recall\""));
        assertTrue(json.contains("\"reject_rate\""));
        assertTrue(json.contains("\"matrix\""));
        System.out.println("GOLD_REGRESSION precision=" + report.metrics().precision()
                + " recall=" + report.metrics().recall()
                + " reject_rate=" + report.metrics().rejectRate()
                + " misjudged=" + report.misjudged().size());
    }

    @Test
    void 阈值不达标时必须判失败() {
        // 直接构造全错结果，验证阈值判定不是摆设。
        GoldMetrics bad = GoldMetrics.of(1, 20, 20, 1, 10, 0);
        assertFalse(bad.precision() >= GoldRegressionRunner.MIN_PRECISION);
        assertFalse(bad.recall() >= GoldRegressionRunner.MIN_RECALL);
        assertFalse(bad.rejectRate() >= GoldRegressionRunner.MIN_REJECT_RATE);
    }
}
