package com.imagingai.consistency.adapter;

import java.util.function.Function;

/** RIS REST 报告配置：凭据与端点全部读环境变量，缺项即启动失败。 */
public record RisConfig(String baseUrl, String token, long timeoutMs) {

    public static RisConfig fromEnv() {
        return fromEnv(System::getenv);
    }

    public static RisConfig fromEnv(Function<String, String> env) {
        String base = required(env, "CF_RIS_BASE_URL");
        String token = required(env, "CF_RIS_TOKEN");
        String timeoutRaw = required(env, "CF_RIS_TIMEOUT_MS");
        long ms;
        try {
            ms = Long.parseLong(timeoutRaw);
        } catch (NumberFormatException e) {
            throw new IllegalStateException("CF_RIS_TIMEOUT_MS 必须是整数毫秒：" + timeoutRaw, e);
        }
        if (ms <= 0) {
            throw new IllegalStateException("CF_RIS_TIMEOUT_MS 必须为正数：" + timeoutRaw);
        }
        return new RisConfig(base, token, ms);
    }

    private static String required(Function<String, String> env, String key) {
        String value = env.apply(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("缺少必需环境变量：" + key + "（不提供默认值）");
        }
        return value;
    }
}
