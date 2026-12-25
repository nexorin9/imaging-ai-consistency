package com.imagingai.consistency.im;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;

/** IM 群机器人出站：HTTP POST 卡片 JSON，HMAC-SHA256 签名，凭据全读环境变量。 */
public final class ImWebhookClient {

    public static final String SIGNATURE_HEADER = "X-Im-Signature";
    public static final String TIMESTAMP_HEADER = "X-Im-Timestamp";

    private final ImConfig config;
    private final HttpClient http;

    public ImWebhookClient(ImConfig config) {
        this(config, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
    }

    public ImWebhookClient(ImConfig config, HttpClient http) {
        this.config = config;
        this.http = http;
    }

    public void send(String payloadJson) {
        CardPrivacy.assertClean(payloadJson);
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String signature = sign(config.secret(), timestamp + "\n" + payloadJson);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(config.webhookUrl()))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header(SIGNATURE_HEADER, signature)
                .header(TIMESTAMP_HEADER, timestamp)
                .header("X-Im-App-Id", config.appId())
                .header("X-Im-App-Secret", config.appSecret())
                .POST(HttpRequest.BodyPublishers.ofString(payloadJson, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (java.net.http.HttpTimeoutException e) {
            throw new ImDeliveryException("IM_WEBHOOK_TIMEOUT", "IM webhook 发送超时");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ImDeliveryException("IM_WEBHOOK_INTERRUPTED", "IM webhook 发送被中断");
        } catch (IOException e) {
            throw new ImDeliveryException("IM_WEBHOOK_NETWORK_ERROR", "IM webhook 网络错误：" + e.getMessage());
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new ImDeliveryException("IM_WEBHOOK_HTTP_" + response.statusCode(),
                    "IM webhook 拒绝卡片（" + response.statusCode() + "）");
        }
    }

    public static String sign(String secret, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 签名失败", e);
        }
    }

    public static boolean verify(String secret, String timestamp, String body, String signature) {
        if (timestamp == null || signature == null || signature.isBlank()) {
            return false;
        }
        try {
            long ts = Long.parseLong(timestamp);
            if (Math.abs(Instant.now().getEpochSecond() - ts) > 300) {
                return false;
            }
        } catch (NumberFormatException e) {
            return false;
        }
        String expected = sign(secret, timestamp + "\n" + body);
        return MessageDigestEquality.constantTimeEquals(expected, signature);
    }

    private static final class MessageDigestEquality {
        static boolean constantTimeEquals(String a, String b) {
            return java.security.MessageDigest.isEqual(
                    a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
        }
    }
}
