package com.imagingai.consistency.compare;

/**
 * 尺寸容差配置（规则 R6，经验推断项 —— 院内无量限文件，阈值须显式配置并写进产物）。
 *
 * <p>绝对容差 {@code sizeToleranceMm} 与相对容差 {@code sizeToleranceRatio} 至少一个非空才算「已配置」；
 * 二者都配时取较严者（见 SizeComparator）。缺配置一律判拒判，不用默认值糊过去。</p>
 */
public record ToleranceConfig(Double sizeToleranceMm, Double sizeToleranceRatio, Double mmPerPixel) {

    public ToleranceConfig {
        // 负数阈值无意义，归一为未配置
        if (sizeToleranceMm != null && sizeToleranceMm < 0) {
            sizeToleranceMm = null;
        }
        if (sizeToleranceRatio != null && sizeToleranceRatio < 0) {
            sizeToleranceRatio = null;
        }
    }

    /** 至少一个口径已配置。 */
    public boolean isConfigured() {
        return sizeToleranceMm != null || sizeToleranceRatio != null;
    }

    /** 只配绝对。 */
    public static ToleranceConfig absolute(double mm) {
        return new ToleranceConfig(mm, null, null);
    }

    /** 只配相对。 */
    public static ToleranceConfig relative(double ratio, Double mmPerPixel) {
        return new ToleranceConfig(null, ratio, mmPerPixel);
    }

    /** 双口径。 */
    public static ToleranceConfig both(double mm, double ratio, Double mmPerPixel) {
        return new ToleranceConfig(mm, ratio, mmPerPixel);
    }

    /** 未配置（触发拒判）。 */
    public static ToleranceConfig unconfigured() {
        return new ToleranceConfig(null, null, null);
    }
}
