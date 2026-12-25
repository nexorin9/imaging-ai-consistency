package com.imagingai.consistency.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.imagingai.consistency.model.Anchor;
import com.imagingai.consistency.model.ReportFinding;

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
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 院内 RIS REST 报告适配器。
 *
 * <p>GET {CF_RIS_BASE_URL}/api/v1/reports?accession_no=…，按 AccessionNumber 取回
 * 最新归档版本；findings 四字段 site_text / size_value / size_unit / quantity 缺一用 null，
 * 不补 0，并登记进「未取数」分项。未归档 / 404 / 空结果抛 RIS_REPORT_MISSING，
 * 不计入不一致。</p>
 */
public final class RisReportAdapter implements FetchAdapter<ReportFinding> {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final RisConfig config;
    private final HttpClient client;

    public RisReportAdapter(RisConfig config) {
        this.config = config;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(config.timeoutMs()))
                .build();
    }

    /** 取回最新归档报告（含版本号与缺字段登记）。 */
    public RisReport fetchReport(FetchQuery query) throws FetchException {
        String accessionNo = option(query, "accession_no");
        String url = base() + "api/v1/reports?accession_no=" + enc(accessionNo);
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(config.timeoutMs()))
                    .header("Authorization", "Bearer " + config.token())
                    .header("Accept", "application/json")
                    .GET()
                    .build();
        } catch (RuntimeException e) {
            throw new FetchException("RIS_BAD_URL", "RIS 报告 URL 非法：" + url, e);
        }
        HttpResponse<String> response;
        try {
            response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw new FetchException("RIS_TIMEOUT", "RIS 报告取回超时：" + config.timeoutMs() + "ms", e);
        } catch (IOException e) {
            throw new FetchException("RIS_NETWORK_ERROR", "RIS 网络错误：" + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FetchException("RIS_INTERRUPTED", "RIS 报告取回被中断", e);
        }
        int status = response.statusCode();
        String body = response.body();
        if (status == 401) {
            throw new FetchException("RIS_UNAUTHORIZED", "RIS 凭据无效或缺失（401）");
        }
        if (status == 404) {
            throw new FetchException("RIS_REPORT_MISSING", "报告缺失（未归档，404）：accession_no=" + accessionNo);
        }
        if (status != 200) {
            throw new FetchException("RIS_HTTP_ERROR", "RIS 返回 " + status + "：" + safe(body));
        }

        JsonNode root;
        try {
            root = MAPPER.readTree(body);
        } catch (IOException e) {
            throw new FetchException("RIS_BAD_RESPONSE", "RIS 响应不是合法 JSON", e);
        }
        List<JsonNode> candidates = new ArrayList<>();
        if (root != null && root.isArray()) {
            root.forEach(candidates::add);
        } else if (root != null && root.has("reports") && root.get("reports").isArray()) {
            root.get("reports").forEach(candidates::add);
        } else if (root != null && root.isObject()) {
            candidates.add(root);
        }
        if (candidates.isEmpty()) {
            throw new FetchException("RIS_REPORT_MISSING", "报告缺失（未归档，空结果）：accession_no=" + accessionNo);
        }
        JsonNode latest = candidates.stream()
                .filter(n -> !"未归档".equals(text(n, "archive_status"))
                        && !"UNARCHIVED".equalsIgnoreCase(text(n, "archive_status")))
                .max(Comparator.comparing((JsonNode n) -> text(n, "report_time") == null ? "" : text(n, "report_time"))
                        .thenComparing(n -> text(n, "version") == null ? "" : text(n, "version")))
                .orElse(null);
        if (latest == null) {
            throw new FetchException("RIS_REPORT_MISSING", "报告缺失（全部未归档）：accession_no=" + accessionNo);
        }
        return parseReport(latest, accessionNo, query);
    }

    @Override
    public FetchResult<ReportFinding> fetch(FetchQuery query) throws FetchException {
        RisReport report = fetchReport(query);
        List<String> missing = new ArrayList<>();
        for (String field : report.missingFields()) {
            missing.add("报告缺失字段：" + field + "（计入未取数，不计入不一致）");
        }
        if (report.findings().isEmpty()) {
            missing.add("报告缺失：无 findings 条目（计入未取数，不计入不一致）");
        }
        return new FetchResult<>(report.findings(), missing, List.of(), "ris-rest", null);
    }

    private RisReport parseReport(JsonNode node, String accessionNo, FetchQuery query) throws FetchException {
        String reportId = text(node, "report_id");
        if (reportId == null) {
            throw new FetchException("RIS_REPORT_MISSING", "报告缺失：缺少 report_id（accession_no=" + accessionNo + "）");
        }
        String modality = text(node, "modality");
        String reportTime = text(node, "report_time");
        String version = text(node, "version");
        if (version == null) {
            version = text(node, "report_version");
        }
        if (version == null) {
            version = "1";
        }
        String effectiveAccession = text(node, "accession_no");
        if (effectiveAccession == null) {
            effectiveAccession = accessionNo;
        }
        String examNo = query.options().get("exam_no");
        if (examNo == null || examNo.isBlank()) {
            examNo = text(node, "exam_no");
        }
        if (examNo == null || examNo.isBlank()) {
            examNo = "EXAM-" + query.batchId() + "-" + effectiveAccession;
        }

        List<String> missingFields = new ArrayList<>();
        List<ReportFinding> findings = new ArrayList<>();
        JsonNode arr = node.path("findings");
        if (arr.isArray()) {
            for (int i = 0; i < arr.size(); i++) {
                JsonNode f = arr.get(i);
                String siteText = text(f, "site_text");
                Double sizeValue = decimal(f, "size_value");
                String sizeUnit = text(f, "size_unit");
                Integer quantity = integer(f, "quantity");
                boolean quantityIndeterminate = bool(f, "quantity_indeterminate")
                        || bool(f, "quantityIndeterminate");
                if (siteText == null) {
                    missingFields.add("findings[" + i + "].site_text");
                }
                if (sizeValue == null) {
                    missingFields.add("findings[" + i + "].size_value");
                }
                if (sizeUnit == null) {
                    missingFields.add("findings[" + i + "].size_unit");
                }
                if (quantity == null) {
                    missingFields.add("findings[" + i + "].quantity");
                }
                String rawText = siteText == null ? "" : siteText
                        + (sizeValue == null ? "" : " " + sizeValue + (sizeUnit == null ? "" : sizeUnit))
                        + (quantity == null ? "" : " " + quantity);
                findings.add(new ReportFinding(examNo, siteText, null, false,
                        sizeValue, sizeUnit, quantity, quantityIndeterminate, rawText,
                        new Anchor("ris-rest:" + reportId, i + 1, 0, rawText.length())));
            }
        }
        return new RisReport(effectiveAccession, reportId, modality, reportTime, version,
                findings, missingFields);
    }

    private String base() {
        return config.baseUrl().endsWith("/") ? config.baseUrl() : config.baseUrl() + "/";
    }

    private static String option(FetchQuery query, String key) throws FetchException {
        String value = query.options().get(key);
        if (value == null || value.isBlank()) {
            throw new FetchException("RIS_BAD_QUERY", "RIS 报告缺少必需查询参数：" + key);
        }
        return value;
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isValueNode() && !v.isNull() ? v.asText() : null;
    }

    private static Double decimal(JsonNode node, String field) {
        JsonNode v = node.path(field);
        if (v.isNumber()) {
            return v.asDouble();
        }
        if (v.isTextual() && !v.asText().isBlank()) {
            try {
                return Double.parseDouble(v.asText().trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Integer integer(JsonNode node, String field) {
        JsonNode v = node.path(field);
        if (v.isNumber()) {
            return v.intValue();
        }
        if (v.isTextual() && !v.asText().isBlank()) {
            try {
                return Integer.parseInt(v.asText().trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static boolean bool(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isBoolean() && v.asBoolean();
    }

    private static String enc(String raw) {
        return URLEncoder.encode(raw, StandardCharsets.UTF_8);
    }

    private static String safe(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 200 ? s.substring(0, 200) : s;
    }
}
