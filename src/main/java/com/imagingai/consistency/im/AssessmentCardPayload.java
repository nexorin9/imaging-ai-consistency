package com.imagingai.consistency.im;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.Verdict;

import java.util.ArrayList;
import java.util.List;

/**
 * 评估卡 payload：群内呈现的 5 个计数 + 前 5 条分歧 + 确认 / 改判 / 下载评估表按钮。
 *
 * <p>卡片正文只放前 5 条分歧，其余提示「另有 N 条，见评估表」；
 * 出站前经 CardPrivacy 断言，不带患者标识。</p>
 */
public final class AssessmentCardPayload {

    public static final int MAX_DISCREPANCIES = 5;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String batchId;
    private final String modelName;
    private final String modelVersion;
    private final int plannedExams;
    private final int verdictRows;
    private final int rejected;
    private final List<DiscrepancyRow> discrepancies;
    private final int totalDiscrepancies;
    private final List<Count> counts;
    private final List<Button> buttons;

    private AssessmentCardPayload(String batchId, String modelName, String modelVersion,
                                  int plannedExams, List<Verdict> verdicts) {
        this.batchId = batchId;
        this.modelName = modelName;
        this.modelVersion = modelVersion;
        this.plannedExams = plannedExams;
        this.verdictRows = verdicts.size();
        int[] buckets = new int[6];
        List<DiscrepancyRow> all = new ArrayList<>();
        for (Verdict v : verdicts) {
            buckets[indexOf(v.overall())]++;
            if (v.overall() != OverallVerdict.CONSISTENT && v.overall() != OverallVerdict.REJECTED) {
                all.add(DiscrepancyRow.from(v));
            }
        }
        this.counts = List.of(
                new Count("consistent", "一致", buckets[0], "ic-check-circle", "v-consistent"),
                new Count("partial", "部分一致", buckets[1], "ic-alert-circle", "v-partial"),
                new Count("inconsistent", "不一致", buckets[2], "ic-x-circle", "v-inconsistent"),
                new Count("manual", "需人工判定", buckets[3], "ic-clipboard", "v-manual"),
                new Count("unlisted", "单列", buckets[4], "ic-arrow-left-right", "v-unlisted"));
        this.rejected = buckets[5];
        this.totalDiscrepancies = all.size();
        this.discrepancies = List.copyOf(all.subList(0, Math.min(MAX_DISCREPANCIES, all.size())));
        List<Button> bs = new ArrayList<>();
        for (DiscrepancyRow row : this.discrepancies) {
            bs.add(new Button("确认", CardAction.confirm(row.verdictId(), row.examNo()),
                    row.verdictId(), row.examNo(), "CONFIRM"));
            bs.add(new Button("改判", CardAction.amend(row.verdictId(), row.examNo()),
                    row.verdictId(), row.examNo(), "AMEND"));
        }
        bs.add(new Button("确认本批一致项", CardAction.batchConfirm(batchId),
                null, null, "BATCH_CONFIRM"));
        bs.add(new Button("下载评估表", CardAction.download(batchId),
                null, null, "DOWNLOAD"));
        this.buttons = List.copyOf(bs);
    }

    public static AssessmentCardPayload of(String batchId, String modelName, String modelVersion,
                                           int plannedExams, List<Verdict> verdicts) {
        return new AssessmentCardPayload(batchId, modelName, modelVersion,
                plannedExams, verdicts == null ? List.of() : verdicts);
    }

    public int totalDiscrepancies() {
        return totalDiscrepancies;
    }

    public int moreDiscrepancies() {
        return Math.max(0, totalDiscrepancies - MAX_DISCREPANCIES);
    }

    public String notice() {
        return moreDiscrepancies() > 0 ? "另有 " + moreDiscrepancies() + " 条，见评估表" : "";
    }

    public String toJson() {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("msg_type", "interactive");

        ObjectNode card = root.putObject("card");
        ObjectNode header = card.putObject("header");
        header.put("template", "neutral");
        header.putObject("title").put("tag", "plain_text")
                .put("content", "影像 AI 一致性评估（草稿，待人工确认）");
        header.putObject("subtitle").put("tag", "plain_text")
                .put("content", "批次号 " + batchId + " · 模型 " + modelName + " " + modelVersion);
        ArrayNode elements = card.putArray("elements");

        ObjectNode countSet = elements.addObject();
        countSet.put("tag", "column_set");
        ArrayNode columns = countSet.putArray("columns");
        for (Count c : counts) {
            ObjectNode col = columns.addObject();
            col.put("tag", "column");
            ObjectNode md = col.putArray("elements").addObject();
            md.put("tag", "markdown");
            md.put("content", "**" + c.label() + "**\n" + c.value());
            md.put("icon", c.icon());
            md.put("verdict_class", c.verdictClass());
        }

        for (DiscrepancyRow row : discrepancies) {
            ObjectNode div = elements.addObject();
            div.put("tag", "div");
            ObjectNode text = div.putObject("text");
            text.put("tag", "markdown");
            text.put("content", "【" + row.verdict() + "】检查 " + row.examNo()
                    + " · 差异字段：" + (row.diffFields().isEmpty() ? "无直接差异" : String.join("、", row.diffFields()))
                    + "\nAI 说什么：" + row.aiEvidence() + sourceHint(row.aiSource(), row.aiLine())
                    + "\n报告写什么：" + row.reportEvidence() + sourceHint(row.reportSource(), row.reportLine())
                    + (row.reasonCode() == null ? "" : "\n依据：" + row.reasonCode()));
            div.put("verdict_class", row.verdictClass());
            div.put("icon", row.icon());
        }

        if (!notice().isBlank()) {
            ObjectNode more = elements.addObject();
            more.put("tag", "div");
            more.putObject("text").put("tag", "plain_text").put("content", notice());
        }

        ObjectNode actionLine = elements.addObject();
        actionLine.put("tag", "action");
        ArrayNode actions = actionLine.putArray("actions");
        for (Button b : buttons) {
            ObjectNode act = actions.addObject();
            act.put("tag", "button");
            act.put("text", b.label());
            act.put("value", b.value());
            act.put("action_type", b.kind());
            if (b.examNo() != null) {
                act.put("exam_no", b.examNo());
            }
        }
        ObjectNode content = root.putObject("content");
        content.put("batch_id", batchId);
        content.put("model_name", modelName);
        content.put("model_version", modelVersion);
        content.put("planned_exams", plannedExams);
        content.put("verdict_rows", verdictRows);
        content.put("draft", true);
        content.put("rejected", rejected);
        content.put("total_discrepancies", totalDiscrepancies);
        content.put("notice", notice());
        ArrayNode countNodes = content.putArray("counts");
        for (Count c : counts) {
            ObjectNode n = countNodes.addObject();
            n.put("key", c.key());
            n.put("label", c.label());
            n.put("value", c.value());
            n.put("icon", c.icon());
            n.put("verdict_class", c.verdictClass());
        }
        ArrayNode rows = content.putArray("discrepancies");
        for (DiscrepancyRow row : discrepancies) {
            ObjectNode n = rows.addObject();
            n.put("verdict_id", row.verdictId());
            n.put("exam_no", row.examNo());
            n.put("verdict", row.verdict());
            n.put("verdict_class", row.verdictClass());
            n.put("icon", row.icon());
            ArrayNode diffFields = n.putArray("diff_fields");
            for (String field : row.diffFields()) {
                diffFields.add(field);
            }
            n.put("ai_evidence", row.aiEvidence());
            n.put("ai_source", row.aiSource());
            if (row.aiLine() != null) {
                n.put("ai_line", row.aiLine());
            }
            n.put("report_evidence", row.reportEvidence());
            n.put("report_source", row.reportSource());
            if (row.reportLine() != null) {
                n.put("report_line", row.reportLine());
            }
            n.put("reason_code", row.reasonCode());
        }
        ArrayNode btnNodes = content.putArray("buttons");
        for (Button b : buttons) {
            ObjectNode n = btnNodes.addObject();
            n.put("label", b.label());
            n.put("value", b.value());
            n.put("kind", b.kind());
            if (b.verdictId() != null) {
                n.put("verdict_id", b.verdictId());
            }
            if (b.examNo() != null) {
                n.put("exam_no", b.examNo());
            }
        }
        String json = root.toString();
        CardPrivacy.assertClean(json);
        return json;
    }

    private static String sourceHint(String source, Integer line) {
        if (source == null || source.isBlank()) {
            return "";
        }
        return "（" + source + (line == null ? "" : " 第 " + line + " 行") + "）";
    }

    private static int indexOf(OverallVerdict overall) {
        return switch (overall) {
            case CONSISTENT -> 0;
            case PARTIAL -> 1;
            case INCONSISTENT -> 2;
            case NEEDS_REVIEW -> 3;
            case LISTED_SEPARATELY -> 4;
            case REJECTED -> 5;
        };
    }

    private record Count(String key, String label, int value, String icon, String verdictClass) {
    }

    private record Button(String label, String value, String verdictId, String examNo, String kind) {
    }
}
