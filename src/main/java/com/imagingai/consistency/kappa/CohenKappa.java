package com.imagingai.consistency.kappa;

import com.imagingai.consistency.gold.GoldCase;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 四类判定的 Cohen's Kappa：po=实际一致率，pe=偶然一致率，κ=(po-pe)/(1-pe)。 */
public final class CohenKappa {

    /** 金标准采用的四类判定，顺序固定，报告与矩阵都按此顺序。 */
    public static final List<String> LABELS =
            List.of("CONSISTENT", "PARTIAL", "NEEDS_REVIEW", "LISTED_SEPARATELY");

    private CohenKappa() {
    }

    public static KappaResult calculate(List<GoldCase> cases) {
        Map<String, Integer> primary = zeroCounts();
        Map<String, Integer> secondary = zeroCounts();
        List<List<Integer>> confusion = new ArrayList<>();
        for (int i = 0; i < LABELS.size(); i++) {
            confusion.add(new ArrayList<>(java.util.Collections.nCopies(LABELS.size(), 0)));
        }
        int agreements = 0;
        for (GoldCase c : cases) {
            String p = requireLabel(c.primaryVerdict(), c.caseId(), "主标");
            String s = requireLabel(c.secondaryVerdict(), c.caseId(), "二标");
            primary.merge(p, 1, Integer::sum);
            secondary.merge(s, 1, Integer::sum);
            confusion.get(LABELS.indexOf(p)).set(LABELS.indexOf(s),
                    confusion.get(LABELS.indexOf(p)).get(LABELS.indexOf(s)) + 1);
            if (p.equals(s)) {
                agreements++;
            }
        }
        int total = cases.size();
        double po = total == 0 ? 1.0 : (double) agreements / total;
        double pe = 0.0;
        if (total > 0) {
            for (String label : LABELS) {
                pe += ((double) primary.get(label) / total) * ((double) secondary.get(label) / total);
            }
        }
        double kappa = Math.abs(1.0 - pe) < 1e-12 ? (po >= 1.0 ? 1.0 : 0.0) : (po - pe) / (1.0 - pe);
        return new KappaResult(LABELS, total, agreements, total - agreements,
                po, pe, kappa, primary, secondary, confusion);
    }

    private static Map<String, Integer> zeroCounts() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String label : LABELS) {
            counts.put(label, 0);
        }
        return counts;
    }

    private static String requireLabel(String value, String caseId, String role) {
        if (value == null || !LABELS.contains(value)) {
            throw new IllegalStateException(caseId + " 的" + role + "判定非法或超出四类：" + value);
        }
        return value;
    }
}
