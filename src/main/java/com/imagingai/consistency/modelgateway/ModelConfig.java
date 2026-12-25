package com.imagingai.consistency.modelgateway;

import java.util.function.Function;

/**
 * 模型网关配置：OpenAI-compatible 单一协议面，凭据与端点全部读环境变量，
 * 缺项即启动失败，不静默用默认值，不绑任何厂商 SDK。
 */
public record ModelConfig(String baseUrl, String apiKey, String modelName,
                          long timeoutMs, int maxRetries) {

    public static ModelConfig fromEnv() {
        return fromEnv(System::getenv);
    }

    public static ModelConfig fromEnv(Function<String, String> env) {
        String base = required(env, "CF_MODEL_BASE_URL");
        String key = required(env, "CF_MODEL_API_KEY");
        String model = required(env, "CF_MODEL_NAME");
        String timeoutRaw = required(env, "CF_MODEL_TIMEOUT_MS");
        String retriesRaw = required(env, "CF_MODEL_MAX_RETRIES");
        long ms;
        int retries;
        try {
            ms = Long.parseLong(timeoutRaw);
            retries = Integer.parseInt(retriesRaw);
        } catch (NumberFormatException e) {
            throw new IllegalStateException("CF_MODEL_TIMEOUT_MS / CF_MODEL_MAX_RETRIES 必须是整数", e);
        }
        if (ms <= 0) {
            throw new IllegalStateException("CF_MODEL_TIMEOUT_MS 必须为正数：" + timeoutRaw);
        }
        if (retries < 0) {
            throw new IllegalStateException("CF_MODEL_MAX_RETRIES 不得为负数：" + retriesRaw);
        }
        String normalized = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        if (normalized.endsWith("/chat/completions")) {
            normalized = normalized.substring(0, normalized.length() - "/chat/completions".length());
        }
        return new ModelConfig(normalized, key, model, ms, retries);
    }

    private static String required(Function<String, String> env, String key) {
        String value = env.apply(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("缺少必需环境变量：" + key + "（不提供默认值）");
        }
        return value;
    }
}
