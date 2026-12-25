package com.imagingai.consistency.adapter;

/** 取数失败：必须带稳定错误码，禁止静默改数据或吞掉异常。 */
public class FetchException extends Exception {

    private final String errorCode;

    public FetchException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public FetchException(String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public String errorCode() {
        return errorCode;
    }
}
