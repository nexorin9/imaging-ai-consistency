package com.imagingai.consistency.metrics;

/**
 * 分母构成表：已判定 + 拒判 + 未取数 = 计划抽查例数。
 */
public record DenominatorBreakdown(int planned, int decided, int rejected, int notFetched) {

    public static DenominatorBreakdown of(int planned, int decided, int rejected, int notFetched) {
        DenominatorBreakdown b = new DenominatorBreakdown(planned, decided, rejected, notFetched);
        int sum = decided + rejected + notFetched;
        if (sum != planned) {
            throw new IllegalStateException("分母构成三段之和 " + sum + " ≠ 分母 " + planned);
        }
        return b;
    }

    public String line() {
        return "planned=" + planned + " decided=" + decided
                + " rejected=" + rejected + " notFetched=" + notFetched;
    }
}
