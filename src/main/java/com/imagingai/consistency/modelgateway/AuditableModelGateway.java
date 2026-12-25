package com.imagingai.consistency.modelgateway;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;

/**
 * 去标识 + 可审计调用装饰器：送模型的文本先去标识，每次调用留痕六字段落审计表。
 *
 * <p>模型失败同样留痕（degraded=true + errorCode），再由上层降级网关处理，
 * 审计链不因模型不可用而断。</p>
 */
public final class AuditableModelGateway implements ModelGateway {

    private final ModelGateway delegate;
    private final ModelCallAuditStore audit;
    private final java.util.function.Supplier<String> usageSupplier;

    public AuditableModelGateway(ModelGateway delegate, ModelCallAuditStore audit) {
        this(delegate, audit, () -> "{}");
    }

    public AuditableModelGateway(ModelGateway delegate, ModelCallAuditStore audit,
                                 java.util.function.Supplier<String> usageSupplier) {
        this.delegate = delegate;
        this.audit = audit;
        this.usageSupplier = usageSupplier;
    }

    @Override
    public MergeConclusion merge(MergeRequest request) {
        String report = Deidentifier.attributesOnly(request.reportText());
        String ai = Deidentifier.attributesOnly(request.aiText());
        MergeRequest sanitized = new MergeRequest(
                Deidentifier.attributesOnly(request.batchId()),
                Deidentifier.attributesOnly(request.examNo()),
                report, ai, request.promptTemplateVersion());
        String requestId = UUID.randomUUID().toString();
        String promptHash = canonicalPromptHash(sanitized);
        long start = System.nanoTime();
        boolean degraded = false;
        String errorCode = null;
        try {
            MergeConclusion result = delegate.merge(sanitized);
            record(requestId, promptHash, (System.nanoTime() - start) / 1_000_000,
                    false, null, usageSupplier.get());
            return new MergeConclusion(request.cacheKey(), result.canonicalSite(), result.reason(),
                    result.modelName(), request.promptHash(), result.generatedAt());
        } catch (ModelGatewayException e) {
            degraded = true;
            errorCode = e.errorCode();
            record(requestId, promptHash, (System.nanoTime() - start) / 1_000_000,
                    true, errorCode, usageSupplier.get());
            throw e;
        }
    }

    /** 请求体规范化后哈希：同一提示得同一哈希。 */
    public static String canonicalPromptHash(MergeRequest request) {
        String canonical = String.join("\u0000",
                nvl(request.promptTemplateVersion()),
                nvl(request.reportText()).trim(),
                nvl(request.aiText()).trim());
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : digest) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private void record(String requestId, String promptHash, long latencyMs,
                        boolean degraded, String errorCode, String usage) {
        try {
            audit.record(new AuditCallMetadata(requestId, modelName(), promptHash,
                    Math.max(0, latencyMs), usage, degraded, errorCode, Instant.now()));
        } catch (SQLException e) {
            throw new IllegalStateException("模型调用审计落库失败：" + e.getMessage(), e);
        }
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    @Override
    public String modelName() {
        return delegate.modelName();
    }

    @Override
    public int callCount() {
        return delegate.callCount();
    }
}
