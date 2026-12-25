package com.imagingai.consistency.metrics;

/**
 * 混淆矩阵与四个口径的定义（写死，不允许调用方另解）。
 *
 * <p>二分类口径：CONSISTENT=阳性预测；PARTIAL / INCONSISTENT=阴性预测。
 * 金标准 REJECT 或产品 NEEDS_REVIEW / REJECTED / LISTED_SEPARATELY 一律进拒判，不进四格。</p>
 */
public record ConfusionMatrix(int tp, int fp, int tn, int fn, int rejected) {

    public int total() {
        return tp + fp + tn + fn;
    }

    public Double sensitivity() {
        return ratio(tp, tp + fn);
    }

    public Double specificity() {
        return ratio(tn, tn + fp);
    }

    public Double rejectRate(int plannedCount) {
        return plannedCount <= 0 ? null : (double) rejected / plannedCount;
    }

    public String definitions() {
        return "CONSISTENT=阳性预测，PARTIAL/INCONSISTENT=阴性预测; "
                + "TP=金标准一致且产品判一致; FP=金标准不一致且产品判一致; "
                + "TN=金标准不一致且产品判不一致; FN=金标准一致且产品判不一致; "
                + "拒判单独计数; 敏感度=TP/(TP+FN); 特异度=TN/(TN+FP); 拒判率=拒判数/计划抽查例数";
    }

    private static Double ratio(int numerator, int denominator) {
        return denominator == 0 ? null : (double) numerator / denominator;
    }
}
