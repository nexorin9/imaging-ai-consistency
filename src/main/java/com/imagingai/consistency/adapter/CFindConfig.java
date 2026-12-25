package com.imagingai.consistency.adapter;

import java.util.function.Function;

/**
 * C-FIND（DIMSE over TCP）配置：连接主机 / 端口 / 对端 AE / 超时全部读环境变量，
 * 缺项即启动失败，不静默用默认值、不静默回退到 QIDO-RS。
 */
public record CFindConfig(String host, int port, String calledAe, String callingAe, long timeoutMs) {

    public static CFindConfig fromEnv() {
        return fromEnv(System::getenv);
    }

    public static CFindConfig fromEnv(Function<String, String> env) {
        String host = required(env, "CF_PACS_HOST");
        String portRaw = required(env, "CF_PACS_PORT");
        String calledAe = required(env, "CF_PACS_AE");
        String timeoutRaw = required(env, "CF_PACS_TIMEOUT_MS");
        int port;
        long timeoutMs;
        try {
            port = Integer.parseInt(portRaw);
            timeoutMs = Long.parseLong(timeoutRaw);
        } catch (NumberFormatException e) {
            throw new IllegalStateException("CF_PACS_PORT / CF_PACS_TIMEOUT_MS 必须是整数", e);
        }
        if (port <= 0 || port > 65535) {
            throw new IllegalStateException("CF_PACS_PORT 不在合法端口范围：" + portRaw);
        }
        if (timeoutMs <= 0) {
            throw new IllegalStateException("CF_PACS_TIMEOUT_MS 必须为正数：" + timeoutRaw);
        }
        String callingAe = env.apply("CF_PACS_CALLING_AE");
        if (callingAe == null || callingAe.isBlank()) {
            callingAe = calledAe;
        }
        if (calledAe.length() > 16 || callingAe.length() > 16) {
            throw new IllegalStateException("DICOM AE Title 不得超过 16 字符");
        }
        return new CFindConfig(host, port, calledAe, callingAe, timeoutMs);
    }

    private static String required(Function<String, String> env, String key) {
        String value = env.apply(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("缺少必需环境变量：" + key + "（不提供默认值）");
        }
        return value;
    }
}
