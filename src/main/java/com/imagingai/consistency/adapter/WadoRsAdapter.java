package com.imagingai.consistency.adapter;

import com.imagingai.consistency.attrtree.Attributes;
import com.imagingai.consistency.attrtree.DicomJsonParser;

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
import java.util.Map;

/**
 * WADO-RS multipart/related 取回适配器。
 *
 * <p>GET {base}/studies/{suid}/series/{seuid}/instances，Accept 协商
 * multipart/related；每分段解析成同一棵属性树并按 00080018 SOPInstanceUID 归位；
 * 以 0040A040 ContentSequence 存在性识别 SR，其余对象只登记不解析。
 * 边界缺失 / 缺段 / 段号乱序抛 PACS_MULTIPART_TRUNCATED；无 SR 抛 PACS_SR_MISSING；
 * 已取回对象不足时登记「对象缺失」并返回部分结论，不伪造报告内容。</p>
 */
public final class WadoRsAdapter implements FetchAdapter<WadoObject> {

    private final QidoConfig config;
    private final HttpClient client;

    public WadoRsAdapter(QidoConfig config) {
        this.config = config;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(config.timeoutMs()))
                .build();
    }

    @Override
    public FetchResult<WadoObject> fetch(FetchQuery query) throws FetchException {
        String studyUid = requiredOption(query, "studyUid");
        String seriesUid = requiredOption(query, "seriesUid");
        String url = base() + "studies/" + enc(studyUid) + "/series/" + enc(seriesUid) + "/instances";

        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(config.timeoutMs()))
                    .header("Authorization", "Bearer " + config.token())
                    .header("X-DICOM-AE", config.ae())
                    .header("Accept", "multipart/related; type=\"application/dicom+json\"")
                    .GET()
                    .build();
        } catch (RuntimeException e) {
            throw new FetchException("PACS_BAD_URL", "WADO-RS URL 非法：" + url, e);
        }
        HttpResponse<byte[]> response;
        try {
            response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (HttpTimeoutException e) {
            throw new FetchException("PACS_TIMEOUT", "WADO-RS 取回超时：" + config.timeoutMs() + "ms", e);
        } catch (IOException e) {
            throw new FetchException("PACS_UNAUTHORIZED_OR_NETWORK",
                    "WADO-RS 网络错误：" + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FetchException("PACS_INTERRUPTED", "WADO-RS 取回被中断", e);
        }
        int status = response.statusCode();
        if (status == 401) {
            throw new FetchException("PACS_UNAUTHORIZED", "WADO-RS 凭据无效或缺失（401）");
        }
        if (status == 404) {
            throw new FetchException("PACS_NOT_FOUND", "WADO-RS 研究/序列不存在（404）");
        }
        if (status != 200) {
            throw new FetchException("PACS_HTTP_ERROR", "WADO-RS 返回 " + status);
        }
        String contentType = response.headers().firstValue("Content-Type").orElse(null);
        List<WadoMultipartParser.Part> parts = WadoMultipartParser.parse(contentType, response.body());

        List<WadoObject> objects = new ArrayList<>();
        List<String> dirty = new ArrayList<>();
        Map<String, WadoObject> byUid = new LinkedHashMap<>();
        for (WadoMultipartParser.Part part : parts) {
            Attributes attrs;
            try {
                attrs = DicomJsonParser.parse(part.body());
            } catch (IOException e) {
                dirty.add("段 " + part.partNumber() + " 不是合法 DICOM JSON：" + e.getMessage());
                continue;
            }
            String sopUid = attrs.string("00080018");
            if (sopUid == null || sopUid.isBlank()) {
                dirty.add("段 " + part.partNumber() + " 缺少 00080018 SOPInstanceUID");
                continue;
            }
            boolean sr = attrs.contains("0040A040");
            WadoObject obj = new WadoObject(part.partNumber(), sopUid, attrs, sr);
            if (byUid.putIfAbsent(sopUid, obj) == null) {
                objects.add(obj);
            } else {
                dirty.add("段 " + part.partNumber() + " SOPInstanceUID 重复：" + sopUid);
            }
        }
        boolean hasSr = objects.stream().anyMatch(WadoObject::sr);
        if (!hasSr) {
            throw new FetchException("PACS_SR_MISSING",
                    "WADO-RS 取回 " + objects.size() + " 个对象但无 SR（0040A040 ContentSequence 缺失），"
                            + "不伪造报告内容");
        }

        List<String> missing = new ArrayList<>();
        String expectedParts = query.options().get("expectedParts");
        if (expectedParts != null && !expectedParts.isBlank()) {
            int expected;
            try {
                expected = Integer.parseInt(expectedParts);
            } catch (NumberFormatException e) {
                throw new FetchException("PACS_BAD_QUERY", "expectedParts 必须是整数：" + expectedParts);
            }
            if (expected > objects.size()) {
                missing.add("对象缺失：请求 " + expected + " 个实例，实际归位 " + objects.size() + " 个");
            }
        }
        if (query.options().containsKey("expectedSopUid")) {
            String expectedUid = query.options().get("expectedSopUid");
            if (expectedUid != null && !byUid.containsKey(expectedUid)) {
                missing.add("对象缺失：" + expectedUid);
            }
        }
        return new FetchResult<>(objects, missing, dirty, "wado-rs", null);
    }

    private String base() {
        return config.baseUrl().endsWith("/") ? config.baseUrl() : config.baseUrl() + "/";
    }

    private static String requiredOption(FetchQuery query, String key) throws FetchException {
        String value = query.options().get(key);
        if (value == null || value.isBlank()) {
            throw new FetchException("PACS_BAD_QUERY", "WADO-RS 缺少必需查询参数：" + key);
        }
        return value;
    }

    private static String enc(String raw) {
        return URLEncoder.encode(raw, StandardCharsets.UTF_8);
    }
}
