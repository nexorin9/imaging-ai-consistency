package com.imagingai.consistency.benchmark;

import com.imagingai.consistency.gold.GoldCase;
import com.imagingai.consistency.gold.GoldCaseResult;
import com.imagingai.consistency.gold.GoldClass;
import com.imagingai.consistency.gold.GoldRegressionReport;
import com.imagingai.consistency.gold.GoldRegressionRunner;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 同一批 60 例分别跑「简单规则基线」与「本产品」，逐例对照并统计差异。
 *
 * <p>确定性：不调用随机数、不改夹具顺序、不过滤条目；两次运行指纹必须一致。</p>
 */
public final class BenchmarkRunner {

    public static final String BASELINE_NAME = "部位同义词表整串精确匹配 + 固定1mm尺寸容差";
    public static final String PRODUCT_NAME = "本产品（三维度对拍 + 集合配对 + 拒判分流）";
    public static final int FIXED_SEED = 0;

    public BenchmarkReport run(GoldCase.Fixture fixture) {
        SimpleRuleBaseline baseline = new SimpleRuleBaseline();
        GoldRegressionReport productReport = new GoldRegressionRunner().run(fixture);
        Map<String, GoldCaseResult> productByCase = new LinkedHashMap<>();
        for (GoldCaseResult r : productReport.cases()) {
            productByCase.put(r.caseId(), r);
        }

        List<BenchmarkCase> rows = new ArrayList<>();
        Map<String, Integer> errorTypes = new TreeMap<>();
        int baselineCorrect = 0;
        int productCorrect = 0;
        for (GoldCase c : fixture.cases()) {
            GoldClass expected = GoldRegressionRunner.expectedClass(c.expectedVerdict());
            SimpleRuleBaseline.Result b = baseline.evaluate(c);
            GoldCaseResult p = productByCase.get(c.caseId());
            if (p == null) {
                throw new IllegalStateException("产品未产出该例结论：" + c.caseId());
            }
            GoldClass product = p.actual();
            boolean bHit = b.actual() == expected;
            boolean pHit = product == expected;
            String errorType = bHit ? "" : errorType(c, b);
            if (bHit) {
                baselineCorrect++;
            }
            if (pHit) {
                productCorrect++;
            }
            if (!errorType.isEmpty()) {
                errorTypes.merge(errorType, 1, Integer::sum);
            }
            rows.add(new BenchmarkCase(c.caseId(), c.expectedVerdict(), expected,
                    b.actual(), product, b.reasonCode(), b.reason(),
                    p.reasonCode(), errorType, bHit, pHit));
        }

        int total = fixture.cases().size();
        double baselineAccuracy = total == 0 ? 0.0 : (double) baselineCorrect / total;
        double productAccuracy = total == 0 ? 0.0 : (double) productCorrect / total;
        String fingerprint = BenchmarkReport.fingerprintOf(
                total, baselineCorrect, productCorrect, rows, errorTypes, baseline.toleranceMm());
        return new BenchmarkReport(
                fixture.meta() == null ? "gold" : fixture.meta().caseSet(),
                BASELINE_NAME, PRODUCT_NAME, baseline.toleranceMm(),
                total, baselineCorrect, productCorrect,
                total - baselineCorrect, total - productCorrect,
                baselineAccuracy, productAccuracy, productAccuracy - baselineAccuracy,
                errorTypes, rows, fingerprint);
    }

    /** 基线误判归因；顺序固定，便于「按错误类型分布」逐项复核。 */
    private static String errorType(GoldCase c, SimpleRuleBaseline.Result b) {
        GoldCase.Input in = c.input();
        if (in.bindingCandidates() > 1) {
            return "BINDING_AMBIGUITY_IGNORED";
        }
        if (!in.toleranceConfigured()) {
            return "DEFAULT_TOLERANCE_APPLIED";
        }
        if (in.reportFindings() == null || in.reportFindings().isEmpty()) {
            return "REPORT_ABSENT_IGNORED";
        }
        if (in.aiAnnotations() == null || in.aiAnnotations().isEmpty()) {
            return "AI_ABSENT_IGNORED";
        }
        if ("PARTIAL".equals(c.expectedVerdict())) {
            return "QUANTITY_OR_PARTIAL_IGNORED";
        }
        if ("LISTED_SEPARATELY".equals(c.expectedVerdict())) {
            return "LISTED_SEPARATELY_IGNORED";
        }
        if ("NEEDS_REVIEW".equals(c.expectedVerdict())) {
            return "SITE_UNRECOGNIZED_AS_INCONSISTENT";
        }
        if ("CONSISTENT".equals(c.expectedVerdict())
                && b.actual() == GoldClass.INCONSISTENT
                && ("SITE_EXACT_TEXT_MISMATCH".equals(b.reasonCode())
                    || "SITE_EXACT_MISMATCH".equals(b.reasonCode()))) {
            return hasUnrecognizedSite(in) ? "SITE_UNRECOGNIZED_AS_INCONSISTENT"
                    : "SYNONYM_PARAPHRASE_AS_INCONSISTENT";
        }
        return "OTHER";
    }

    private static boolean hasUnrecognizedSite(GoldCase.Input in) {
        for (GoldCase.Finding f : in.reportFindings()) {
            if (f.siteCode() == null) {
                return true;
            }
        }
        for (GoldCase.Finding f : in.aiAnnotations()) {
            if (f.siteCode() == null) {
                return true;
            }
        }
        return false;
    }
}
