package com.imagingai.consistency.writeback;

/** 台账写回失败：始终携带 ErrorCatalog 已登记的稳定错误码，不静默吞掉。 */
public final class WritebackException extends RuntimeException {

    private final String errorCode;
    private final int statusCode;
    private final String existingReceiptNo;

    public WritebackException(String errorCode, String message) {
        this(errorCode, 0, null, message);
    }

    public WritebackException(String errorCode, int statusCode, String existingReceiptNo, String message) {
        super(message);
        this.errorCode = errorCode;
        this.statusCode = statusCode;
        this.existingReceiptNo = existingReceiptNo;
    }

    public String errorCode() {
        return errorCode;
    }

    public int statusCode() {
        return statusCode;
    }

    /** 仅 409 幂等命中时可能非空。 */
    public String existingReceiptNo() {
        return existingReceiptNo;
    }

    public boolean isIdempotentConflict() {
        return "WRITEBACK_IDEMPOTENT_CONFLICT".equals(errorCode);
    }

    public boolean isRetryable() {
        return "WRITEBACK_SERVER_ERROR".equals(errorCode)
                || "WRITEBACK_TIMEOUT".equals(errorCode)
                || "WRITEBACK_NETWORK_ERROR".equals(errorCode);
    }
}
