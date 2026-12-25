package com.imagingai.consistency.im;

import java.util.Map;
import java.util.function.Function;

/** IM 回调配置：仅绑 127.0.0.1，签名密钥与回调令牌读环境变量。 */
public record CallbackConfig(int port, String secret, String callbackToken) {

    public CallbackConfig {
        if (port < 1 || port > 65535) {
            throw new IllegalStateException("CF_IM_CALLBACK_PORT 非法：" + port);
        }
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("缺少 CF_IM_SECRET，拒绝无签名校验的回调服务");
        }
        if (callbackToken == null || callbackToken.isBlank()) {
            throw new IllegalStateException("缺少 CF_IM_CALLBACK_TOKEN，拒绝无令牌校验的回调服务");
        }
    }

    public static CallbackConfig fromEnv() {
        return fromEnv(System::getenv);
    }

    public static CallbackConfig fromEnv(Function<String, String> env) {
        String port = env.apply("CF_IM_CALLBACK_PORT");
        if (port == null || port.isBlank()) {
            throw new IllegalStateException("缺少 CF_IM_CALLBACK_PORT，回调服务未启用");
        }
        int p;
        try {
            p = Integer.parseInt(port.trim());
        } catch (NumberFormatException e) {
            throw new IllegalStateException("CF_IM_CALLBACK_PORT 非法：" + port);
        }
        return new CallbackConfig(p, env.apply("CF_IM_SECRET"), env.apply("CF_IM_CALLBACK_TOKEN"));
    }

    public static Map<String, String> requiredEnvNames() {
        return Map.of("CF_IM_CALLBACK_PORT", "本机回环监听端口",
                "CF_IM_SECRET", "签名密钥",
                "CF_IM_CALLBACK_TOKEN", "event.callback.token 校验值");
    }
}
