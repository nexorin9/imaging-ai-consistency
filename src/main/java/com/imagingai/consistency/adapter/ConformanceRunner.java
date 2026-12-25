package com.imagingai.consistency.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.model.Anchor;
import com.imagingai.consistency.model.ReportFinding;
import com.imagingai.consistency.parse.SiteSynonyms;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 三条路（QIDO-RS / 文件投递 / RIS REST）同一份 60 例金标准夹具的 conformance 一致性校验。
 *
 * <p>同一份 tests/gold/cases.json 投影为三种真实投递形态：DICOM JSON 响应体、
 * 厂商 CSV 投递文件、RIS REST 响应体；分别交给对应 adapter 后，
 * 与规范内部结构逐字段比对，差异落 reports/conformance-diff.md。</p>
 */
public final class ConformanceRunner {

    public static final String BATCH = "CONFORMANCE-60";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ConformanceRunner() {
    }

    public record Result(
            List<ExamRecord> expectedExams,
            List<ExamRecord> qidoExams,
            List<ReportFinding> expectedReports,
            List<ReportFinding> risReports,
            List<AiAnnotation> expectedAnnotations,
            List<AiAnnotation> droppedAnnotations,
            List<String> differences) {
    }

    /** 跑三路 conformance；reportPath 为 null 时不落盘报告。 */
    public static Result run(Path goldCases, Path reportPath) throws Exception {
        JsonNode cases = MAPPER.readTree(Files.readString(goldCases, StandardCharsets.UTF_8)).path("cases");
        SiteSynonyms synonyms = SiteSynonyms.loadDefault();
        List<ExamRecord> expectedExams = new ArrayList<>();
        List<ReportFinding> expectedReports = new ArrayList<>();
        List<AiAnnotation> expectedAnnotations = new ArrayList<>();
        ArrayNode qidoPayload = MAPPER.createArrayNode();
        ArrayNode risReports = MAPPER.createArrayNode();
        StringBuilder csv = new StringBuilder(
                "exam_no,model_version,delivery_batch,site_text,size_value,size_unit,quantity\n");

        for (int i = 0; i < cases.size(); i++) {
            JsonNode c = cases.get(i);
            JsonNode input = c.path("input");
            String examNo = input.path("exam_no").asText();
            String uid = "1.2.826.0.1.3680043.8.111." + (i + 1);
            String accession = "ACC-" + examNo;
            String date = "20261201";
            String modality = "CT";

            expectedExams.add(new ExamRecord(uid, accession, examNo, modality, date, BATCH));
            qidoPayload.add(dicomJson(uid, accession, examNo, date, modality));

            ObjectNode ris = MAPPER.createObjectNode();
            ris.put("accession_no", accession);
            ris.put("report_id", "RPT-" + examNo);
            ris.put("exam_no", examNo);
            ris.put("modality", modality);
            ris.put("report_time", "2026-12-01 10:00");
            ris.put("version", "v1");
            ArrayNode findings = ris.putArray("findings");
            for (JsonNode f : input.path("report_findings")) {
                String site = f.path("siteText").asText();
                Double size = f.path("sizeValue").isNumber() ? f.path("sizeValue").asDouble() : null;
                String unit = f.path("sizeUnit").isNull() ? null : f.path("sizeUnit").asText();
                Integer qty = f.path("quantity").isNumber() ? f.path("quantity").asInt() : null;
                boolean indeterminate = f.path("quantityIndeterminate").asBoolean(false);
                expectedReports.add(new ReportFinding(examNo, site, null, false,
                        size, unit, qty, indeterminate, site, new Anchor("ris", 1, 0, site.length())));
                ObjectNode rf = findings.addObject();
                rf.put("site_text", site);
                if (size != null) {
                    rf.put("size_value", size);
                }
                if (unit != null) {
                    rf.put("size_unit", unit);
                }
                if (qty != null) {
                    rf.put("quantity", qty);
                }
                rf.put("quantity_indeterminate", indeterminate);
            }
            risReports.add(ris);

            for (JsonNode f : input.path("ai_annotations")) {
                String rawSite = f.path("siteText").asText();
                SiteSynonyms.Match match = synonyms.normalize(rawSite);
                String site = match.recognized() ? match.rawText() : rawSite;
                String code = match.code();
                Double size = f.path("sizeValue").isNumber() ? f.path("sizeValue").asDouble() : null;
                String unit = f.path("sizeUnit").isNull() ? null : f.path("sizeUnit").asText();
                Integer qty = f.path("quantity").isNumber() ? f.path("quantity").asInt() : null;
                boolean indeterminate = f.path("quantityIndeterminate").asBoolean(false);
                String modelVersion = f.path("modelVersion").asText();
                String deliveryBatch = f.path("deliveryBatch").asText();
                String rawText = examNo + "," + modelVersion + "," + deliveryBatch + "," + site;
                expectedAnnotations.add(new AiAnnotation(examNo, modelVersion, deliveryBatch,
                        site, code, match.recognized(), size, unit, qty, indeterminate,
                        rawText, new Anchor("drop.csv", 1, 0, rawText.length()), ""));
                csv.append(examNo).append(',').append(modelVersion).append(',').append(deliveryBatch)
                        .append(',').append(site).append(',')
                        .append(size == null ? "" : size).append(',')
                        .append(unit == null ? "" : unit).append(',')
                        .append(indeterminate ? "多发" : (qty == null ? "" : qty)).append('\n');
            }
        }

        HttpServer qidoServer = startServer(MAPPER.writeValueAsString(qidoPayload), null);
        HttpServer risServer = startServer("{\"reports\":" + MAPPER.writeValueAsString(risReports) + "}",
                "accession_no=");
        Path dropDir = Files.createTempDirectory("cf-conformance-drop");
        try {
            Files.writeString(dropDir.resolve("vendor-" + BATCH + ".csv"), csv.toString(), StandardCharsets.UTF_8);
            FetchResult<ExamRecord> qido = new QidoRsAdapter(new QidoConfig(
                    "http://127.0.0.1:" + qidoServer.getAddress().getPort(), "token", "AE", 5000))
                    .fetch(new FetchQuery(BATCH, null, Map.of("limit", "100")));
            RisReportAdapter risAdapter = new RisReportAdapter(new RisConfig(
                    "http://127.0.0.1:" + risServer.getAddress().getPort(), "token", 5000));
            List<ReportFinding> risFindings = new ArrayList<>();
            for (ExamRecord exam : expectedExams) {
                risFindings.addAll(risAdapter.fetch(new FetchQuery(BATCH, null,
                        Map.of("accession_no", exam.accessionNo()))).records());
            }
            FetchResult<AiAnnotation> dropped = new AnnotationDropAdapter(dropDir)
                    .fetch(new FetchQuery(BATCH, dropDir, Map.of("delivery_batch", BATCH)));

            List<String> differences = new ArrayList<>();
            differences.addAll(ConformanceDiff.compare("ExamRecord", expectedExams, qido.records()));
            differences.addAll(ConformanceDiff.compare("ReportFinding", expectedReports, risFindings,
                    "siteCode", "siteRecognized", "rawText", "anchor"));
            differences.addAll(ConformanceDiff.compare("AiAnnotation", expectedAnnotations, dropped.records(),
                    "siteCode", "siteRecognized", "rawText", "anchor", "note"));
            if (reportPath != null) {
                writeReport(reportPath, cases.size(), expectedExams.size(), expectedReports.size(),
                        expectedAnnotations.size(), differences);
            }
            return new Result(expectedExams, qido.records(), expectedReports, risFindings,
                    expectedAnnotations, dropped.records(), differences);
        } finally {
            qidoServer.stop(0);
            risServer.stop(0);
            try (var walk = Files.walk(dropDir)) {
                for (Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(p);
                }
            }
        }
    }

    private static ObjectNode dicomJson(String uid, String accession, String examNo, String date, String modality) {
        ObjectNode node = MAPPER.createObjectNode();
        putTag(node, "0020000D", "UI", uid);
        putTag(node, "00080050", "SH", accession);
        putTag(node, "00200010", "SH", examNo);
        putTag(node, "00080020", "DA", date);
        putTag(node, "00080060", "CS", modality);
        return node;
    }

    private static void putTag(ObjectNode node, String tag, String vr, String value) {
        ObjectNode e = node.putObject(tag);
        e.put("vr", vr);
        e.putArray("Value").add(value);
    }

    private static HttpServer startServer(String body, String filterParam) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] responseBytes = bytes;
            if (filterParam != null) {
                String query = exchange.getRequestURI().getRawQuery();
                String accession = query == null ? "" : query.substring(filterParam.length());
                try {
                    JsonNode root = MAPPER.readTree(bytes);
                    ArrayNode filtered = MAPPER.createArrayNode();
                    for (JsonNode report : root.path("reports")) {
                        if (accession.equals(report.path("accession_no").asText())) {
                            filtered.add(report);
                        }
                    }
                    responseBytes = MAPPER.writeValueAsString(Map.of("reports", filtered))
                            .getBytes(StandardCharsets.UTF_8);
                } catch (IOException ignored) {
                    responseBytes = bytes;
                }
            }
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(200, responseBytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(responseBytes);
            }
        });
        server.start();
        return server;
    }

    private static void writeReport(Path reportPath, int cases, int exams, int reports, int annotations,
                                    List<String> differences) throws IOException {
        Files.createDirectories(reportPath.getParent());
        StringBuilder sb = new StringBuilder();
        sb.append("# 三路取数适配一致性差异报告\n\n");
        sb.append("- 同批样例：").append(cases).append(" 例（tests/gold/cases.json）\n");
        sb.append("- 比对规模：ExamRecord ").append(exams).append(" / ReportFinding ")
                .append(reports).append(" / AiAnnotation ").append(annotations).append('\n');
        sb.append("- 差异条数：").append(differences.size()).append('\n');
        if (differences.isEmpty()) {
            sb.append("\n无差异：QIDO-RS / 文件投递 / RIS REST 三条路产出逐字段相等。\n");
        } else {
            sb.append("\n| 差异路径 | 期望值 | 实际值 |\n|---|---|---|\n");
            for (String d : differences) {
                sb.append("- ").append(d).append('\n');
            }
        }
        Files.writeString(reportPath, sb.toString(), StandardCharsets.UTF_8);
    }
}
