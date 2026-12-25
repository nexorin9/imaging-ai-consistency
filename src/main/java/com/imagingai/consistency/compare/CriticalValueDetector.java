package com.imagingai.consistency.compare;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 危急值双重检测（拒判第六类）：关键词命中 + 本院配置的数值阈值命中。
 *
 * <p>只识别命中并提示走院内危急值报告流程，不给诊断、不给处置建议、不代发、
 * 不自动通知患者、不推进临床状态。显式否定（「无危急值」）不命中。</p>
 */
public final class CriticalValueDetector {

    private static final List<String> MARKERS = List.of(
            "危急值", "危机值", "危急", "病危", "立即报告", "紧急通知", "报警");

    private static final List<String> NEGATIONS = List.of(
            "无危急值", "未见危急值", "非危急值", "无危急", "未见危急", "无危机值");

    private CriticalValueDetector() {
    }

    /** 兼容入口：仅按关键词判断，不使用数值阈值。 */
    public static boolean hit(String text) {
        return keywordEvidence(text) != null;
    }

    /** 双重检测：关键词优先；未命中关键词再按本院配置阈值逐条查。 */
    public static Optional<CriticalHit> detect(List<CriticalValueRule> rules, String... texts) {
        String joined = join(texts);
        String keyword = keywordEvidence(joined);
        if (keyword != null) {
            return Optional.of(new CriticalHit(CriticalHitKind.KEYWORD, "危急值描述", keyword,
                    "关键词命中：" + keyword));
        }
        if (rules != null) {
            for (CriticalValueRule rule : rules) {
                Pattern pattern = Pattern.compile(
                        Pattern.quote(rule.metric()) + "\\s*[:：]?\\s*(-?\\d+(?:\\.\\d+)?)",
                        Pattern.CASE_INSENSITIVE);
                Matcher matcher = pattern.matcher(joined);
                while (matcher.find()) {
                    double value;
                    try {
                        value = Double.parseDouble(matcher.group(1));
                    } catch (NumberFormatException e) {
                        continue;
                    }
                    if (rule.outOfRange(value)) {
                        return Optional.of(new CriticalHit(
                                CriticalHitKind.NUMERIC_THRESHOLD, rule.label(), matcher.group(),
                                "数值 " + value + " 超出配置区间 [" + rule.lower() + "," + rule.upper() + "]"));
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static String keywordEvidence(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String normalized = text.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        for (String negation : NEGATIONS) {
            normalized = normalized.replace(negation, "");
        }
        for (String marker : MARKERS) {
            if (normalized.contains(marker)) {
                return marker;
            }
        }
        return null;
    }

    private static String join(String[] texts) {
        if (texts == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String text : texts) {
            if (text != null && !text.isBlank()) {
                if (sb.length() > 0) {
                    sb.append(" | ");
                }
                sb.append(text);
            }
        }
        return sb.toString();
    }
}
