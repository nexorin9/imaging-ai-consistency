package com.imagingai.consistency.binding;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 批次评估表的状态位与消息卡片负载。
 *
 * <p>只要批次内出现一例绑定错配（两侧标识指向不同检查），该批一致率标记「作废」，
 * 评估表行与 IM 卡片都带显著提示；不能带着一条错配报出看似精确的一致率。</p>
 */
public record BatchAssessment(
        String batchId,
        boolean invalidated,
        String consistencyRate,
        String reasonCode,
        String warning,
        List<String> mismatchedCases) {

    public static final String BATCH_INVALID_REASON = "BINDING_MISMATCH_BATCH_INVALID";

    public BatchAssessment {
        mismatchedCases = mismatchedCases == null ? List.of() : List.copyOf(mismatchedCases);
    }

    public static BatchAssessment of(String batchId, List<BindingOutcome> outcomes,
                                     int comparableCount, int consistentCount) {
        List<String> mismatches = new ArrayList<>();
        for (BindingOutcome outcome : outcomes == null ? List.<BindingOutcome>of() : outcomes) {
            if (outcome.bucket() == BindingOutcome.FetchBucket.BATCH_INVALID) {
                mismatches.add(outcome.note());
            }
        }
        boolean invalidated = !mismatches.isEmpty();
        String rate = invalidated ? "作废" : rate(comparableCount, consistentCount);
        String warning = invalidated
                ? "【整批作废】批次内存在 " + mismatches.size() + " 例绑定错配；一致率不报数，需人工裁决后重跑"
                : "";
        return new BatchAssessment(batchId, invalidated, rate,
                invalidated ? BATCH_INVALID_REASON : null, warning, mismatches);
    }

    private static String rate(int comparable, int consistent) {
        if (comparable <= 0) {
            return "0.0%（分母 0）";
        }
        return String.format(Locale.ROOT, "%.1f%%（%d/%d）",
                consistent * 100.0 / comparable, consistent, comparable);
    }

    /** 评估表里的批次状态行：无论是否作废都占一行，评审方一眼能看到。 */
    public String evaluationRow() {
        return String.join(",",
                safe(batchId), safe(consistencyRate), safe(reasonCode), safe(warning));
    }

    /** 消息卡片负载：标题与正文都带作废提示，不输出空结论卡片。 */
    public String cardJson() {
        String title = invalidated ? "【整批作废】一致率不可用" : "批次一致率";
        return "{\"title\":\"" + escape(title)
                + "\",\"batch_id\":\"" + escape(batchId)
                + "\",\"rate\":\"" + escape(consistencyRate)
                + "\",\"reason_code\":\"" + escape(reasonCode)
                + "\",\"warning\":\"" + escape(warning) + "\"}";
    }

    private static String safe(String value) {
        return value == null || value.isBlank() ? "" : value;
    }

    private static String escape(String value) {
        return safe(value).replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
