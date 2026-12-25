package com.imagingai.consistency.im;

import com.imagingai.consistency.state.IdempotencyGuard;
import com.imagingai.consistency.state.StateStore;

import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 群消息中文指令解析：把「评估 CT 肺结节 AI v3.2，抽查 120 例」变成批次参数。
 *
 * <p>关键字段缺失、有多个模型候选 → 回询问卡让人补齐，不猜；
 * 计划例数低于 YY/T 1858—2022 口径下限（50 例）→ 回提示卡，不建批次。</p>
 */
public final class CommandParser {

    private static final Pattern VERSION = Pattern.compile("(?:[vV]\\s*|版本\\s*[:：]?)(\\d+(?:\\.\\d+)*)");
    private static final Pattern EXAMS = Pattern.compile("(?:抽查|计划|样本量|共)?\\s*(\\d+)\\s*(?:例|份|个检查|条)");
    private static final Pattern MODEL_CANDIDATE = Pattern.compile(
            "([A-Za-z]{1,4}\\s*[\\u4e00-\\u9fa5A-Za-z0-9\\s]{1,24}?AI)");
    private static final Pattern MODEL_CN = Pattern.compile(
            "评估\\s*([\\u4e00-\\u9fa5A-Za-z0-9\\s]{2,24}?)\\s*(?:[vV]\\d|版本|抽查|\\d+\\s*例|，|,|$)");
    private static final Pattern DATE_RANGE = Pattern.compile(
            "(\\d{4})[-/年](\\d{1,2})[-/月](\\d{1,2})日?\\s*(?:至|到|-|~)\\s*"
                    + "(\\d{4})[-/年](\\d{1,2})[-/月](\\d{1,2})日?");
    private static final List<String> SITE_TOKENS = List.of(
            "右下肺", "右上肺", "左上肺", "左下肺", "右肺下叶", "右肺上叶", "右肺中叶",
            "左肺下叶", "左肺上叶", "左肺中叶", "双肺", "全肺", "肺野", "纵隔", "胸膜", "支气管");

    private CommandParser() {
    }

    public static CommandOutcome parse(String message) {
        if (message == null || message.isBlank()) {
            return CommandOutcome.ask("群消息为空，未识别到抽查指令", List.of());
        }
        String normalized = message.replaceAll("\\s+", " ").trim();
        List<String> candidates = modelCandidates(normalized);
        if (candidates.size() > 1) {
            return CommandOutcome.ask("识别到多个模型候选：" + String.join("、", candidates)
                    + "，请指定其中一个", candidates);
        }
        String modelName = candidates.isEmpty() ? "" : candidates.get(0);
        if (modelName.isBlank()) {
            Matcher cn = MODEL_CN.matcher(normalized);
            if (cn.find()) {
                modelName = cn.group(1).trim();
            }
        }
        String version = versionOf(normalized);
        Integer planned = plannedOf(normalized);
        List<String> missing = new ArrayList<>();
        if (modelName.isBlank()) {
            missing.add("模型名");
        }
        if (version == null) {
            missing.add("模型版本");
        }
        if (planned == null) {
            missing.add("计划例数");
        }
        if (!missing.isEmpty()) {
            return CommandOutcome.ask("还缺：" + String.join("、", missing), candidates);
        }
        if (planned < CommandCard.MIN_PLANNED_EXAMS) {
            return CommandOutcome.belowMinimum(modelName, version, planned);
        }
        ParsedCommand command = new ParsedCommand(modelName, version, planned,
                siteScopeOf(normalized), dateFromOf(normalized), dateToOf(normalized), null);
        return new CommandOutcome(OutcomeStatus.READY, command,
                CardVariants.instruction("待确认", modelName, version, planned, command.scopeSummary()),
                "解析完成，等待确认下达");
    }

    /** 解析成功后按幂等键复用已有批次，并回确认卡。 */
    public static CommandOutcome dispatch(String message, StateStore store) throws SQLException {
        CommandOutcome parsed = parse(message);
        if (parsed.status() != OutcomeStatus.READY) {
            return parsed;
        }
        ParsedCommand c = parsed.command();
        String batchId = batchIdOf(c);
        String scope = c.scopeSummary();
        new IdempotencyGuard(store).dispatchBatch(batchId, c.modelName(), c.modelVersion(),
                c.plannedExams(), null);
        return new CommandOutcome(OutcomeStatus.READY,
                new ParsedCommand(c.modelName(), c.modelVersion(), c.plannedExams(),
                        c.siteScope(), c.dateFrom(), c.dateTo(), batchId),
                CardVariants.instruction(batchId, c.modelName(), c.modelVersion(),
                        c.plannedExams(), scope),
                "批次 " + batchId + " 已创建，确认后开始取数");
    }

    public static String batchIdOf(ParsedCommand c) {
        String seed = c.modelName() + "|" + c.modelVersion() + "|" + c.siteScope()
                + "|" + c.dateFrom() + "|" + c.dateTo();
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(seed.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("生成批次号失败", e);
        }
        return "B-" + LocalDate.now() + "-" + HexFormat.of().formatHex(digest).substring(0, 6).toUpperCase();
    }

    private static List<String> modelCandidates(String text) {
        Set<String> found = new LinkedHashSet<>();
        Matcher m = MODEL_CANDIDATE.matcher(text);
        while (m.find()) {
            String value = m.group(1).trim().replaceAll("\\s+", " ");
            if (value.length() >= 4 && !value.equalsIgnoreCase("AI")) {
                found.add(value);
            }
        }
        return new ArrayList<>(found);
    }

    private static String versionOf(String text) {
        Matcher m = VERSION.matcher(text);
        return m.find() ? "v" + m.group(1) : null;
    }

    private static Integer plannedOf(String text) {
        Matcher m = EXAMS.matcher(text);
        return m.find() ? Integer.parseInt(m.group(1)) : null;
    }

    private static String siteScopeOf(String text) {
        Set<String> sites = new LinkedHashSet<>();
        for (String token : SITE_TOKENS) {
            if (text.contains(token)) {
                sites.add(token);
            }
        }
        if (sites.isEmpty()) {
            Matcher m = Pattern.compile("(?:部位|范围)\\s*[:：]?\\s*([^，,。；;]+)")
                    .matcher(text);
            if (m.find()) {
                sites.add(m.group(1).trim());
            }
        }
        return sites.isEmpty() ? "本院本次抽查范围" : String.join("、", sites);
    }

    private static String dateFromOf(String text) {
        Matcher m = DATE_RANGE.matcher(text);
        return m.find() ? iso(m.group(1), m.group(2), m.group(3)) : null;
    }

    private static String dateToOf(String text) {
        Matcher m = DATE_RANGE.matcher(text);
        return m.find() ? iso(m.group(4), m.group(5), m.group(6)) : null;
    }

    private static String iso(String y, String mo, String d) {
        return String.format("%s-%02d-%02d", y, Integer.parseInt(mo), Integer.parseInt(d));
    }

    public enum OutcomeStatus {
        READY, ASK_CLARIFICATION, BELOW_MINIMUM
    }

    public record ParsedCommand(String modelName, String modelVersion, int plannedExams,
                                String siteScope, String dateFrom, String dateTo, String batchId) {
        public String scopeSummary() {
            String scope = siteScope == null || siteScope.isBlank() ? "本院本次抽查范围" : siteScope;
            if (dateFrom != null && dateTo != null) {
                scope += "，" + dateFrom + " 至 " + dateTo;
            }
            return scope;
        }
    }

    public record CommandOutcome(OutcomeStatus status, ParsedCommand command,
                                 String replyCardJson, String message) {
        static CommandOutcome ask(String reason, List<String> candidates) {
            return new CommandOutcome(OutcomeStatus.ASK_CLARIFICATION, null,
                    CommandCard.askClarification(reason, candidates), reason);
        }

        static CommandOutcome belowMinimum(String model, String version, int planned) {
            return new CommandOutcome(OutcomeStatus.BELOW_MINIMUM,
                    new ParsedCommand(model, version, planned, "", null, null, null),
                    CommandCard.belowMinimum(planned), "计划例数 " + planned + " 低于 50 例下限");
        }
    }
}
