package com.imagingai.consistency.im;

import java.util.Map;
import java.util.function.Function;

/** IM 出站配置：webhook 地址与签名凭据全部读环境变量。 */
public record ImConfig(String webhookUrl, String secret, String appId, String appSecret) {

    public ImConfig {
        if (webhookUrl == null || webhookUrl.isBlank()) {
            throw new IllegalStateException("缺少 CF_IM_WEBHOOK_URL，拒绝无地址发卡");
        }
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("缺少 CF_IM_SECRET，拒绝无签名发卡");
        }
        if (appId == null || appId.isBlank()) {
            throw new IllegalStateException("缺少 CF_IM_APP_ID");
        }
        if (appSecret == null || appSecret.isBlank()) {
            throw new IllegalStateException("缺少 CF_IM_APP_SECRET");
        }
    }

    public static ImConfig fromEnv() {
        return fromEnv(System::getenv);
    }

    public static ImConfig fromEnv(Function<String, String> env) {
        return new ImConfig(env.apply("CF_IM_WEBHOOK_URL"), env.apply("CF_IM_SECRET"),
                env.apply("CF_IM_APP_ID"), env.apply("CF_IM_APP_SECRET"));
    }

    public static Map<String, String> requiredEnvNames() {
        return Map.of("CF_IM_WEBHOOK_URL", "群机器人 webhook 地址",
                "CF_IM_SECRET", "签名密钥",
                "CF_IM_APP_ID", "应用标识",
                "CF_IM_APP_SECRET", "应用密钥");
    }
}
