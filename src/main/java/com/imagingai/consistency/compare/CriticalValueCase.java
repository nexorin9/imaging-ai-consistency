package com.imagingai.consistency.compare;

import com.imagingai.consistency.model.Anchor;
import com.imagingai.consistency.model.Verdict;

import java.util.List;
import java.util.Optional;

/** 一条进入单列清单的危急值命中结论。 */
public record CriticalValueCase(
        String batchId,
        String verdictId,
        CriticalHit hit,
        String evidence,
        Anchor anchor,
        String note) {

    /** 从已打标 CRITICAL_VALUE_HIT 的结论还原命中详情与锚点。 */
    public static Optional<CriticalValueCase> fromVerdict(Verdict v, List<CriticalValueRule> rules) {
        if (v == null || !"CRITICAL_VALUE_HIT".equals(v.reasonCode())) {
            return Optional.empty();
        }
        String evidence = firstNonBlank(v.reportEvidence(), v.aiEvidence(), v.note());
        evidence = evidence == null ? "危急值描述" : evidence;
        // 只扫原文证据：note 本身就含固定提示「须走院内危急值报告流程」，
        // 把它喂回检测器会把阈值命中误判成关键词命中。
        CriticalHit hit = CriticalValueDetector.detect(rules, v.reportEvidence(), v.aiEvidence())
                .orElseGet(() -> new CriticalHit(CriticalHitKind.KEYWORD, "危急值描述",
                        "危急值描述", "关键词命中"));
        String source = firstNonBlank(v.reportSource(), v.aiSource(), "verdict");
        Integer line = v.reportLine() != null ? v.reportLine() : v.aiLine();
        Anchor anchor = new Anchor(source, line == null ? 0 : line, 0, evidence.length());
        return Optional.of(new CriticalValueCase(
                v.batchId(), v.verdictId(), hit, evidence, anchor, CriticalHit.PROMPT));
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
