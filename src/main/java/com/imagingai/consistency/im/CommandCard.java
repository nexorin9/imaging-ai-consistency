package com.imagingai.consistency.im;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** 指令解析的询问卡与下限提示卡：缺字段或多候选时让人补齐，不猜。 */
public final class CommandCard {

    public static final String MINIMUM_STANDARD = "YY/T 1858—2022";
    public static final int MIN_PLANNED_EXAMS = 50;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private CommandCard() {
    }

    public static String askClarification(String reason, java.util.List<String> candidates) {
        String title = "请补齐这几个信息";
        String body = reason + "；请按「评估 <模型名> <版本>，抽查 <例数> 例」再说一次。";
        CardCopy.assertNoJargon(title, body);
        ObjectNode root = MAPPER.createObjectNode();
        root.put("msg_type", "interactive");
        ObjectNode card = root.putObject("card");
        ObjectNode header = card.putObject("header");
        header.put("template", "neutral");
        header.putObject("title").put("tag", "plain_text").put("content", title);
        header.putObject("subtitle").put("tag", "plain_text").put("content", "本次未下达批次，等待补齐");
        card.putArray("elements");
        ObjectNode content = root.putObject("content");
        content.put("variant", "ASK_CLARIFICATION");
        content.put("reason", reason);
        content.put("body", body);
        ArrayNode cands = content.putArray("candidates");
        for (String c : candidates == null ? java.util.List.<String>of() : candidates) {
            cands.add(c);
        }
        String json = root.toString();
        CardPrivacy.assertClean(json);
        return json;
    }

    public static String belowMinimum(int plannedExams) {
        String title = "计划抽查例数偏少，先确认一下";
        String body = "本次计划抽查 " + plannedExams + " 例，低于 " + MINIMUM_STANDARD
                + " 口径的 " + MIN_PLANNED_EXAMS + " 例下限；建议补足例数，或由临床数据中心说明依据后再下达。";
        CardCopy.assertNoJargon(title, body);
        ObjectNode root = MAPPER.createObjectNode();
        root.put("msg_type", "interactive");
        ObjectNode card = root.putObject("card");
        ObjectNode header = card.putObject("header");
        header.put("template", "neutral");
        header.putObject("title").put("tag", "plain_text").put("content", title);
        header.putObject("subtitle").put("tag", "plain_text").put("content", "本次未下达批次");
        card.putArray("elements");
        ObjectNode content = root.putObject("content");
        content.put("variant", "BELOW_MINIMUM");
        content.put("planned_exams", plannedExams);
        content.put("minimum_exams", MIN_PLANNED_EXAMS);
        content.put("standard", MINIMUM_STANDARD);
        content.put("body", body);
        String json = root.toString();
        CardPrivacy.assertClean(json);
        return json;
    }
}
