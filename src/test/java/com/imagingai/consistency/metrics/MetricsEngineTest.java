package com.imagingai.consistency.metrics;

import com.imagingai.consistency.binding.BindingOutcome;
import com.imagingai.consistency.model.DimensionVerdict;
import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.Verdict;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 一致率引擎：分母、混淆矩阵、未取数/拒判隔离、分项率、冻结快照。 */
class MetricsEngineTest {

    private final MetricsEngine engine = new MetricsEngine();

    @Test
    void 分母取计划抽查例数而非结论行数() {
        List<Verdict> verdicts = List.of(
                verdict("V1", OverallVerdict.CONSISTENT),
                verdict("V2", OverallVerdict.CONSISTENT),
                verdict("V3", OverallVerdict.INCONSISTENT));

        BatchMetrics m = engine.calculate("B1", denom(10), verdicts, List.of(), Map.of());

        assertEquals(10, m.plannedCount());
        assertEquals(2, m.consistentCount());
        assertEquals(1, m.inconsistentCount());
        assertEquals(0.2, m.consistencyRate(), 1e-9);
        assertTrue(m.evaluationLine().contains("planned=10"));
        assertTrue(m.formula().contains("分母=计划抽查例数"));
    }

    @Test
    void 混淆矩阵四格与手工核对一致() {
        Map<String, ExpectedVerdict> labels = new LinkedHashMap<>();
        labels.put("V1", ExpectedVerdict.CONSISTENT);   // TP
        labels.put("V2", ExpectedVerdict.CONSISTENT);   // FN
        labels.put("V3", ExpectedVerdict.CONSISTENT);   // FN
        labels.put("V4", ExpectedVerdict.INCONSISTENT); // FP
        labels.put("V5", ExpectedVerdict.INCONSISTENT); // TN
        labels.put("V6", ExpectedVerdict.REJECT);       // 拒判
        List<Verdict> verdicts = List.of(
                verdict("V1", OverallVerdict.CONSISTENT),
                verdict("V2", OverallVerdict.INCONSISTENT),
                verdict("V3", OverallVerdict.PARTIAL),
                verdict("V4", OverallVerdict.CONSISTENT),
                verdict("V5", OverallVerdict.INCONSISTENT),
                verdict("V6", OverallVerdict.NEEDS_REVIEW));

        ConfusionMatrix cm = engine.calculate("B2", denom(6), verdicts, List.of(), labels).confusionMatrix();

        assertEquals(1, cm.tp());
        assertEquals(2, cm.fn(), "V2=INCONSISTENT 与 V3=PARTIAL 均按阴性预测，记 2 个 FN");
        assertEquals(1, cm.fp());
        assertEquals(1, cm.tn());
        assertEquals(1, cm.rejected());
        assertEquals(1.0 / 3, cm.sensitivity(), 1e-9);
        assertEquals(0.5, cm.specificity(), 1e-9);
        assertEquals(1.0 / 6, cm.rejectRate(6), 1e-9);
        assertTrue(cm.definitions().contains("CONSISTENT=阳性预测"));
    }

    @Test
    void 未取数与拒判不混入不一致分子() {
        List<Verdict> verdicts = List.of(
                verdict("V1", OverallVerdict.CONSISTENT),
                verdict("V2", OverallVerdict.REJECTED),
                verdict("V3", OverallVerdict.NEEDS_REVIEW),
                verdict("V4", OverallVerdict.LISTED_SEPARATELY));
        List<BindingOutcome> outcomes = List.of(
                new BindingOutcome(BindingOutcome.FetchBucket.NOT_FETCHED, null,
                        "REPORT_ABSENT", "报告缺席", List.of()),
                new BindingOutcome(BindingOutcome.FetchBucket.NOT_FETCHED, null,
                        "AI_ANNOTATION_ABSENT", "标注缺席", List.of()),
                new BindingOutcome(BindingOutcome.FetchBucket.NEEDS_REVIEW, OverallVerdict.NEEDS_REVIEW,
                        "BINDING_AMBIGUOUS", "绑定歧义", List.of()));

        BatchMetrics m = engine.calculate("B3", denom(10), verdicts, outcomes, Map.of());

        assertEquals(0, m.inconsistentCount());
        assertEquals(0.1, m.consistencyRate(), 1e-9);
        assertEquals(2, m.notFetchedCount());
        assertEquals(1, m.reportAbsentCount());
        assertEquals(1, m.aiAbsentCount());
        assertEquals(1, m.bindingFailedCount());
        assertEquals(1, m.rejectedCount());
        assertEquals(1, m.needsReviewCount());
        assertEquals(1, m.listedSeparatelyCount());
        assertFalse(m.evaluationLine().contains("inconsistent=1"));
    }

    @Test
    void 分项一致率只统计该维度可比结论() {
        List<Verdict> verdicts = List.of(
                verdictWithDims("V1", OverallVerdict.CONSISTENT,
                        DimensionVerdict.CONSISTENT, DimensionVerdict.CONSISTENT, DimensionVerdict.CONSISTENT),
                verdictWithDims("V2", OverallVerdict.PARTIAL,
                        DimensionVerdict.INCONSISTENT, DimensionVerdict.NOT_COMPARABLE, DimensionVerdict.CONSISTENT));
        List<DimensionRate> rates = engine.calculate("B4", denom(2), verdicts, List.of(), Map.of()).dimensionRates();

        assertEquals("部位", rates.get(0).dimension());
        assertEquals(1, rates.get(0).consistent());
        assertEquals(2, rates.get(0).comparable());
        assertEquals(0.5, rates.get(0).rate(), 1e-9);
        assertEquals(1, rates.get(1).comparable(), "不可比尺寸不进分母");
        assertEquals(1.0, rates.get(1).rate(), 1e-9);
        assertEquals(1.0, rates.get(2).rate(), 1e-9);
    }

    @Test
    void 指标快照冻结后同批次不可改写() {
        MetricsRegistry registry = new MetricsRegistry();
        BatchMetrics first = engine.calculate("B5", denom(1),List.of(verdict("V1", OverallVerdict.CONSISTENT)),
                List.of(), Map.of());
        BatchMetrics frozen = registry.freeze(first);
        BatchMetrics second = engine.calculate("B5", denom(1),List.of(verdict("V1", OverallVerdict.INCONSISTENT)),
                List.of(), Map.of());

        assertSame(first, frozen);
        assertThrows(IllegalStateException.class, () -> registry.freeze(second));
        assertEquals(1, registry.get("B5").consistentCount());

        registry.freeze(engine.calculate("B6", denom(1), List.of(), List.of(), Map.of()));
        assertEquals(2, registry.size(), "重跑走新批次，不原地改写");
    }

    @Test
    void 三种越界替换各抛错并记审计() {
        DenominatorGuard guard = new DenominatorGuard(denom(10));

        assertThrows(IllegalStateException.class, () -> guard.overrideWithFetched(3));
        assertThrows(IllegalStateException.class, () -> guard.overrideWithDecided(4));
        assertThrows(IllegalStateException.class, () -> guard.overrideWithActual(5));

        assertEquals(3, guard.auditTrail().size());
        assertTrue(guard.auditTrail().stream().anyMatch(a -> a.contains("FETCHED_COUNT")));
        assertTrue(guard.auditTrail().stream().anyMatch(a -> a.contains("DECIDED_COUNT")));
        assertTrue(guard.auditTrail().stream().anyMatch(a -> a.contains("ACTUAL_COUNT")));
        assertEquals(10, guard.value(), "覆盖失败后分母仍锁定");
    }

    @Test
    void 分母构成三段求和恒等于分母() {
        DenominatorGuard guard = new DenominatorGuard(denom(10));
        DenominatorBreakdown valid = DenominatorBreakdown.of(10, 7, 2, 1);

        guard.verify(valid);
        assertEquals(10, valid.decided() + valid.rejected() + valid.notFetched());
        assertTrue(valid.line().contains("decided=7"));

        DenominatorBreakdown invalid = new DenominatorBreakdown(10, 8, 2, 1);
        assertThrows(IllegalStateException.class, () -> guard.verify(invalid));
        assertThrows(IllegalStateException.class, () -> DenominatorBreakdown.of(10, 8, 2, 1));
        assertTrue(guard.auditTrail().stream().anyMatch(a -> a.contains("BREAKDOWN_MISMATCH")));
    }

    @Test
    void 分项归因数值自洽() {
        List<Verdict> verdicts = List.of(
                verdictWithDims("V1", OverallVerdict.CONSISTENT,
                        DimensionVerdict.CONSISTENT, DimensionVerdict.CONSISTENT, DimensionVerdict.CONSISTENT),
                verdictWithDims("V2", OverallVerdict.PARTIAL,
                        DimensionVerdict.INCONSISTENT, DimensionVerdict.NOT_COMPARABLE, DimensionVerdict.CONSISTENT));
        BatchMetrics m = engine.calculate("B7", denom(2), verdicts, List.of(), Map.of());

        assertEquals(3, m.attributions().size(), "应有三个分项归因");
        for (DimensionAttribution a : m.attributions()) {
            assertEquals(a.rate() - m.consistencyRate(), a.differenceFromOverall(), 1e-9);
            assertTrue(a.attribution().contains("归因"), a.attribution());
        }
    }

    private static PlannedDenominator denom(int value) {
        return PlannedDenominator.fromOrder(value, "单测下达指令");
    }

    private static Verdict verdict(String id, OverallVerdict overall) {
        return verdictWithDims(id, overall, null, null, null);
    }

    private static Verdict verdictWithDims(String id, OverallVerdict overall,
                                           DimensionVerdict site, DimensionVerdict size,
                                           DimensionVerdict quantity) {
        return new Verdict(id, "BATCH-M", "EXAM-M", "v3.2", "LOT-M",
                overall, site, size, quantity, null, 1.0,
                List.of("R11"), "TEST", "test", "报告原句", "report.txt", 1,
                "标注原句", "ai.csv", 1);
    }
}
