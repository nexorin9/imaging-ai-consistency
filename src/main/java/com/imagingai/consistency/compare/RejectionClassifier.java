package com.imagingai.consistency.compare;

import com.imagingai.consistency.model.Anchor;
import com.imagingai.consistency.model.Verdict;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 拒判分类器：把六类「判不了」统一成带原因码、说明文案与原文锚点的条目。
 *
 * <p>拒判只进「需人工判定」清单与「判不了」清单，不进不一致分子，也不静默进分母。</p>
 */
public final class RejectionClassifier {

    /** 一条拒判记录：原因码 + 说明 + 原文锚点（必要时用绑定候选清单作代理锚点）。 */
    public record Rejection(
            String batchId,
            String verdictId,
            RejectReason reason,
            String note,
            String rawText,
            Anchor anchor) {

        public String anchorRef() {
            return anchor == null ? "-" : anchor.toString();
        }
    }

    private RejectionClassifier() {
    }

    public static Rejection of(RejectReason reason, String note, String rawText, Anchor anchor) {
        if (reason == null) {
            throw new IllegalArgumentException("拒判原因码不能为空");
        }
        String raw = rawText == null || rawText.isBlank() ? reason.label() : rawText;
        Anchor a = anchor == null ? new Anchor("unspecified", 0, 0, raw.length()) : anchor;
        return new Rejection(null, null, reason,
                note == null || note.isBlank() ? reason.note() : note, raw, a);
    }

    /** 从一条结论判定拒判：先看已登记原因码，再查危急值描述。 */
    public static Optional<Rejection> fromVerdict(Verdict verdict) {
        if (verdict == null) {
            return Optional.empty();
        }
        String raw = firstNonBlank(verdict.reportEvidence(), verdict.aiEvidence(), verdict.note());
        raw = raw == null ? verdict.overall().label() : raw;
        Anchor anchor = anchorOf(verdict, raw);

        RejectReason mapped = RejectReason.fromCode(verdict.reasonCode());
        RejectReason reason = mapped != null ? mapped
                : CriticalValueDetector.hit(raw) ? RejectReason.CRITICAL_VALUE_HIT : null;
        if (reason == null) {
            return Optional.empty();
        }
        Rejection r = of(reason, reason.note(), raw, anchor);
        return Optional.of(new Rejection(
                verdict.batchId(), verdict.verdictId(), r.reason(), r.note(), r.rawText(), r.anchor()));
    }

    /** 一批结论里的全部拒判，供清单产物落盘。 */
    public static List<Rejection> fromBatch(List<Verdict> verdicts) {
        List<Rejection> out = new ArrayList<>();
        if (verdicts == null) {
            return out;
        }
        for (Verdict v : verdicts) {
            fromVerdict(v).ifPresent(out::add);
        }
        return out;
    }

    public static Rejection bindingAmbiguous(String detail) {
        String raw = detail == null || detail.isBlank() ? "绑定候选清单" : detail;
        return of(RejectReason.BINDING_AMBIGUOUS, RejectReason.BINDING_AMBIGUOUS.note(), raw,
                new Anchor("binding-candidates", 1, 0, raw.length()));
    }

    public static Rejection toleranceNotConfigured(String detail) {
        String raw = detail == null || detail.isBlank() ? "sizeToleranceMm 未配置" : detail;
        return of(RejectReason.TOLERANCE_NOT_CONFIGURED,
                RejectReason.TOLERANCE_NOT_CONFIGURED.note(), raw,
                new Anchor("tolerance-config", 1, 0, raw.length()));
    }

    private static Anchor anchorOf(Verdict v, String raw) {
        String source = firstNonBlank(v.reportSource(), v.aiSource(), "verdict");
        Integer line = v.reportLine() != null ? v.reportLine() : v.aiLine();
        int lineNo = line == null ? 0 : line;
        return new Anchor(source, lineNo, 0, raw.length());
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
