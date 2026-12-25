package com.imagingai.consistency.modelgateway;

import com.imagingai.consistency.parse.SiteSynonyms;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 模型四类错误码与四条降级路径。
 *
 * <ul>
 *   <li>MODEL_TIMEOUT → 按配置次数重试后降级</li>
 *   <li>MODEL_UNREACHABLE → 直接降级</li>
 *   <li>MODEL_PROTOCOL → 记录原始状态码与响应摘要后降级</li>
 *   <li>MODEL_SCHEMA → 重试 1 次后降级</li>
 * </ul>
 *
 * <p>降级只用「部位同义词表 + 尺寸容差」的确定性匹配，匹配不上标「需人工判定」；
 * 分母、公式、状态一律不变（模型层不得越权）。</p>
 */
public final class DegradedModelGateway implements ModelGateway {

    private final ModelGateway delegate;
    private final int timeoutRetries;
    private final SiteSynonyms synonyms;
    private final AtomicInteger degradedCount = new AtomicInteger();
    private final Map<String, AtomicInteger> byCode = new LinkedHashMap<>();

    public DegradedModelGateway(ModelGateway delegate, int timeoutRetries) {
        this(delegate, timeoutRetries, SiteSynonyms.loadDefault());
    }

    public DegradedModelGateway(ModelGateway delegate, int timeoutRetries, SiteSynonyms synonyms) {
        this.delegate = delegate;
        this.timeoutRetries = Math.max(0, timeoutRetries);
        this.synonyms = synonyms;
    }

    @Override
    public MergeConclusion merge(MergeRequest request) {
        return mergeWithDegradation(request).conclusion();
    }

    /** 主路径入口：返回带 degraded 标记与降级原因的结论。 */
    public DegradedMergeResult mergeWithDegradation(MergeRequest request) {
        int retries = 0;
        String lastRaw = "";
        try {
            return new DegradedMergeResult(delegate.merge(request), false, null, 0, "", "");
        } catch (ModelGatewayException e) {
            String code = e.errorCode();
            String rawSummary = e.getMessage() == null ? "" : e.getMessage();
            if (rawSummary.length() > 200) {
                rawSummary = rawSummary.substring(0, 200);
            }
            lastRaw = rawSummary;
            int maxAttempts = switch (code) {
                case "MODEL_TIMEOUT" -> timeoutRetries + 1;
                case "MODEL_SCHEMA" -> 2;
                case "MODEL_UNREACHABLE", "MODEL_PROTOCOL" -> 1;
                default -> 1;
            };
            for (int attempt = 1; attempt < maxAttempts; attempt++) {
                retries++;
                try {
                    return new DegradedMergeResult(delegate.merge(request), false, null, retries, "", "");
                } catch (ModelGatewayException retryFailure) {
                    code = retryFailure.errorCode();
                    lastRaw = retryFailure.getMessage() == null ? "" : retryFailure.getMessage();
                }
            }
            degradedCount.incrementAndGet();
            byCode.computeIfAbsent(code, k -> new AtomicInteger()).incrementAndGet();
            MergeConclusion fallback = deterministicFallback(request, code);
            return new DegradedMergeResult(fallback, true, code, retries, lastRaw,
                    "模型降级：" + code + "，改用部位同义词表确定性匹配；分母与公式不变，状态不推进");
        }
    }

    private MergeConclusion deterministicFallback(MergeRequest request, String code) {
        SiteSynonyms.Match report = synonyms.normalize(request.reportText());
        SiteSynonyms.Match ai = synonyms.normalize(request.aiText());
        String canonical;
        String reason;
        if (report.recognized() && ai.recognized() && report.code() != null
                && report.code().equals(ai.code())) {
            canonical = report.rawText();
            reason = "同义词表确定性匹配：" + canonical + " ↔ " + ai.rawText() + "（" + report.code() + "）";
        } else {
            canonical = "需人工判定";
            reason = "同义词表未命中或编码不一致，拒绝伪一致，交人工判定";
        }
        return new MergeConclusion(request.cacheKey(), canonical, reason,
                modelName(), request.promptHash(), java.time.Instant.now().toString());
    }

    public int degradedCount() {
        return degradedCount.get();
    }

    /** 批跑摘要片段：降级计数按错误码分组，供日志与群卡摘要使用。 */
    public String summary() {
        StringBuilder sb = new StringBuilder("DEGRADE_SUMMARY degraded=").append(degradedCount.get())
                .append(" by_code={");
        byCode.forEach((k, v) -> sb.append(k).append('=').append(v.get()).append(','));
        if (!byCode.isEmpty()) {
            sb.setLength(sb.length() - 1);
        }
        return sb.append('}').toString();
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
