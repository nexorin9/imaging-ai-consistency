package com.imagingai.consistency.im;

/** IM 卡片出站失败：带稳定错误码，不把未发出的卡片记为已通知。 */
public final class ImDeliveryException extends RuntimeException {

    private final String errorCode;

    public ImDeliveryException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public String errorCode() {
        return errorCode;
    }
}
