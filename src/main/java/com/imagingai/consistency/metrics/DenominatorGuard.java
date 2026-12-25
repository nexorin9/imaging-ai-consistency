package com.imagingai.consistency.metrics;

import java.util.ArrayList;
import java.util.List;

/**
 * 分母守护：锁死计划抽查例数；任何覆盖尝试都抛错并记审计。
 */
public final class DenominatorGuard {

    private final PlannedDenominator denominator;
    private final List<String> audit = new ArrayList<>();

    public DenominatorGuard(PlannedDenominator denominator) {
        if (denominator == null) {
            throw new IllegalArgumentException("分母不能为空");
        }
        this.denominator = denominator;
    }

    public int value() {
        return denominator.value();
    }

    public PlannedDenominator denominator() {
        return denominator;
    }

    /** 越界覆盖：已取回数不是分母。 */
    public void overrideWithFetched(int attempted) {
        attempt("FETCHED_COUNT", attempted);
    }

    /** 越界覆盖：已判定数不是分母。 */
    public void overrideWithDecided(int attempted) {
        attempt("DECIDED_COUNT", attempted);
    }

    /** 越界覆盖：实际判定数不是分母。 */
    public void overrideWithActual(int attempted) {
        attempt("ACTUAL_COUNT", attempted);
    }

    /** 审计轨迹的不可变副本。 */
    public List<String> auditTrail() {
        return List.copyOf(audit);
    }

    /** 分母构成校验：三段之和必须恒等于分母。 */
    public void verify(DenominatorBreakdown breakdown) {
        if (breakdown == null) {
            throw new IllegalArgumentException("分母构成表不能为空");
        }
        int sum = breakdown.decided() + breakdown.rejected() + breakdown.notFetched();
        if (sum != value()) {
            String message = "分母构成三段之和 " + sum + " ≠ 分母 " + value()
                    + "（" + breakdown.line() + "）";
            audit.add("BREAKDOWN_MISMATCH: " + message);
            throw new IllegalStateException(message);
        }
    }

    private void attempt(String source, int attempted) {
        String entry = "DENOMINATOR_OVERRIDE_BLOCKED source=" + source
                + " attempted=" + attempted + " locked=" + value()
                + " origin=" + denominator.source();
        audit.add(entry);
        throw new IllegalStateException(entry);
    }
}
