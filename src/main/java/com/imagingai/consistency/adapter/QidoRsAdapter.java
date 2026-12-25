package com.imagingai.consistency.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * QIDO-RS 研究级检索适配器（PS3.18 Annex F.2）。
 *
 * <p>只做检索与 DICOM JSON → 统一内部结构；WADO-RS 取回在后续任务实现。
 * 凭据只从环境变量构造的 QidoConfig 读取；超时 / 401 / 404 / 空结果 /
 * includefield 不支持分别抛独立错误码，不静默改数据。</p>
 */
public final class QidoRsAdapter implements FetchAdapter<ExamRecord> {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final QidoConfig config;
    private final HttpClient client;

    public QidoRsAdapter(QidoConfig config) {
        this.config = config;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(config.timeoutMs()))
                .build();
    }

    @Override
    public FetchResult<ExamRecord> fetch(FetchQuery query) throws FetchException {
        Map<String, String> options = query.options();
        int limit = positiveInt(options.get("limit"), 100, "limit");
        int offset = nonNegativeInt(options.get("offset"), 0, "offset");
        String url = buildUrl(query, options, limit, offset);

        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(config.timeoutMs()))
                    .header("Authorization", "Bearer " + config.token())
                    .header("Accept", "application/dicom+json")
                    .header("X-DICOM-AE", config.ae())
                    .GET()
                    .build();
        } catch (RuntimeException e) {
            throw new FetchException("QIDO_BAD_URL", "检索 URL 非法：" + url, e);
        }

        HttpResponse<String> response;
        try {
            response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw new FetchException("QIDO_TIMEOUT", "QIDO-RS 检索超时：" + config.timeoutMs() + "ms", e);
        } catch (IOException e) {
            throw new FetchException("QIDO_NETWORK_ERROR", "QIDO-RS 网络错误：" + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FetchException("QIDO_INTERRUPTED", "QIDO-RS 检索被中断", e);
        }

        int status = response.statusCode();
        String body = response.body();
        if (status == 401) {
            throw new FetchException("QIDO_UNAUTHORIZED", "QIDO-RS 凭据无效或缺失（401）");
        }
        if (status == 404) {
            throw new FetchException("QIDO_NOT_FOUND", "QIDO-RS 检索路径不存在（404）");
        }
        if (status == 400) {
            String code = body == null || body.toLowerCase(Locale.ROOT).contains("includefield")
                    ? "QIDO_INCLUDEFIELD_UNSUPPORTED" : "QIDO_BAD_REQUEST";
            throw new FetchException(code, "QIDO-RS 查询被拒绝（400）：" + safe(body));
        }
        if (status != 200) {
            throw new FetchException("QIDO_HTTP_ERROR", "QIDO-RS 返回 " + status + "：" + safe(body));
        }

        JsonNode arr;
        try {
            arr = MAPPER.readTree(body);
        } catch (IOException e) {
            throw new FetchException("QIDO_BAD_RESPONSE", "QIDO-RS 响应不是合法 JSON", e);
        }
        if (arr == null || !arr.isArray()) {
            throw new FetchException("QIDO_BAD_RESPONSE", "QIDO-RS 响应应为 DICOM JSON 数组");
        }
        if (arr.isEmpty()) {
            throw new FetchException("QIDO_EMPTY_RESULT", "按给定抽查条件未检索到任何研究");
        }

        List<ExamRecord> records = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (JsonNode item : arr) {
            String uid = value(item, "0020000D");
            String accession = value(item, "00080050");
            String examNo = value(item, "00200010");
            String date = value(item, "00080020");
            String modality = value(item, "00080060");
            if (uid == null || accession == null || examNo == null) {
                missing.add("检索结果缺少绑定键：uid=" + uid + ", accession=" + accession + ", exam=" + examNo);
                continue;
            }
            records.add(new ExamRecord(uid, accession, examNo, modality, date, query.batchId()));
        }
        String next = arr.size() >= limit ? String.valueOf(offset + arr.size()) : null;
        return new FetchResult<>(records, missing, List.of(), "qido-rs", next);
    }

    private String buildUrl(FetchQuery query, Map<String, String> options, int limit, int offset) {
        String base = config.baseUrl().endsWith("/") ? config.baseUrl() : config.baseUrl() + "/";
        Map<String, String> params = new LinkedHashMap<>();
        for (String key : List.of("StudyDate", "Modality", "AccessionNumber", "PatientID")) {
            String value = options.get(key);
            if (value != null && !value.isBlank()) {
                params.put(key, value);
            }
        }
        String include = options.getOrDefault("includefield",
                "0020000D,00080050,00200010,00080020,00080060");
        params.put("includefield", include);
        params.put("limit", String.valueOf(limit));
        params.put("offset", String.valueOf(offset));
        StringBuilder sb = new StringBuilder(base).append("studies?");
        params.forEach((k, v) -> sb.append(enc(k)).append('=').append(enc(v)).append('&'));
        sb.setLength(sb.length() - 1);
        return sb.toString();
    }

    private static String value(JsonNode item, String tag) {
        JsonNode node = item.path(tag).path("Value");
        return node.isArray() && !node.isEmpty() ? node.get(0).asText(null) : null;
    }

    private static String enc(String raw) {
        return URLEncoder.encode(raw, StandardCharsets.UTF_8);
    }

    private static int positiveInt(String raw, int fallback, String name) throws FetchException {
        int value = nonNegativeInt(raw, fallback, name);
        if (value <= 0) {
            throw new FetchException("QIDO_BAD_QUERY", name + " 必须为正数");
        }
        return value;
    }

    private static int nonNegativeInt(String raw, int fallback, String name) throws FetchException {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            int value = Integer.parseInt(raw);
            if (value < 0) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException e) {
            throw new FetchException("QIDO_BAD_QUERY", name + " 必须是非负整数：" + raw);
        }
    }

    private static String safe(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 200 ? s.substring(0, 200) : s;
    }
}
