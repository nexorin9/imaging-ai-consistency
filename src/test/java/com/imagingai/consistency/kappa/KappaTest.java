package com.imagingai.consistency.kappa;

import com.imagingai.consistency.gold.GoldCase;
import com.imagingai.consistency.gold.GoldFixtureLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 双标注一致性：Kappa 数值、四类矩阵、分歧清单与裁定回写边界。 */
class KappaTest {

    @TempDir
    Path tempDir;

    private static Path fixtureFile() {
        return Path.of("tests", "gold", "cases.json");
    }

    @Test
    void 两份完全一致时Kappa等于1() throws IOException {
        GoldCase.Fixture fx = GoldFixtureLoader.load(fixtureFile());
        List<GoldCase> identical = new ArrayList<>();
        for (GoldCase c : fx.cases()) {
            identical.add(new GoldCase(c.caseId(), c.input(), c.expectedVerdict(), c.expectedBasis(),
                    c.isNegative(), c.basis(), c.primaryVerdict(), c.primaryBasis(),
                    c.primaryVerdict(), c.primaryBasis(), c.primaryVerdict(), "", "", "",
                    c.labelers()));
        }
        KappaResult r = CohenKappa.calculate(identical);

        assertEquals(60, r.total());
        assertEquals(60, r.agreements());
        assertEquals(0, r.disagreements());
        assertEquals(1.0, r.observedAgreement(), 1e-12);
        assertEquals(1.0, r.kappa(), 1e-12);
        assertTrue(new KappaRunner().run(new GoldCase.Fixture(fx.meta(), identical))
                .disagreements().isEmpty());
    }

    @Test
    void 金标准双标产出Kappa与分歧清单() throws IOException {
        GoldCase.Fixture fx = GoldFixtureLoader.load(fixtureFile());
        KappaReport report = new KappaRunner().run(fx);
        KappaResult r = report.result();

        assertEquals(60, r.total());
        assertEquals(55, r.agreements());
        assertEquals(5, r.disagreements());
        assertEquals(5, report.disagreements().size());
        assertEquals(0.9166667, r.observedAgreement(), 1e-6);
        assertEquals(0.3594444, r.expectedAgreement(), 1e-6);
        assertEquals(0.8699046, r.kappa(), 1e-6);
        assertEquals(CohenKappa.LABELS, r.labels());
        assertEquals(4, r.confusion().size());
        assertEquals(4, r.confusion().get(0).size());
        assertEquals(30, r.primaryCounts().get("CONSISTENT"));
        assertEquals(9, r.secondaryCounts().get("PARTIAL"));
        assertTrue(report.disagreements().stream()
                .anyMatch(d -> "G-002".equals(d.caseId())
                        && "CONSISTENT".equals(d.primaryVerdict())
                        && "PARTIAL".equals(d.secondaryVerdict())));
        System.out.println("KAPPA_TEST total=" + r.total() + " agreements=" + r.agreements()
                + " disagreements=" + r.disagreements()
                + " po=" + String.format("%.6f", r.observedAgreement())
                + " pe=" + String.format("%.6f", r.expectedAgreement())
                + " kappa=" + String.format("%.6f", r.kappa()));
    }

    @Test
    void 裁定回写不改原始两份标注() throws IOException {
        GoldCase.Fixture original = GoldFixtureLoader.load(fixtureFile());
        Path copy = tempDir.resolve("cases.json");
        Files.copy(fixtureFile(), copy);

        List<AdjudicationWriter.Adjudication> decisions = new ArrayList<>();
        for (GoldCase c : original.cases()) {
            if (!c.primaryVerdict().equals(c.secondaryVerdict())) {
                decisions.add(new AdjudicationWriter.Adjudication(c.caseId(),
                        c.adjudicatedVerdict(), "医务部复核", "2026-12-19", "按裁定字段回写"));
            }
        }
        assertEquals(5, decisions.size());

        GoldCase.Fixture updated = AdjudicationWriter.apply(original, decisions);
        AdjudicationWriter.write(copy, updated);
        GoldCase.Fixture reloaded = GoldFixtureLoader.load(copy);

        Map<String, GoldCase> before = new java.util.LinkedHashMap<>();
        original.cases().forEach(c -> before.put(c.caseId(), c));
        for (GoldCase after : reloaded.cases()) {
            GoldCase b = before.get(after.caseId());
            assertEquals(b.primaryVerdict(), after.primaryVerdict(), after.caseId() + " 主标不得改动");
            assertEquals(b.primaryBasis(), after.primaryBasis(), after.caseId() + " 主标依据不得改动");
            assertEquals(b.secondaryVerdict(), after.secondaryVerdict(), after.caseId() + " 二标不得改动");
            assertEquals(b.secondaryBasis(), after.secondaryBasis(), after.caseId() + " 二标依据不得改动");
            assertEquals(b.expectedVerdict(), after.expectedVerdict(), after.caseId() + " 期望标签不得改动");
            assertEquals(b.basis(), after.basis(), after.caseId() + " 原依据不得改动");
        }
        GoldCase g002 = reloaded.cases().stream().filter(c -> "G-002".equals(c.caseId()))
                .findFirst().orElseThrow();
        assertEquals("CONSISTENT", g002.adjudicatedVerdict());
        assertEquals("医务部复核", g002.adjudicator());
        assertEquals("2026-12-19", g002.adjudicatedAt());
        assertTrue(g002.labelers().adjudicated());
        assertFalse(reloaded.cases().stream().filter(c -> "G-001".equals(c.caseId()))
                .findFirst().orElseThrow().labelers().adjudicated());
        assertNotEquals(original, reloaded);
    }
}
