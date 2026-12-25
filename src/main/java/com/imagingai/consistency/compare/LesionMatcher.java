package com.imagingai.consistency.compare;

import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.model.Anchor;
import com.imagingai.consistency.model.ReportFinding;
import com.imagingai.consistency.parse.SiteSynonyms;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 多病灶集合最大匹配配对（id25）。
 *
 * <p>报告与 AI 标注都是集合，顺序无意义。先用稳定规范键排序，再跑匈牙利最小代价匹配，
 * 保证同一组输入打乱顺序后配对结果逐条相等。代价：部位精确同码同侧 0；同义/同区域小额；
 * 未识别较高；部位不同大额；尺寸差作为次级代价且幅度小于部位最小档差。</p>
 */
public final class LesionMatcher {

    public static final double SITE_EXACT = 0;
    public static final double SITE_SYNONYM = 100;
    public static final double SITE_UNKNOWN = 1000;
    public static final double SITE_DIFFERENT = 10000;

    private final SiteSynonyms synonyms;

    public LesionMatcher(SiteSynonyms synonyms) {
        this.synonyms = Objects.requireNonNull(synonyms, "部位同义词表不能为空");
    }

    public static LesionMatcher createDefault() {
        return new LesionMatcher(SiteSynonyms.loadDefault());
    }

    /** 一对配对及其代价。 */
    public record Pair(ReportFinding report, AiAnnotation ai, double cost) {
    }

    /** 配对结果：配对集 + 两侧未配对集（都已按规范键排序）。 */
    public record Result(List<Pair> pairs, List<ReportFinding> reportUnpaired, List<AiAnnotation> aiUnpaired) {
        public Result {
            pairs = List.copyOf(pairs);
            reportUnpaired = List.copyOf(reportUnpaired);
            aiUnpaired = List.copyOf(aiUnpaired);
        }
    }

    public Result match(List<ReportFinding> reports, List<AiAnnotation> annotations) {
        List<ReportFinding> rs = new ArrayList<>(reports == null ? List.of() : reports);
        List<AiAnnotation> as = new ArrayList<>(annotations == null ? List.of() : annotations);
        rs.sort(Comparator.comparing(LesionMatcher::reportKey));
        as.sort(Comparator.comparing(LesionMatcher::aiKey));

        boolean swapped = rs.size() > as.size();
        int n = Math.min(rs.size(), as.size());
        int m = Math.max(rs.size(), as.size());
        double[][] cost = new double[n][m];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < m; j++) {
                // 行始终是较小侧：未交换时行=报告，交换后行=AI；列始终是另一侧。
                cost[i][j] = swapped ? pairCost(rs.get(j), as.get(i)) : pairCost(rs.get(i), as.get(j));
            }
        }
        int[] assign = hungarian(cost, n, m);

        List<Pair> pairs = new ArrayList<>();
        boolean[] aiMatched = new boolean[as.size()];
        boolean[] reportMatched = new boolean[rs.size()];
        for (int i = 0; i < n; i++) {
            if (assign[i] < 0 || assign[i] >= m) {
                continue;
            }
            ReportFinding rf = swapped ? rs.get(assign[i]) : rs.get(i);
            AiAnnotation ai = swapped ? as.get(i) : as.get(assign[i]);
            int ri = rs.indexOf(rf);
            int aiIdx = as.indexOf(ai);
            if (ri < 0 || aiIdx < 0 || reportMatched[ri] || aiMatched[aiIdx]) {
                continue;
            }
            reportMatched[ri] = true;
            aiMatched[aiIdx] = true;
            pairs.add(new Pair(rf, ai, pairCost(rf, ai)));
        }
        pairs.sort(Comparator.comparing((Pair p) -> reportKey(p.report())).thenComparing(p -> aiKey(p.ai())));

        List<ReportFinding> reportLeft = new ArrayList<>();
        for (int i = 0; i < rs.size(); i++) {
            if (!reportMatched[i]) {
                reportLeft.add(rs.get(i));
            }
        }
        List<AiAnnotation> aiLeft = new ArrayList<>();
        for (int i = 0; i < as.size(); i++) {
            if (!aiMatched[i]) {
                aiLeft.add(as.get(i));
            }
        }
        return new Result(pairs, reportLeft, aiLeft);
    }

    /** 配对代价：部位主代价 + 尺寸次级代价。 */
    public double pairCost(ReportFinding r, AiAnnotation a) {
        return siteCost(r, a) + sizeCost(r, a);
    }

    private double siteCost(ReportFinding r, AiAnnotation a) {
        SiteSynonyms.Match rm = synonyms.normalize(r.siteText());
        SiteSynonyms.Match am = synonyms.normalize(a.siteText());
        if (synonyms.sameSite(rm, am)) {
            return SITE_EXACT;
        }
        if (rm.recognized() && am.recognized()) {
            boolean sameCode = Objects.equals(rm.code(), am.code());
            boolean sameRegion = Objects.equals(rm.region(), am.region());
            boolean sameSide = Objects.equals(rm.side(), am.side());
            // 同码（含坏词表左右误配）或同区域且同侧 → 小额；左右相反即使同区域也算不同部位。
            return sameCode || (sameRegion && sameSide) ? SITE_SYNONYM : SITE_DIFFERENT;
        }
        return SITE_UNKNOWN;
    }

    private static double sizeCost(ReportFinding r, AiAnnotation a) {
        Double rm = SizeNormalizer.toMillimeters(r.sizeValue(), r.sizeUnit());
        Double am = SizeNormalizer.toMillimeters(a.sizeValue(), a.sizeUnit());
        if (rm == null && am == null) {
            return 0;
        }
        if (rm == null || am == null) {
            return 25; // 一侧没写尺寸：弱惩罚，远小于部位差异
        }
        return Math.min(Math.abs(rm - am), 50); // 次级代价封顶，永不盖过部位主代价
    }

    /** 矩形匈牙利算法：行数为较小侧，求每行唯一列的最小总代价。 */
    private static int[] hungarian(double[][] cost, int n, int m) {
        if (n == 0) {
            return new int[0];
        }
        double inf = Double.MAX_VALUE / 4;
        double[] u = new double[n + 1];
        double[] v = new double[m + 1];
        int[] p = new int[m + 1];
        int[] way = new int[m + 1];

        for (int i = 1; i <= n; i++) {
            p[0] = i;
            int j0 = 0;
            double[] minv = new double[m + 1];
            java.util.Arrays.fill(minv, inf);
            boolean[] used = new boolean[m + 1];
            do {
                used[j0] = true;
                int i0 = p[j0];
                int j1 = 0;
                double delta = inf;
                for (int j = 1; j <= m; j++) {
                    if (used[j]) {
                        continue;
                    }
                    double cur = cost[i0 - 1][j - 1] - u[i0] - v[j];
                    if (cur < minv[j]) {
                        minv[j] = cur;
                        way[j] = j0;
                    }
                    if (minv[j] < delta) {
                        delta = minv[j];
                        j1 = j;
                    }
                }
                for (int j = 0; j <= m; j++) {
                    if (used[j]) {
                        u[p[j]] += delta;
                        v[j] -= delta;
                    } else {
                        minv[j] -= delta;
                    }
                }
                j0 = j1;
            } while (p[j0] != 0);

            do {
                int j1 = way[j0];
                p[j0] = p[j1];
                j0 = j1;
            } while (j0 != 0);
        }

        int[] assign = new int[n];
        java.util.Arrays.fill(assign, -1);
        for (int j = 1; j <= m; j++) {
            if (p[j] > 0) {
                assign[p[j] - 1] = j - 1;
            }
        }
        return assign;
    }

    /** 稳定规范键：输入打乱后排序结果不变，重复元素视为等价。 */
    public static String reportKey(ReportFinding r) {
        return String.join("|",
                safe(r.examNo()), safe(r.siteText()), safe(r.siteCode()),
                String.valueOf(r.sizeValue()), safe(r.sizeUnit()),
                String.valueOf(r.quantity()), String.valueOf(r.quantityIndeterminate()),
                safe(r.rawText()), anchorKey(r.anchor()));
    }

    /** 稳定规范键（AI 侧）。 */
    public static String aiKey(AiAnnotation a) {
        return String.join("|",
                safe(a.examNo()), safe(a.siteText()), safe(a.siteCode()),
                String.valueOf(a.sizeValue()), safe(a.sizeUnit()),
                String.valueOf(a.quantity()), String.valueOf(a.quantityIndeterminate()),
                safe(a.modelVersion()), safe(a.deliveryBatch()),
                safe(a.rawText()), anchorKey(a.anchor()));
    }

    private static String anchorKey(Anchor anchor) {
        if (anchor == null) {
            return "";
        }
        return anchor.source() + ":" + anchor.line() + ":" + anchor.charStart() + ":" + anchor.charEnd();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
