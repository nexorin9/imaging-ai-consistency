package com.imagingai.consistency.adapter;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 失败路径与错误码矩阵：6 个 adapter 各自失败形态各一条断言，
 * 断言错误码已登记、处置建议非空、失败不静默顶替旧数据。
 */
class ErrorMatrixTest {

    @TempDir
    Path temp;

    private static final List<String> REQUIRED_CODES = List.of(
            "PACS_TIMEOUT", "PACS_UNAUTHORIZED", "PACS_NOT_FOUND", "PACS_MULTIPART_TRUNCATED",
            "C_FIND_NEGOTIATION_FAILED", "RIS_REPORT_MISSING",
            "ANNOTATION_BAD_ENCODING", "ANNOTATION_MISSING_COLUMN", "LEDGER_VIEW_UNAVAILABLE");

    @Test
    void catalogCoversAllRequiredCodesAdviceAndFixedArtifactColumns() throws Exception {
        for (String code : REQUIRED_CODES) {
            ErrorCatalog entry = ErrorCatalog.fromCode(code);
            assertEquals(code, entry.code());
            assertFalse(entry.advice().isBlank(), code + " 处置建议为空");
            assertTrue(entry.advice().matches(".*(信息科|放射科|临床数据中心|厂商).*"),
                    code + " 处置建议未写清「谁该做什么」");
            assertFalse(entry.tableColumn().isBlank());
            assertFalse(entry.summaryColumn().isBlank());
        }
        assertTrue(ErrorCatalog.values().length >= REQUIRED_CODES.size());
        Path doc = Path.of("docs/error-codes.md");
        Files.writeString(doc, "# 取数失败错误码与处置矩阵\n\n"
                + "本表由 `adapter/ErrorCatalog.java` 生成，是六个取数 adapter 失败码的唯一事实来源。\n"
                + "任何失败路径均抛带错误码的异常，不使用旧数据、默认空集顶替本批结果。\n\n"
                + ErrorCatalog.markdownTable(), StandardCharsets.UTF_8);
        String content = Files.readString(doc);
        for (String code : REQUIRED_CODES) {
            assertTrue(content.contains("`" + code + "`"));
        }
    }

    @Test
    void qidoFailureThrowsRegisteredCodeWithoutOldDataSubstitution() throws Exception {
        HttpServer server = stub(401, "application/json", "{\"error\":\"unauthorized\"}");
        try {
            QidoRsAdapter adapter = new QidoRsAdapter(new QidoConfig(
                    "http://127.0.0.1:" + server.getAddress().getPort(), "bad", "AE", 3000));
            FetchException ex = assertThrows(FetchException.class,
                    () -> adapter.fetch(new FetchQuery("B-1", null, Map.of())));
            assertEquals("QIDO_UNAUTHORIZED", ex.errorCode());
            assertFalse(ErrorCatalog.adviceOf(ex.errorCode()).isBlank());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void cFindNegotiationFailureThrowsRegisteredCodeWithoutOldDataSubstitution() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread t = new Thread(() -> {
                try (Socket s = server.accept()) {
                    DimsePdu.readPdu(s.getInputStream());
                    DimsePdu.writePdu(s.getOutputStream(), DimsePdu.PDU_ASSOCIATE_RJ,
                            new byte[] {0, 1, 0, (byte) 0xA7, 0, 3, 0});
                } catch (Exception ignored) {
                }
            });
            t.start();
            CFindAdapter adapter = new CFindAdapter(new CFindConfig("127.0.0.1", server.getLocalPort(),
                    "PACS_AE", "IMAGINGAI", 3000));
            FetchException ex = assertThrows(FetchException.class,
                    () -> adapter.fetch(new FetchQuery("B-1", null, Map.of())));
            assertEquals("C_FIND_NEGOTIATION_FAILED", ex.errorCode());
            assertFalse(ErrorCatalog.adviceOf(ex.errorCode()).isBlank());
            t.join(3000);
        }
    }

    @Test
    void wadoTruncationThrowsRegisteredCodeWithoutOldDataSubstitution() throws Exception {
        HttpServer server = stub(200, "multipart/related; boundary=B",
                "--B\r\nContent-Type: application/dicom+json\r\n\r\n{}\r\n");
        try {
            WadoRsAdapter adapter = new WadoRsAdapter(new QidoConfig(
                    "http://127.0.0.1:" + server.getAddress().getPort(), "tok", "AE", 3000));
            FetchException ex = assertThrows(FetchException.class,
                    () -> adapter.fetch(new FetchQuery("B-1", null, Map.of("studyUid", "S", "seriesUid", "SE"))));
            assertEquals("PACS_MULTIPART_TRUNCATED", ex.errorCode());
            assertFalse(ErrorCatalog.adviceOf(ex.errorCode()).isBlank());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void risUnarchivedThrowsRegisteredCodeWithoutOldDataSubstitution() throws Exception {
        HttpServer server = stub(404, "application/json", "{\"error\":\"not archived\"}");
        try {
            RisReportAdapter adapter = new RisReportAdapter(new RisConfig(
                    "http://127.0.0.1:" + server.getAddress().getPort(), "tok", 3000));
            FetchException ex = assertThrows(FetchException.class,
                    () -> adapter.fetch(new FetchQuery("B-1", null, Map.of("accession_no", "ACC-1"))));
            assertEquals("RIS_REPORT_MISSING", ex.errorCode());
            assertFalse(ErrorCatalog.adviceOf(ex.errorCode()).isBlank());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void annotationBadEncodingAndMissingColumnThrowRegisteredCodes() throws Exception {
        Path dir = temp.resolve("drop");
        Files.createDirectories(dir);
        Files.write(dir.resolve("ai-LOT1.csv"), new byte[] {(byte) 0xFF, (byte) 0xFE});
        AnnotationDropAdapter adapter = new AnnotationDropAdapter(dir);
        FetchResult<?> decoded = adapter.fetch(new FetchQuery("B-1", dir, Map.of("delivery_batch", "LOT1")));
        assertTrue(decoded.records().isEmpty());
        assertTrue(decoded.dirty().stream().anyMatch(s -> s.contains("ANNOTATION_BAD_ENCODING")));
        assertFalse(ErrorCatalog.adviceOf("ANNOTATION_BAD_ENCODING").isBlank());

        Path dir2 = temp.resolve("missing");
        Files.createDirectories(dir2);
        Files.writeString(dir2.resolve("ai-LOT2.csv"),
                "exam_no,site_text\nEXAM-1,右下肺\n", StandardCharsets.UTF_8);
        FetchException missingColumn = assertThrows(FetchException.class,
                () -> new AnnotationDropAdapter(dir2).fetch(new FetchQuery(
                        "B-1", dir2, Map.of("delivery_batch", "LOT2"))));
        assertEquals("ANNOTATION_MISSING_COLUMN", missingColumn.errorCode());
        assertFalse(ErrorCatalog.adviceOf(missingColumn.errorCode()).isBlank());

        FetchException noDelivery = assertThrows(FetchException.class,
                () -> new AnnotationDropAdapter(temp.resolve("none")).fetch(new FetchQuery(
                        "B-1", temp.resolve("none"), Map.of("delivery_batch", "LOT3"))));
        assertEquals("ANNOTATION_NO_DELIVERY", noDelivery.errorCode());

        assertTrue(decoded.dirty().stream().allMatch(s -> s.contains("ANNOTATION_BAD_ENCODING")));
    }

    @Test
    void ledgerViewFailuresThrowRegisteredCodesWithoutOldDataSubstitution() throws Exception {
        LedgerViewConfig cfg = new LedgerViewConfig(
                "jdbc:sqlite:" + temp.resolve("absent").resolve("ledger.db"), "r", "p");
        FetchException unavailable = assertThrows(FetchException.class,
                () -> new LedgerViewAdapter(cfg).fetch(new FetchQuery(
                        "B-1", null, Map.of("batch_id", "B-1", "model_version", "v3.2"))));
        assertEquals("LEDGER_VIEW_UNAVAILABLE", unavailable.errorCode());
        assertFalse(ErrorCatalog.adviceOf(unavailable.errorCode()).isBlank());
    }

    private static HttpServer stub(int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        return server;
    }
}
