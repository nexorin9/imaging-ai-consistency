package com.imagingai.consistency.compare;

import com.imagingai.consistency.model.Verdict;

import java.util.ArrayList;
import java.util.List;

/**
 * 台账自动写回边界：命中危急值的结论一律排除，须人工处理后再写。
 *
 * <p>产品只提示「须走院内危急值报告流程」，不代发、不通知患者、不推进临床状态。</p>
 */
public final class LedgerWritePolicy {

    private LedgerWritePolicy() {
    }

    public static List<Verdict> autoWriteCandidates(List<Verdict> verdicts) {
        List<Verdict> out = new ArrayList<>();
        if (verdicts == null) {
            return out;
        }
        for (Verdict v : verdicts) {
            if (v == null || !v.overall().isComparable()) {
                continue;
            }
            if ("CRITICAL_VALUE_HIT".equals(v.reasonCode())) {
                continue;
            }
            if (CriticalValueDetector.hit(v.reportEvidence()) || CriticalValueDetector.hit(v.aiEvidence())) {
                continue;
            }
            out.add(v);
        }
        return out;
    }

    public static boolean allowed(Verdict verdict) {
        return verdict != null && autoWriteCandidates(List.of(verdict)).contains(verdict);
    }
}
