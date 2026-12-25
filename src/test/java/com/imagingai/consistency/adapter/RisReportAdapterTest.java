package com.imagingai.consistency.adapter;

import com.imagingai.consistency.model.ReportFinding;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** RIS REST 报告适配器：本地 HTTP 替身上成功 / 未归档 / 字段缺失 / 多版本四类断言。 */
class RisReportAdapterTest {

    private HttpServer server;
    private final AtomicReference<String> requestPath = new AtomicReference<>();
    private final AtomicReference<String> authHeader = new AtomicReference<>();

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void successPathParsesStructuredFindings() throws Exception {
        start(200, "{\"accession_no\":\"ACC-0001\",\"report_id\":\"RPT-001\","
                + "\"modality\":\"CT\",\"report_time\":\"2026-12-01 10:00\",\"version\":\"v2\","
                + "\"findings\":[{\"site_text\":\"右下肺\",\"size_value\":8.2,\"size_unit\":\"mm\",\"quantity\":1}]}");
        FetchResult<ReportFinding> result = adapter().fetch(new FetchQuery("B-1", null,
                Map.of("accession_no", "ACC-0001", "exam_no", "EXAM-0001")));
        assertEquals(1, result.records().size());
        ReportFinding finding = result.records().get(0);
        assertEquals("EXAM-0001", finding.examNo());
        assertEquals("右下肺", finding.siteText());
        assertEquals(8.2, finding.sizeValue());
        assertEquals("mm", finding.sizeUnit());
        assertEquals(1, finding.quantity());
        assertTrue(result.missing().isEmpty());
        assertTrue(requestPath.get().contains("accession_no=ACC-0001"));
        assertEquals("Bearer ris-token", authHeader.get());
    }

    @Test
    void unarchivedOr404MarksReportMissingNotInconsistent() throws Exception {
        start(404, "{\"error\":\"report not archived\"}");
        FetchException ex = assertThrows(FetchException.class,
                () -> adapter().fetch(new FetchQuery("B-1", null, Map.of("accession_no", "ACC-9999"))));
        assertEquals("RIS_REPORT_MISSING", ex.errorCode());
        assertTrue(ex.getMessage().contains("未归档"));
        assertFalse(ex.getMessage().contains("不一致"));
    }

    @Test
    void missingFieldsAreNullAndRegisteredAsNotFetched() throws Exception {
        start(200, "{\"accession_no\":\"ACC-0002\",\"report_id\":\"RPT-002\","
                + "\"report_time\":\"2026-12-01 10:00\",\"version\":\"v1\","
                + "\"findings\":[{\"site_text\":\"左肺上叶\",\"size_unit\":\"mm\"}]}");
        FetchResult<ReportFinding> result = adapter().fetch(new FetchQuery("B-1", null,
                Map.of("accession_no", "ACC-0002", "exam_no", "EXAM-0002")));
        assertEquals(1, result.records().size());
        assertNull(result.records().get(0).sizeValue());
        assertNull(result.records().get(0).quantity());
        assertTrue(result.missing().stream().anyMatch(s -> s.contains("size_value")));
        assertTrue(result.missing().stream().anyMatch(s -> s.contains("quantity")));
        assertTrue(result.missing().stream().anyMatch(s -> s.contains("未取数")));
    }

    @Test
    void multipleVersionsPickLatestArchivedAndKeepVersion() throws Exception {
        start(200, "{\"reports\":["
                + "{\"accession_no\":\"ACC-0003\",\"report_id\":\"RPT-003-v1\",\"report_time\":\"2026-12-01 09:00\","
                + "\"version\":\"v1\",\"findings\":[{\"site_text\":\"右下肺\",\"size_value\":8.0,\"size_unit\":\"mm\",\"quantity\":1}]},"
                + "{\"accession_no\":\"ACC-0003\",\"report_id\":\"RPT-003-v2\",\"report_time\":\"2026-12-02 14:30\","
                + "\"version\":\"v2\",\"findings\":[{\"site_text\":\"右下肺\",\"size_value\":8.4,\"size_unit\":\"mm\",\"quantity\":1}]}]}");
        RisReport report = adapter().fetchReport(new FetchQuery("B-1", null, Map.of("accession_no", "ACC-0003")));
        assertEquals("RPT-003-v2", report.reportId());
        assertEquals("v2", report.version());
        assertEquals("2026-12-02 14:30", report.reportTime());
        assertEquals(8.4, report.findings().get(0).sizeValue());
    }

    private RisReportAdapter adapter() {
        return new RisReportAdapter(new RisConfig("http://127.0.0.1:" + server.getAddress().getPort(),
                "ris-token", 3000));
    }

    private void start(int status, String body) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requestPath.set(exchange.getRequestURI().toString());
            authHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }
}
