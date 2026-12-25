package com.imagingai.consistency.writeback;

import java.time.Instant;

/**
 * 写回失败告警卡：评估表与卡片都显式标注「未写回」，
 * 不留空、不写成功，进入群消息流供人工重试。
 */
public record WritebackAlertCard(String batchId, String errorCode, String reason,
                                 int retryCount, int pendingCount, String alertedAt) {

    public static final String STATUS = "未写回";

    public static WritebackAlertCard of(String batchId, String errorCode, String reason,
                                        int retryCount, int pendingCount) {
        return new WritebackAlertCard(batchId, errorCode, reason, retryCount, pendingCount,
                Instant.now().toString());
    }

    public String writebackStatus() {
        return STATUS;
    }

    public String assessmentRow() {
        return String.join(",", safe(batchId), STATUS, safe(errorCode),
                String.valueOf(retryCount), String.valueOf(pendingCount), safe(reason));
    }

    public String toJson() {
        return "{\"kind\":\"ALERT\",\"title\":\"【写回未完成】待补偿，请人工复核或重试\","
                + "\"batch_id\":\"" + escape(batchId) + "\","
                + "\"writeback_status\":\"" + STATUS + "\","
                + "\"error_code\":\"" + escape(errorCode) + "\","
                + "\"reason\":\"" + escape(reason) + "\","
                + "\"retry_count\":" + retryCount + ","
                + "\"pending_count\":" + pendingCount + ","
                + "\"action\":\"人工重试\","
                + "\"alerted_at\":\"" + escape(alertedAt) + "\"}";
    }

    public String assessmentCardJson() {
        return "{\"title\":\"【写回未完成】该批未写回台账\","
                + "\"batch_id\":\"" + escape(batchId) + "\","
                + "\"writeback_status\":\"" + STATUS + "\","
                + "\"error_code\":\"" + escape(errorCode) + "\","
                + "\"warning\":\"" + escape(reason) + "\"}";
    }

    private static String safe(String value) {
        return value == null ? "" : value.replace(",", "，").replace("\r", " ").replace("\n", " ");
    }

    private static String escape(String value) {
        return safe(value).replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
