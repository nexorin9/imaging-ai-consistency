package com.imagingai.consistency.adapter;

import java.util.function.Function;

/** QIDO-RS 配置：全部读环境变量，缺一项即启动失败，不静默用默认值。 */
public record QidoConfig(String baseUrl, String token, String ae, long timeoutMs) {

    public static QidoConfig fromEnv() {
        return fromEnv(System::getenv);
    }

    public static QidoConfig fromEnv(Function<String, String> env) {
        String base = required(env, "CF_PACS_BASE_URL");
        String token = required(env, "CF_PACS_TOKEN");
        String ae = required(env, "CF_PACS_AE");
        String timeout = required(env, "CF_PACS_TIMEOUT_MS");
        long ms;
        try {
            ms = Long.parseLong(timeout);
        } catch (NumberFormatException e) {
            throw new IllegalStateException("CF_PACS_TIMEOUT_MS 必须是整数毫秒：" + timeout, e);
        }
        if (ms <= 0) {
            throw new IllegalStateException("CF_PACS_TIMEOUT_MS 必须为正数：" + timeout);
        }
        return new QidoConfig(base, token, ae, ms);
    }

    private static String required(Function<String, String> env, String key) {
        String value = env.apply(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("缺少必需环境变量：" + key + "（不提供默认值）");
        }
        return value;
    }
}
