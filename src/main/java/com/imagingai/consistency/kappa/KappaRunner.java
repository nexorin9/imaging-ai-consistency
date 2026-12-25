package com.imagingai.consistency.kappa;

import com.imagingai.consistency.gold.GoldCase;

import java.util.ArrayList;
import java.util.List;

/** 从金标准夹具读两份标注，算 Kappa 并收集分歧条目。 */
public final class KappaRunner {

    public KappaReport run(GoldCase.Fixture fixture) {
        KappaResult result = CohenKappa.calculate(fixture.cases());
        List<KappaReport.Disagreement> disagreements = new ArrayList<>();
        for (GoldCase c : fixture.cases()) {
            if (c.primaryVerdict() == null || c.secondaryVerdict() == null
                    || !c.primaryVerdict().equals(c.secondaryVerdict())) {
                disagreements.add(new KappaReport.Disagreement(
                        c.caseId(), c.primaryVerdict(), c.primaryBasis(),
                        c.secondaryVerdict(), c.secondaryBasis(),
                        c.adjudicatedVerdict(), c.adjudicator(), c.adjudicatedAt()));
            }
        }
        return new KappaReport(result, disagreements);
    }
}
