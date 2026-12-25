package com.imagingai.consistency.kappa;

import java.util.List;

/** Kappa 报告：系数 + 实际/偶然一致率 + 供医务部裁定的分歧条目。 */
public record KappaReport(KappaResult result, List<Disagreement> disagreements) {

    public record Disagreement(
            String caseId,
            String primaryVerdict,
            String primaryBasis,
            String secondaryVerdict,
            String secondaryBasis,
            String adjudicatedVerdict,
            String adjudicator,
            String adjudicatedAt) {
    }

    public KappaReport {
        disagreements = List.copyOf(disagreements);
    }
}
