package com.imagingai.consistency.binding;

import com.imagingai.consistency.model.OverallVerdict;

import java.util.ArrayList;
import java.util.List;

/**
 * 绑定结果的分流口径：已取数 / 未取数 / 需人工判定 / 整批作废。
 *
 * <p>「未取数」与「需人工判定」都不计入不一致；整批作废会覆盖该批一致率。</p>
 */
public record BindingOutcome(
        FetchBucket bucket,
        OverallVerdict verdict,
        String reasonCode,
        String note,
        List<CandidateView> candidates) {

    public enum FetchBucket {
        FETCHED("已取数"),
        NOT_FETCHED("未取数"),
        NEEDS_REVIEW("需人工判定"),
        BATCH_INVALID("整批作废");

        private final String label;

        FetchBucket(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public BindingOutcome {
        candidates = candidates == null ? List.of() : List.copyOf(candidates);
    }

    /** 是否进入「不一致」计数：绑定阶段绝不产生不一致结论。 */
    public boolean countsAsInconsistency() {
        return verdict == OverallVerdict.INCONSISTENT;
    }

    public static BindingOutcome from(BindingResult result) {
        if (result.bound()) {
            return new BindingOutcome(FetchBucket.FETCHED, null, null,
                    "按 " + result.usedKey().label() + " 唯一绑定", List.of());
        }
        List<CandidateView> candidates = new ArrayList<>();
        result.reportCandidates().forEach(ref -> candidates.add(CandidateView.of(ref)));
        result.aiCandidates().forEach(ref -> candidates.add(CandidateView.of(ref)));

        return switch (result.reasonCode() == null ? "" : result.reasonCode()) {
            case "BINDING_AMBIGUOUS" -> new BindingOutcome(FetchBucket.NEEDS_REVIEW,
                    OverallVerdict.NEEDS_REVIEW, "BINDING_AMBIGUOUS",
                    result.reason() + "；候选全部列出，由人工裁决", candidates);
            case "BINDING_NO_CANDIDATE" -> noCandidate(result, candidates);
            case "BINDING_MISMATCH" -> new BindingOutcome(FetchBucket.BATCH_INVALID,
                    null, "BINDING_MISMATCH",
                    result.reason() + "；该批一致率作废，不报精确数", candidates);
            case "AI_TRACE_INCOMPLETE" -> new BindingOutcome(FetchBucket.NEEDS_REVIEW,
                    OverallVerdict.NEEDS_REVIEW, "AI_TRACE_INCOMPLETE",
                    result.reason(), candidates);
            default -> new BindingOutcome(FetchBucket.NEEDS_REVIEW,
                    OverallVerdict.NEEDS_REVIEW,
                    result.reasonCode() == null ? "BINDING_KEY_UNAVAILABLE" : result.reasonCode(),
                    result.reason(), candidates);
        };
    }

    private static BindingOutcome noCandidate(BindingResult result, List<CandidateView> candidates) {
        boolean reportAbsent = result.reportCandidates().isEmpty();
        boolean aiAbsent = result.aiCandidates().isEmpty();
        String code;
        String note;
        if (reportAbsent && aiAbsent) {
            code = "REPORT_ABSENT";
            note = "RIS 报告与 AI 标注均缺席，计入未取数（同时适用 AI_ANNOTATION_ABSENT）";
        } else if (reportAbsent) {
            code = "REPORT_ABSENT";
            note = "RIS 报告缺席，计入未取数，不计入不一致";
        } else if (aiAbsent) {
            code = "AI_ANNOTATION_ABSENT";
            note = "AI 标注缺席，计入未取数，不计入不一致";
        } else {
            code = "BINDING_NO_CANDIDATE";
            note = result.reason() + "；计入未取数，不计入不一致";
        }
        return new BindingOutcome(FetchBucket.NOT_FETCHED, null, code, note, candidates);
    }
}
