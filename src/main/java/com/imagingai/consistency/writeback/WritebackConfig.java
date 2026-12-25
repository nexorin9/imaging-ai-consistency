package com.imagingai.consistency.writeback;

import java.net.URI;
import java.util.Map;

/** 台账写回配置：地址与 Bearer 凭据强制读环境变量，绝不硬编码或落盘。 */
public record WritebackConfig(String baseUrl, String token, int timeoutMs) {

    public WritebackConfig {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalStateException("缺少 CF_MODEL_EVAL_BASE_URL，拒绝无地址写回");
        }
        URI uri = URI.create(baseUrl);
        if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalStateException("CF_MODEL_EVAL_BASE_URL 必须为 http/https：" + baseUrl);
        }
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("缺少 CF_MODEL_EVAL_TOKEN，拒绝无凭据写回");
        }
        if (timeoutMs <= 0) {
            throw new IllegalStateException("CF_MODEL_EVAL_TIMEOUT_MS 必须为正整数");
        }
    }

    public static WritebackConfig fromEnv() {
        return fromEnv(System::getenv);
    }

    public static WritebackConfig fromEnv(java.util.function.Function<String, String> env) {
        String timeout = env.apply("CF_MODEL_EVAL_TIMEOUT_MS");
        int ms = 5000;
        if (timeout != null && !timeout.isBlank()) {
            try {
                ms = Integer.parseInt(timeout.trim());
            } catch (NumberFormatException e) {
                throw new IllegalStateException("CF_MODEL_EVAL_TIMEOUT_MS 非法：" + timeout);
            }
        }
        return new WritebackConfig(env.apply("CF_MODEL_EVAL_BASE_URL"),
                env.apply("CF_MODEL_EVAL_TOKEN"), ms);
    }

    public String endpoint() {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return base + "/api/v1/model-evaluations";
    }

    public static Map<String, String> requiredEnvNames() {
        return Map.of("CF_MODEL_EVAL_BASE_URL", "台账评估服务地址",
                "CF_MODEL_EVAL_TOKEN", "台账写回 Bearer 凭据");
    }
}
