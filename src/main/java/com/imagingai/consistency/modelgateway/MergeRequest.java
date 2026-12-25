package com.imagingai.consistency.modelgateway;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** 一次语义归并请求。业务层只依赖这个结构与 ModelGateway，不依赖任何厂商 SDK。 */
public record MergeRequest(
        String batchId,
        String examNo,
        String reportText,
        String aiText,
        String promptTemplateVersion) {

    /** 缓存键：批次 + 检查 + 两侧文本哈希 + 提示模板版本。 */
    public String cacheKey() {
        return String.join("|", nvl(batchId), nvl(examNo), textHash(), nvl(promptTemplateVersion));
    }

    /** 提示哈希：模板版本 + 两侧文本，随配置变化，供产物留痕与缓存失效核对。 */
    public String promptHash() {
        return sha256(nvl(promptTemplateVersion) + "\u0000" + nvl(reportText)
                + "\u0000" + nvl(aiText));
    }

    private String textHash() {
        return sha256(nvl(reportText) + "\u0000" + nvl(aiText));
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    private static String sha256(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : digest) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
