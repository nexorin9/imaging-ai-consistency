package com.imagingai.consistency.im;

import com.imagingai.consistency.state.BatchState;
import com.imagingai.consistency.state.BatchStateMachine;
import com.imagingai.consistency.state.StateStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** IM 回调服务：仅绑 127.0.0.1、签名校验、token 校验、event_id 去重与状态跃迁。 */
class CallbackServerTest {

    private static final String SECRET = "callback-secret";
    private static final String TOKEN = "event-callback-token";
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @TempDir
    Path temp;

    @Test
    void bindsLoopbackOnlyAndRejectsWildcard() throws Exception {
        assertEquals("127.0.0.1", CallbackServer.LOOPBACK_HOST);
        assertDoesNotThrow(() -> CallbackServer.assertLoopback("127.0.0.1"));
        assertThrows(IllegalArgumentException.class, () -> CallbackServer.assertLoopback("0.0.0.0"));
        assertThrows(IllegalArgumentException.class, () -> CallbackServer.assertLoopback("::"));
        assertThrows(IllegalArgumentException.class, () -> CallbackServer.assertLoopback(null));

        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        try (StateStore store = new StateStore("jdbc:sqlite:" + temp.resolve("bind.db"))) {
            CallbackServer server = start(store, "bind-alerts.jsonl", port);
            try {
                assertEquals("127.0.0.1", server.boundAddress().getHostAddress());
                assertEquals(port, server.port());
            } finally {
                server.stop();
            }
        }
    }

    @Test
    void invalidSignatureIsRejectedAndAlertedWithoutStateChange() throws Exception {
        try (StateStore store = new StateStore("jdbc:sqlite:" + temp.resolve("sig.db"))) {
            pendingReview(store);
            CallbackServer server = start(store, "sig-alerts.jsonl");
            try {
                String body = event("EV-SIG", TOKEN, "CONFIRM|V-1|EXAM-0001", null, null);
                HttpResponse<String> res = post(server.port(), body, "wrong-secret", true);
                assertEquals(401, res.statusCode());
                assertTrue(res.body().contains("SIGNATURE_INVALID"));
                assertTrue(Files.readString(temp.resolve("sig-alerts.jsonl")).contains("SIGNATURE_INVALID"));
                assertEquals("DRAFT", store.reviewStatusOf("V-1"));
                assertEquals(BatchState.PENDING_REVIEW, store.stateOf("B-1"));
            } finally {
                server.stop();
            }
        }
    }

    @Test
    void invalidTokenIsRejectedAndAlertedWithoutStateChange() throws Exception {
        try (StateStore store = new StateStore("jdbc:sqlite:" + temp.resolve("tok.db"))) {
            pendingReview(store);
            CallbackServer server = start(store, "tok-alerts.jsonl");
            try {
                String body = event("EV-TOK", "wrong-token", "CONFIRM|V-1|EXAM-0001", null, null);
                HttpResponse<String> res = post(server.port(), body, SECRET, true);
                assertEquals(401, res.statusCode());
                assertTrue(res.body().contains("TOKEN_INVALID"));
                assertTrue(Files.readString(temp.resolve("tok-alerts.jsonl")).contains("TOKEN_INVALID"));
                assertEquals("DRAFT", store.reviewStatusOf("V-1"));
                assertEquals(BatchState.PENDING_REVIEW, store.stateOf("B-1"));
            } finally {
                server.stop();
            }
        }
    }

    @Test
    void duplicateEventIdDoesNotTriggerSecondStateTransition() throws Exception {
        try (StateStore store = new StateStore("jdbc:sqlite:" + temp.resolve("dedup.db"))) {
            pendingReview(store);
            CallbackServer server = start(store, "dedup-alerts.jsonl");
            try {
                String body = event("EV-1", TOKEN, "CONFIRM|V-1|EXAM-0001", null, null);
                HttpResponse<String> first = post(server.port(), body, SECRET, true);
                assertEquals(200, first.statusCode());
                assertTrue(first.body().contains("ACCEPTED"));
                assertEquals("CONFIRMED", store.reviewStatusOf("V-1"));
                assertEquals(BatchState.CONFIRMED, store.stateOf("B-1"));
                int audits = store.auditOf("B-1").size();

                HttpResponse<String> second = post(server.port(), body, SECRET, true);
                assertEquals(200, second.statusCode());
                assertTrue(second.body().contains("EVENT_DUPLICATE"));
                assertEquals(audits, store.auditOf("B-1").size());
                assertEquals(1, store.countCallbackEvents());
            } finally {
                server.stop();
            }
        }
    }

    @Test
    void amendActionDrivesAmendmentAndConfirmedState() throws Exception {
        try (StateStore store = new StateStore("jdbc:sqlite:" + temp.resolve("amend.db"))) {
            pendingReview(store);
            CallbackServer server = start(store, "amend-alerts.jsonl");
            try {
                String body = event("EV-AMEND", TOKEN, "AMEND|V-1|EXAM-0001",
                        "CONSISTENT", "复核原句后确认尺寸在容差内");
                HttpResponse<String> res = post(server.port(), body, SECRET, true);
                assertEquals(200, res.statusCode());
                assertEquals("AMENDED", store.reviewStatusOf("V-1"));
                assertEquals("CONSISTENT", store.overallOf("V-1"));
                assertEquals(1, store.countAmendments("V-1"));
                assertEquals(BatchState.CONFIRMED, store.stateOf("B-1"));
            } finally {
                server.stop();
            }
        }
    }

    private CallbackServer start(StateStore store, String alertFile) throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        return start(store, alertFile, port);
    }

    private CallbackServer start(StateStore store, String alertFile, int port) throws Exception {
        CallbackConfig cfg = CallbackConfig.fromEnv(Map.of(
                "CF_IM_CALLBACK_PORT", String.valueOf(port),
                "CF_IM_SECRET", SECRET,
                "CF_IM_CALLBACK_TOKEN", TOKEN)::get);
        CallbackServer server = new CallbackServer(cfg, store, temp.resolve(alertFile));
        server.start();
        return server;
    }

    private void pendingReview(StateStore store) throws Exception {
        store.createBatch("B-1", "CT 肺结节 AI", "v3.2", 10);
        store.saveVerdict("V-1", "B-1", "EXAM-0001", "INCONSISTENT",
                "R6", "右下肺 8mm", "右下肺野 8.2mm", BatchState.DRAFT);
        BatchStateMachine machine = new BatchStateMachine(store);
        machine.advance("B-1", BatchState.FETCHED, "取数", "取回");
        machine.advance("B-1", BatchState.DRAFT, "对拍", "草稿");
        machine.advance("B-1", BatchState.PENDING_REVIEW, "评估卡", "待人工确认");
    }

    private String event(String eventId, String token, String value,
                         String amendedVerdict, String reason) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"event_id\":\"").append(eventId)
                .append("\",\"open_id\":\"ou_radiologist_zhang\",\"event\":{\"callback\":{\"token\":\"")
                .append(token).append("\"}},\"action\":{\"value\":\"").append(value).append("\"");
        if (amendedVerdict != null) {
            sb.append(",\"amended_verdict\":\"").append(amendedVerdict).append("\"");
        }
        if (reason != null) {
            sb.append(",\"reason\":\"").append(reason).append("\"");
        }
        return sb.append("}}").toString();
    }

    private HttpResponse<String> post(int port, String body, String secret, boolean validTimestamp)
            throws Exception {
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String signature = ImWebhookClient.sign(secret, timestamp + "\n" + body);
        HttpRequest.Builder req = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/im/callback"))
                .header("Content-Type", "application/json")
                .header(ImWebhookClient.SIGNATURE_HEADER, signature)
                .header(ImWebhookClient.TIMESTAMP_HEADER, timestamp)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        return HTTP.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
}
