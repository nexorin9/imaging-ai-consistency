package com.imagingai.consistency.metrics;

/** 部位 / 尺寸 / 数量单项一致率：只统计该维度可比的结论。 */
public record DimensionRate(String dimension, int consistent, int inconsistent, int comparable, Double rate) {

    public static DimensionRate of(String dimension, int consistent, int comparable) {
        int inconsistent = comparable - consistent;
        return new DimensionRate(dimension, consistent, inconsistent, comparable,
                comparable == 0 ? null : (double) consistent / comparable);
    }
}
