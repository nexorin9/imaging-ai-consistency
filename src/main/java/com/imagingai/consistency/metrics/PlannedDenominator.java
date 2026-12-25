package com.imagingai.consistency.metrics;

/**
 * 分母唯一来源：批次下达指令里的计划抽查例数。
 *
 * <p>不允许用已取回数、已判定数或实际判定数替代；调用方必须显式给出来源说明。</p>
 */
public record PlannedDenominator(int value, String source) {

    public PlannedDenominator {
        if (value < 0) {
            throw new IllegalArgumentException("计划抽查例数不能为负");
        }
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("分母必须写明来源（下达指令）");
        }
    }

    public static PlannedDenominator fromOrder(int value, String orderRef) {
        return new PlannedDenominator(value, "下达指令:" + orderRef);
    }
}
