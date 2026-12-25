package com.imagingai.consistency.modelgateway;

/** 模型网关显式失败：带稳定错误码，禁止静默吞掉或伪造结论。 */
public class ModelGatewayException extends RuntimeException {

    private final String errorCode;

    public ModelGatewayException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ModelGatewayException(String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public String errorCode() {
        return errorCode;
    }
}
