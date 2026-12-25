package com.imagingai.consistency.im;

/** 卡片按钮 action.value 编解码：回调任务按同一格式解析，不靠猜。 */
public record CardAction(String kind, String verdictId, String batchId, String examNo) {

    public static final String SEPARATOR = "|";

    public static String confirm(String verdictId, String examNo) {
        return "CONFIRM" + SEPARATOR + verdictId + SEPARATOR + examNo;
    }

    public static String amend(String verdictId, String examNo) {
        return "AMEND" + SEPARATOR + verdictId + SEPARATOR + examNo;
    }

    public static String download(String batchId) {
        return "DOWNLOAD" + SEPARATOR + batchId + SEPARATOR;
    }

    public static String batchConfirm(String batchId) {
        return "BATCH_CONFIRM" + SEPARATOR + batchId + SEPARATOR;
    }

    public static String confirmBatch(String batchId) {
        return "CONFIRM_BATCH" + SEPARATOR + batchId + SEPARATOR;
    }

    public static String cancel(String batchId) {
        return "CANCEL" + SEPARATOR + batchId + SEPARATOR;
    }

    public static CardAction parse(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("按钮 action.value 为空");
        }
        String[] parts = value.split("\\" + SEPARATOR, -1);
        if (parts.length != 3) {
            throw new IllegalArgumentException("按钮 action.value 格式非法：" + value);
        }
        if ("CONFIRM".equals(parts[0]) || "AMEND".equals(parts[0])) {
            return new CardAction(parts[0], parts[1], null, parts[2]);
        }
        if ("DOWNLOAD".equals(parts[0]) || "BATCH_CONFIRM".equals(parts[0])
                || "CANCEL".equals(parts[0]) || "CONFIRM_BATCH".equals(parts[0])) {
            return new CardAction(parts[0], null, parts[1], null);
        }
        throw new IllegalArgumentException("未登记的按钮动作：" + parts[0]);
    }
}
