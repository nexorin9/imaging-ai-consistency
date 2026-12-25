package com.imagingai.consistency.compare;

/**
 * 一条本院配置的危急值数值阈值规则。
 *
 * <p>阈值不在产品里内置医学数值：由本院检验/影像科配置后生效。数值落在闭区间外即命中。</p>
 */
public record CriticalValueRule(
        String metric,
        String label,
        double lower,
        double upper,
        String unit) {

    public CriticalValueRule {
        if (metric == null || metric.isBlank()) {
            throw new IllegalArgumentException("危急值规则的 metric 不能为空");
        }
        if (lower > upper) {
            throw new IllegalArgumentException("危急值规则下界不能大于上界: " + metric);
        }
    }

    public boolean outOfRange(double value) {
        return value < lower || value > upper;
    }
}
