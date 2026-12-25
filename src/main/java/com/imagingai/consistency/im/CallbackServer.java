package com.imagingai.consistency.im;

import com.imagingai.consistency.state.StateStore;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;

/** IM 按钮回调服务：显式只绑 127.0.0.1，拒绝 0.0.0.0 / 通配地址。 */
public final class CallbackServer {

    public static final String LOOPBACK_HOST = "127.0.0.1";
    private static final Set<String> FORBIDDEN_HOSTS = Set.of("0.0.0.0", "::", "[::]", "*", "");

    private final CallbackConfig config;
    private final StateStore store;
    private final Path alertLog;
    private HttpServer server;

    public CallbackServer(CallbackConfig config, StateStore store, Path alertLog) {
        assertLoopback(LOOPBACK_HOST);
        this.config = config;
        this.store = store;
        this.alertLog = alertLog;
    }

    public static void assertLoopback(String host) {
        if (host == null || FORBIDDEN_HOSTS.contains(host.trim())) {
            throw new IllegalArgumentException("回调服务禁止绑定非回环地址：" + host + "（仅允许 127.0.0.1）");
        }
    }

    public static InetSocketAddress addressOf(int port) {
        try {
            return new InetSocketAddress(InetAddress.getByName(LOOPBACK_HOST), port);
        } catch (java.net.UnknownHostException e) {
            throw new IllegalStateException("无法解析回环地址 " + LOOPBACK_HOST, e);
        }
    }

    public synchronized void start() throws IOException {
        if (server != null) {
            return;
        }
        HttpServer created = HttpServer.create(addressOf(config.port()), 0);
        created.createContext("/im/callback", new CallbackHandler(config, store, this::appendAlert));
        created.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        created.start();
        this.server = created;
    }

    public synchronized int port() {
        if (server == null) {
            throw new IllegalStateException("回调服务未启动");
        }
        return server.getAddress().getPort();
    }

    public synchronized InetAddress boundAddress() {
        if (server == null) {
            throw new IllegalStateException("回调服务未启动");
        }
        return server.getAddress().getAddress();
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    private synchronized void appendAlert(String json) {
        try {
            if (alertLog != null) {
                Files.createDirectories(alertLog.toAbsolutePath().getParent());
                Files.writeString(alertLog, json + "\n", StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
        } catch (IOException ignored) {
            // 告警落盘失败不改变拒绝响应；调用方仍收到稳定拒绝码
        }
    }
}
