package com.imagingai.consistency.im;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 交付面三变体：指令卡 / 日报卡 / 告警卡。
 *
 * <p>每张卡都用院内口语写标题与正文，告警卡附 ErrorCatalog 登记的「该找谁」处置建议；
 * 出站前统一过 CardPrivacy 与 CardCopy 校验。</p>
 */
public final class CardVariants {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private CardVariants() {
    }

    public static String instruction(String batchId, String modelName, String modelVersion,
                                     int plannedExams, String scopeSummary) {
        String title = CardCopy.INSTRUCTION_TITLE;
        String body = CardCopy.instructionBody(modelName, modelVersion, plannedExams, scopeSummary);
        CardCopy.assertNoJargon(title, body);
        ObjectNode root = base(title, "批次号 " + batchId + " · 请确认后开始取数");
        ObjectNode content = root.putObject("content");
        content.put("variant", "INSTRUCTION");
        content.put("batch_id", batchId);
        content.put("model_name", modelName);
        content.put("model_version", modelVersion);
        content.put("planned_exams", plannedExams);
        content.put("scope_summary", scopeSummary);
        content.put("body", body);
        addAction(root, content, "确认下达", CardAction.confirmBatch(batchId), "CONFIRM_BATCH");
        addAction(root, content, "取消", CardAction.cancel(batchId), "CANCEL");
        return finish(root);
    }

    public static String daily(String date, int fetchedRows, int compared, int confirmed,
                               int failed, int degraded, int pending) {
        String title = CardCopy.DAILY_TITLE;
        String body = CardCopy.dailyBody(fetchedRows, compared, confirmed, failed, degraded, pending);
        CardCopy.assertNoJargon(title, body);
        ObjectNode root = base(title, date + " · 跑批摘要");
        ObjectNode content = root.putObject("content");
        content.put("variant", "DAILY");
        content.put("date", date);
        content.put("fetched_rows", fetchedRows);
        content.put("compared", compared);
        content.put("confirmed", confirmed);
        content.put("failed", failed);
        content.put("degraded", degraded);
        content.put("pending_count", pending);
        content.put("body", body);
        addAction(root, content, "查看待处理", CardAction.batchConfirm("DAILY-" + date), "BATCH_CONFIRM");
        return finish(root);
    }

    public static String alert(String batchId, String errorCode, int affectedCount) {
        String title = CardCopy.ALERT_TITLE;
        String body = CardCopy.alertBody(batchId, errorCode, affectedCount);
        String advice = CardCopy.adviceOf(errorCode);
        String owner = CardCopy.ownerOf(errorCode);
        CardCopy.assertNoJargon(title, body, advice);
        ObjectNode root = base(title, "批次号 " + batchId + " · " + errorCode);
        ObjectNode content = root.putObject("content");
        content.put("variant", "ALERT");
        content.put("batch_id", batchId);
        content.put("error_code", errorCode);
        content.put("affected_count", affectedCount);
        content.put("owner", owner);
        content.put("advice", advice);
        content.put("writeback_status", "未写回");
        content.put("body", body);
        addAction(root, content, "人工重试", CardAction.download(batchId), "DOWNLOAD");
        return finish(root);
    }

    private static ObjectNode base(String title, String subtitle) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("msg_type", "interactive");
        ObjectNode card = root.putObject("card");
        ObjectNode header = card.putObject("header");
        header.put("template", "neutral");
        header.putObject("title").put("tag", "plain_text").put("content", title);
        header.putObject("subtitle").put("tag", "plain_text").put("content", subtitle);
        card.putArray("elements");
        return root;
    }

    private static void addAction(ObjectNode root, ObjectNode content, String label,
                                  String value, String kind) {
        ObjectNode btn = MAPPER.createObjectNode();
        btn.put("label", label);
        btn.put("value", value);
        btn.put("kind", kind);
        ArrayNode contentButtons = content.withArray("buttons");
        contentButtons.add(btn);
        ObjectNode action = ((ArrayNode) root.get("card").get("elements")).addObject();
        action.put("tag", "action");
        ArrayNode actions = action.putArray("actions");
        ObjectNode a = actions.addObject();
        a.put("tag", "button");
        a.put("text", label);
        a.put("value", value);
        a.put("action_type", kind);
    }

    private static String finish(ObjectNode root) {
        String json = root.toString();
        CardPrivacy.assertClean(json);
        return json;
    }
}
