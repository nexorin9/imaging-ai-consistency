package com.imagingai.consistency.benchmark;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 基线对比报告：不含时间戳，字段顺序固定，可两次运行逐字节比对。 */
public record BenchmarkReport(
        String caseSet,
        String baselineName,
        String productName,
        double baselineToleranceMm,
        int total,
        int baselineCorrect,
        int productCorrect,
        int baselineMisjudged,
        int productMisjudged,
        double baselineAccuracy,
        double productAccuracy,
        double accuracyDelta,
        Map<String, Integer> baselineErrorTypes,
        List<BenchmarkCase> cases,
        String fingerprint) {

    public BenchmarkReport {
        baselineErrorTypes = new LinkedHashMap<>(baselineErrorTypes);
        cases = List.copyOf(cases);
    }

    /** 固定输入顺序 + 固定判据的规范化串；两次运行哈希相同才算可复现。 */
    public static String fingerprintOf(int total, int baselineCorrect, int productCorrect,
                                       List<BenchmarkCase> cases, Map<String, Integer> errorTypes,
                                       double baselineToleranceMm) {
        StringBuilder sb = new StringBuilder();
        sb.append("caseSet=benchmark-vs-baseline\n");
        sb.append("baselineToleranceMm=").append(baselineToleranceMm).append('\n');
        sb.append("total=").append(total).append('\n');
        sb.append("baselineCorrect=").append(baselineCorrect).append('\n');
        sb.append("productCorrect=").append(productCorrect).append('\n');
        for (BenchmarkCase c : cases) {
            sb.append(c.caseId()).append('|')
                    .append(c.expectedVerdict()).append('|')
                    .append(c.expected().name()).append('|')
                    .append(c.baseline().name()).append('|')
                    .append(c.product().name()).append('|')
                    .append(c.baselineReasonCode()).append('|')
                    .append(c.productReasonCode() == null ? "" : c.productReasonCode()).append('|')
                    .append(c.errorType() == null ? "" : c.errorType()).append('|')
                    .append(c.baselineHit()).append('|')
                    .append(c.productHit()).append('\n');
        }
        new java.util.TreeMap<>(errorTypes).forEach((k, v) ->
                sb.append("ERR|").append(k).append('=').append(v).append('\n'));
        return sha256(sb.toString());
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
