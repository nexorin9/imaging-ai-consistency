package com.imagingai.consistency.gold;

import java.util.List;

/** 三个数的写死口径：precision / recall / 该拒判而拒对的比例。 */
public record GoldMetrics(int tp, int fp, int fn, int tn,
                          int expectedReject, int rejectedRight,
                          double precision, double recall, double rejectRate,
                          List<String> definitions) {

    public static GoldMetrics of(int tp, int fp, int fn, int tn, int expectedReject, int rejectedRight) {
        return new GoldMetrics(tp, fp, fn, tn, expectedReject, rejectedRight,
                ratio(tp, tp + fp), ratio(tp, tp + fn), ratio(rejectedRight, expectedReject),
                List.of(
                        "阳性=期望一致(CONSISTENT)；阴性=期望不一致(PARTIAL/INCONSISTENT)",
                        "precision=TP/(TP+FP)",
                        "recall=TP/(TP+FN)",
                        "拒判率=该拒判且拒对数/期望拒判或需人工判定数",
                        "LISTED_SEPARATELY 归拒判类，不进不一致"));
    }

    private static double ratio(int numerator, int denominator) {
        return denominator == 0 ? 0.0 : (double) numerator / denominator;
    }
}
