package com.imagingai.consistency.adapter;

import java.util.function.Function;

/** 台账 JDBC 只读视图配置：凭据全部读环境变量，缺项即启动失败。 */
public record LedgerViewConfig(String dsn, String user, String password) {

    public static LedgerViewConfig fromEnv() {
        return fromEnv(System::getenv);
    }

    public static LedgerViewConfig fromEnv(Function<String, String> env) {
        String dsn = required(env, "CF_LEDGER_DSN");
        String user = required(env, "CF_LEDGER_USER");
        String password = required(env, "CF_LEDGER_PASSWORD");
        if (!dsn.startsWith("jdbc:")) {
            throw new IllegalStateException("CF_LEDGER_DSN 必须是合法 JDBC 连接串：" + dsn);
        }
        return new LedgerViewConfig(dsn, user, password);
    }

    private static String required(Function<String, String> env, String key) {
        String value = env.apply(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("缺少必需环境变量：" + key + "（不提供默认值）");
        }
        return value;
    }
}
