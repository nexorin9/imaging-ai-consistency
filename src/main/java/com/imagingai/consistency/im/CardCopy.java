package com.imagingai.consistency.im;

import com.imagingai.consistency.adapter.ErrorCatalog;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** 三变体卡片的院内口语文案表：不写研发黑话，错误码旁写明「该找谁」。 */
public final class CardCopy {

    public static final String INSTRUCTION_TITLE = "请确认这批抽查范围";
    public static final String DAILY_TITLE = "今天的一致性评估跑批情况";
    public static final String ALERT_TITLE = "这批有一处需要人工处理";

    private static final Pattern JARGON = Pattern.compile(
            "(?i)\\b(API|SDK|JSON|HTTP|payload|webhook|endpoint|schema|token|TODO|TBD|stub|mock|"
                    + "placeholder|Phase|refactor|bug|null|stack|regex|classpath|JVM)\\b|待补(?!偿)|以后再加");

    private CardCopy() {
    }

    public static String instructionBody(String modelName, String modelVersion, int plannedExams,
                                         String scopeSummary) {
        return "模型：" + modelName + " " + modelVersion
                + "；计划抽查 " + plannedExams + " 例；范围：" + scopeSummary
                + "。确认无误就开始取数，需要改范围请点取消。";
    }

    public static String dailyBody(int fetchedRows, int compared, int confirmed, int failed,
                                   int degraded, int pending) {
        return "取回 " + fetchedRows + " 行，完成对拍 " + compared + " 例，人工已确认 " + confirmed
                + " 例，失败 " + failed + " 例，降级 " + degraded + " 例；还有 " + pending
                + " 条待处理，请点开评估表逐条复核。";
    }

    public static String alertBody(String batchId, String errorCode, int affectedCount) {
        return "批次 " + batchId + " 出现 " + errorCode + "，影响 " + affectedCount
                + " 条；该条未写回。处置：" + adviceOf(errorCode);
    }

    /** 错误码旁给一句「该找谁」：直接使用 ErrorCatalog 统一登记的建议。 */
    public static String adviceOf(String errorCode) {
        try {
            return ErrorCatalog.adviceOf(errorCode);
        } catch (IllegalArgumentException e) {
            return "信息科：先核对配置与院内系统连通性；未写回的不算完成，待补偿后重投";
        }
    }

    public static String ownerOf(String errorCode) {
        String advice = adviceOf(errorCode);
        int idx = advice.indexOf('：');
        return idx > 0 ? advice.substring(0, idx) : "信息科";
    }

    /** 扫描院内口语文案是否混入研发黑话与占位符。 */
    public static boolean containsJargon(String... copies) {
        if (copies == null) {
            return false;
        }
        for (String copy : copies) {
            if (copy != null && JARGON.matcher(copy).find()) {
                return true;
            }
        }
        return false;
    }

    public static String assertNoJargon(String... copies) {
        if (containsJargon(copies)) {
            for (String copy : copies) {
                if (copy == null) {
                    continue;
                }
                var matcher = JARGON.matcher(copy);
                if (matcher.find()) {
                    throw new IllegalArgumentException("卡片文案含研发黑话或占位符：" + copy
                            + "（命中 " + matcher.group().toLowerCase(Locale.ROOT) + "）");
                }
            }
        }
        return "OK";
    }

    public static List<String> copyFields() {
        return List.of(INSTRUCTION_TITLE, DAILY_TITLE, ALERT_TITLE);
    }
}
