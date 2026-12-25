package com.imagingai.consistency.metrics;

/**
 * 分项一致率归因：维度率与总一致率的差值，以及差值落到哪一类结论。
 */
public record DimensionAttribution(String dimension, Double rate, Double differenceFromOverall, String attribution) {

    public static DimensionAttribution of(DimensionRate dimensionRate, Double overallRate) {
        if (dimensionRate.rate() == null || overallRate == null) {
            return new DimensionAttribution(dimensionRate.dimension(), null, null,
                    "该维度无可比项或总一致率未出数，归入拒判/未取数，不参与差值归因");
        }
        double diff = dimensionRate.rate() - overallRate;
        String attribution;
        if (dimensionRate.inconsistent() > 0 && diff < 0) {
            attribution = "低于总一致率，差值归因到「" + dimensionRate.dimension() + "不一致」结论";
        } else if (diff > 0) {
            attribution = "高于总一致率，差值归因到其他维度的不一致或拒判项";
        } else {
            attribution = "与总一致率持平，无分项归因差异";
        }
        return new DimensionAttribution(dimensionRate.dimension(), dimensionRate.rate(), diff, attribution);
    }
}
