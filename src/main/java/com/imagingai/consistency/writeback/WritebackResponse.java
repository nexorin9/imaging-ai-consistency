package com.imagingai.consistency.writeback;

/** 台账成功写回响应：必须带回执号。 */
public record WritebackResponse(String receiptNo, int status, boolean idempotentConflict) {
}
