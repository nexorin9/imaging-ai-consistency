package com.imagingai.consistency.compare;

import com.imagingai.consistency.model.DimensionVerdict;

/**
 * 尺寸比较器（规则 R6）：单位归一到 mm 后，按绝对 / 相对双口径比较。
 *
 * <p>口径选择：绝对优先、相对兜底；两者都配时取较严者（两侧都满足才算一致），
 * 并把「用了哪个口径 + 阈值原值」写进结果供第三方复算。未配置 → 拒判
 * （原因码 TOLERANCE_NOT_CONFIGURED），不出一致也不出不一致。</p>
 */
public final class SizeComparator {

    public static final String TOLERANCE_NOT_CONFIGURED = "TOLERANCE_NOT_CONFIGURED";
    public static final String UNIT_NOT_NORMALIZABLE = "UNIT_NOT_NORMALIZABLE";

    /** 一次尺寸比较的结果。 */
    public record Result(DimensionVerdict verdict, String reasonCode,
                         String usedCriteria, String thresholdOriginal, Double diffMm) {
    }

    /** 比较两侧尺寸（原始数值 + 单位 + 配置）。 */
    public Result compare(Double reportValue, String reportUnit,
                          Double aiValue, String aiUnit, ToleranceConfig config) {
        if (config == null || !config.isConfigured()) {
            return new Result(DimensionVerdict.NEEDS_REVIEW, TOLERANCE_NOT_CONFIGURED,
                    "未配置", "abs=null,rel=null", null);
        }
        Double rMm = SizeNormalizer.toMillimeters(reportValue, reportUnit, config.mmPerPixel());
        Double aMm = SizeNormalizer.toMillimeters(aiValue, aiUnit, config.mmPerPixel());
        if (rMm == null || aMm == null) {
            // 缺尺寸或单位无法归一 → 不可比（区分于「未配置」的拒判）
            return new Result(DimensionVerdict.NOT_COMPARABLE, UNIT_NOT_NORMALIZABLE,
                    "单位归一失败", "mmPerPixel=" + config.mmPerPixel(), null);
        }

        double diff = Math.abs(rMm - aMm);
        double diffRounded = Math.round(diff * 1000.0) / 1000.0;
        String threshold = "abs=" + config.sizeToleranceMm() + ",rel=" + config.sizeToleranceRatio();

        boolean absOk = true;
        boolean absUsed = false;
        if (config.sizeToleranceMm() != null) {
            absUsed = true;
            absOk = diff <= config.sizeToleranceMm();
        }
        boolean relOk = true;
        boolean relUsed = false;
        if (config.sizeToleranceRatio() != null) {
            relUsed = true;
            double baseline = Math.max(Math.abs(rMm), Math.abs(aMm));
            double allowed = baseline * config.sizeToleranceRatio();
            relOk = diff <= allowed;
        }

        boolean consistent;
        String criteria;
        if (absUsed && relUsed) {
            // 都配取较严者：两侧口径都满足才算一致
            consistent = absOk && relOk;
            criteria = "ABS_AND_REL_STRICTER";
        } else if (absUsed) {
            consistent = absOk;
            criteria = "ABS_ONLY";
        } else {
            consistent = relOk;
            criteria = "REL_ONLY";
        }

        DimensionVerdict verdict = consistent ? DimensionVerdict.CONSISTENT : DimensionVerdict.INCONSISTENT;
        return new Result(verdict, consistent ? "MATCHED" : "SIZE_MISMATCH",
                criteria, threshold, diffRounded);
    }
}
