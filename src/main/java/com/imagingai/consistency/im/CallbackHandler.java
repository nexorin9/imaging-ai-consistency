package com.imagingai.consistency.im;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.imagingai.consistency.state.BatchState;
import com.imagingai.consistency.state.BatchStateMachine;
import com.imagingai.consistency.state.IdempotencyGuard;
import com.imagingai.consistency.state.ReviewGate;
import com.imagingai.consistency.state.StateStore;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.function.Consumer;

/**
 * IM 按钮回调：签名校验 → token 校验 → event_id 去重 → 确认 / 改判驱动状态机。
 *
 * <p>签名或 token 错误一律拒收并写告警，响应不泄露内部细节；
 * 重复 event_id 直接丢弃，不产生第二次状态跃迁。</p>
 */
public final class CallbackHandler implements HttpHandler {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final CallbackConfig config;
    private final StateStore store;
    private final IdempotencyGuard idempotency;
    private final ReviewGate reviewGate;
    private final BatchStateMachine machine;
    private final Consumer<String> alertSink;

    public CallbackHandler(CallbackConfig config, StateStore store, Consumer<String> alertSink) {
        this.config = config;
        this.store = store;
        this.idempotency = new IdempotencyGuard(store);
        this.reviewGate = new ReviewGate(store);
        this.machine = new BatchStateMachine(store);
        this.alertSink = alertSink;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        byte[] bytes = exchange.getRequestBody().readAllBytes();
        String body = new String(bytes, StandardCharsets.UTF_8);
        Result result;
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            result = new Result(405, "METHOD_NOT_ALLOWED", "仅接受 POST");
        } else if (!ImWebhookClient.verify(config.secret(),
                exchange.getRequestHeaders().getFirst(ImWebhookClient.TIMESTAMP_HEADER),
                body, exchange.getRequestHeaders().getFirst(ImWebhookClient.SIGNATURE_HEADER))) {
            result = alertAndReturn("SIGNATURE_INVALID", "签名校验未通过", 401);
        } else {
            result = handleVerified(body);
        }
        byte[] response = result.json().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(result.status(), response.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(response);
        }
    }

    private Result handleVerified(String body) {
        JsonNode root;
        try {
            root = MAPPER.readTree(body);
        } catch (IOException e) {
            return alertAndReturn("BAD_JSON", "回调内容无法解析", 400);
        }
        if (root == null || !root.isObject()) {
            return alertAndReturn("BAD_JSON", "回调内容无法解析", 400);
        }
        String token = text(root.path("event").path("callback"), "token");
        if (token == null || !MessageDigest.isEqual(
                token.getBytes(StandardCharsets.UTF_8),
                config.callbackToken().getBytes(StandardCharsets.UTF_8))) {
            return alertAndReturn("TOKEN_INVALID", "回调令牌无效", 401);
        }
        String eventId = text(root, "event_id");
        if (eventId == null || eventId.isBlank()) {
            return alertAndReturn("EVENT_ID_MISSING", "缺少 event_id", 400);
        }
        String actionValue = text(root.path("action"), "value");
        String openId = text(root, "open_id");
        CardAction action;
        try {
            action = CardAction.parse(actionValue);
        } catch (IllegalArgumentException e) {
            return alertAndReturn("ACTION_INVALID", "按钮动作无法识别", 400);
        }
        String batchId = action.batchId() != null ? action.batchId() : "";
        try {
            boolean first = idempotency.acceptEvent(eventId, batchId, () -> {
                try {
                    apply(action, root.path("action"), openId);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            return first
                    ? new Result(200, "ACCEPTED", "已处理")
                    : new Result(200, "EVENT_DUPLICATE", "已处理");
        } catch (IllegalStateException e) {
            rollbackEvent(eventId);
            Throwable cause = e.getCause() == null ? e : e.getCause();
            return alertAndReturn("ACTION_FAILED", "动作处理失败：" + cause.getMessage(), 400);
        } catch (Exception e) {
            rollbackEvent(eventId);
            return alertAndReturn("ACTION_FAILED", "动作处理失败", 400);
        }
    }

    private void rollbackEvent(String eventId) {
        try {
            store.deleteCallbackEvent(eventId);
        } catch (Exception ignored) {
            // 回滚失败不影响拒绝响应，告警已落盘
        }
    }

    private void apply(CardAction action, JsonNode actionNode, String openId) throws Exception {
        String reviewer = openId == null || openId.isBlank() ? "院内操作员" : openId;
        switch (action.kind()) {
            case "CONFIRM" -> {
                reviewGate.confirm(action.verdictId(), reviewer);
                String batchId = store.batchIdOfVerdict(action.verdictId());
                if (batchId != null && store.batchExists(batchId)
                        && store.stateOf(batchId).canTransitionTo(BatchState.CONFIRMED)) {
                    machine.advance(batchId, BatchState.CONFIRMED, reviewer,
                            "逐条确认 " + action.verdictId());
                }
            }
            case "AMEND" -> {
                String amended = text(actionNode, "amended_verdict");
                String reason = text(actionNode, "reason");
                if (amended == null || amended.isBlank() || reason == null || reason.isBlank()) {
                    throw new IllegalArgumentException("改判需填写改判后判定与理由");
                }
                String basis = text(actionNode, "original_basis");
                if (basis == null || basis.isBlank()) {
                    basis = store.basisOfVerdict(action.verdictId());
                }
                reviewGate.amend(action.verdictId(), basis, amended, reviewer, reason, "AMEND");
                String batchId = store.batchIdOfVerdict(action.verdictId());
                if (batchId != null && store.batchExists(batchId)
                        && store.stateOf(batchId).canTransitionTo(BatchState.CONFIRMED)) {
                    machine.advance(batchId, BatchState.CONFIRMED, reviewer,
                            "改判 " + action.verdictId() + " -> " + amended);
                }
            }
            case "BATCH_CONFIRM" -> {
                reviewGate.batchConfirmConsistent(action.batchId(), reviewer);
                if (store.batchExists(action.batchId())
                        && store.stateOf(action.batchId()).canTransitionTo(BatchState.CONFIRMED)) {
                    machine.advance(action.batchId(), BatchState.CONFIRMED, reviewer,
                            "批量确认一致项");
                }
            }
            default -> throw new IllegalArgumentException("未登记的按钮动作：" + action.kind());
        }
    }

    private Result alertAndReturn(String code, String message, int status) {
        String alert = "{\"kind\":\"CALLBACK_ALERT\",\"reason\":\"" + code
                + "\",\"message\":\"" + message.replace("\"", "'")
                + "\",\"at\":\"" + Instant.now() + "\"}";
        alertSink.accept(alert);
        // 对外只给稳定码与通用说明，不泄露签名密钥、令牌或内部异常栈
        return new Result(status, code, status == 401 ? "签名或令牌校验未通过" : message);
    }

    private static String text(JsonNode node, String field) {
        if (node == null || !node.has(field) || node.get(field).isNull()) {
            return null;
        }
        return node.get(field).asText();
    }

    private record Result(int status, String code, String message) {
        String json() {
            return "{\"code\":\"" + code + "\",\"message\":\"" + message.replace("\"", "'") + "\"}";
        }
    }
}
