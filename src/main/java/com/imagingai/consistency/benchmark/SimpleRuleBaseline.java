package com.imagingai.consistency.benchmark;

import com.imagingai.consistency.compare.SizeNormalizer;
import com.imagingai.consistency.gold.GoldCase;
import com.imagingai.consistency.gold.GoldClass;
import com.imagingai.consistency.parse.SiteSynonyms;

import java.util.List;

/**
 * 简单规则基线（id32 对照组）：只用「部位同义词表整串精确匹配 + 尺寸容差」判定。
 *
 * <p>刻意不做的部分：不做最长表述归一、不做多病灶集合配对、不做数量维度、
 * 不看绑定唯一性、不区分容差是否配置、不设拒判/单列分流。它代表「现有做法」，
 * 与本产品跑同一批金标准以量化差异，不能被当成产品实现。</p>
 */
public final class SimpleRuleBaseline {

    /** 基线写死 1mm；这正是产品禁止的经验默认值，保留在对照组里用于量化差距。 */
    public static final double DEFAULT_TOLERANCE_MM = 1.0;

    public record Result(GoldClass actual, String reasonCode, String reason) {
    }

    private final SiteSynonyms synonyms;

    public SimpleRuleBaseline() {
        this(SiteSynonyms.loadDefault());
    }

    public SimpleRuleBaseline(SiteSynonyms synonyms) {
        this.synonyms = synonyms;
    }

    public double toleranceMm() {
        return DEFAULT_TOLERANCE_MM;
    }

    public Result evaluate(GoldCase c) {
        GoldCase.Input in = c.input();
        List<GoldCase.Finding> reports = in.reportFindings() == null ? List.of() : in.reportFindings();
        List<GoldCase.Finding> ais = in.aiAnnotations() == null ? List.of() : in.aiAnnotations();
        if (reports.isEmpty() || ais.isEmpty()) {
            return new Result(GoldClass.REJECT, "NO_PAIR", "任一侧缺席，基线无结论");
        }

        // 基线按原顺序逐位配对（无集合配对）；多出来的条目直接忽略。
        int pairs = Math.min(reports.size(), ais.size());
        StringBuilder reason = new StringBuilder();
        for (int i = 0; i < pairs; i++) {
            GoldCase.Finding r = reports.get(i);
            GoldCase.Finding a = ais.get(i);
            String rc = synonyms.exactCode(r.siteText());
            String ac = synonyms.exactCode(a.siteText());
            String rt = r.siteText() == null ? "" : r.siteText().trim();
            String at = a.siteText() == null ? "" : a.siteText().trim();
            // 基线的「精确匹配」要求字面整串相同；同义异述即使编码相同也算不一致。
            if (!rt.equals(at)) {
                return new Result(GoldClass.INCONSISTENT, "SITE_EXACT_TEXT_MISMATCH",
                        "字面整串不等：" + rt + " vs " + at + "；编码 " + rc + " vs " + ac);
            }
            if (rc == null || ac == null || !rc.equals(ac)) {
                return new Result(GoldClass.INCONSISTENT, "SITE_EXACT_MISMATCH",
                        "整串未命中词表或编码不等：" + rt + " vs " + at);
            }
            Double rMm = SizeNormalizer.toMillimeters(r.sizeValue(), r.sizeUnit());
            Double aMm = SizeNormalizer.toMillimeters(a.sizeValue(), a.sizeUnit());
            if (rMm == null || aMm == null) {
                return new Result(GoldClass.INCONSISTENT, "SIZE_MISSING", "任一侧尺寸缺失，基线判不一致");
            }
            double diff = Math.abs(rMm - aMm);
            if (diff > DEFAULT_TOLERANCE_MM) {
                return new Result(GoldClass.INCONSISTENT, "SIZE_MISMATCH",
                        "尺寸差 " + round(diff) + "mm 超出基线固定容差 " + DEFAULT_TOLERANCE_MM + "mm");
            }
            if (reason.length() > 0) {
                reason.append("；");
            }
            reason.append("第").append(i + 1).append("对：部位编码 ").append(rc)
                    .append("，尺寸差 ").append(round(diff)).append("mm");
        }
        String tail = in.toleranceConfigured()
                ? "" : "；基线无视「容差未配置」，私自套用 " + DEFAULT_TOLERANCE_MM + "mm 默认值";
        return new Result(GoldClass.CONSISTENT, "MATCHED", reason + tail);
    }

    private static String safe(String s) {
        return s == null ? "(空)" : s;
    }

    private static double round(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
