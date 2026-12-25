package com.imagingai.consistency.adapter;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** WADO-RS multipart 适配器：本地 HTTP 替身上成功路径 + 缺段 / 边界缺失 / 缺 SR 三类失败路径。 */
class WadoRsAdapterTest {

    private HttpServer server;
    private final AtomicReference<String> acceptHeader = new AtomicReference<>();
    private final AtomicReference<String> requestPath = new AtomicReference<>();

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void successPathParsesSrAndRegistersOtherObject() throws Exception {
        start(200, "multipart/related; boundary=WADO_BND", multipart(
                "1.2.826.0.1.3680043.8.111.1", srJson("右下肺结节"),
                "1.2.826.0.1.3680043.8.111.2", nonSrJson()));
        FetchResult<WadoObject> result = adapter().fetch(new FetchQuery("B-1", null, Map.of(
                "studyUid", "1.2.826.0.1.3680043.8.111",
                "seriesUid", "1.2.826.0.1.3680043.8.111.10",
                "expectedParts", "3")));
        assertEquals(2, result.records().size());
        WadoObject sr = result.records().get(0);
        assertTrue(sr.sr());
        assertEquals("1.2.826.0.1.3680043.8.111.1", sr.sopInstanceUid());
        assertEquals("右下肺结节", sr.attributes().nested("0040A040", "0040A160").first());
        assertFalse(result.records().get(1).sr());
        assertEquals(1, result.missing().size());
        assertTrue(result.missing().get(0).contains("对象缺失"));
        assertTrue(result.dirty().isEmpty());
        assertTrue(requestPath.get().contains("/studies/1.2.826.0.1.3680043.8.111/series/"));
        assertTrue(acceptHeader.get().contains("multipart/related"));
    }

    @Test
    void missingPartNumberFailsWithTruncatedCode() throws Exception {
        String body = "--WADO_BND\r\n"
                + "Content-Type: application/dicom+json\r\nContent-ID: <part=1>\r\n\r\n"
                + srJson("右下肺结节") + "\r\n"
                + "--WADO_BND\r\n"
                + "Content-Type: application/dicom+json\r\nContent-ID: <part=3>\r\n\r\n"
                + nonSrJson() + "\r\n"
                + "--WADO_BND--\r\n";
        start(200, "multipart/related; boundary=WADO_BND", body);
        FetchException ex = assertThrows(FetchException.class, () -> adapter().fetch(new FetchQuery(
                "B-1", null, Map.of("studyUid", "S1", "seriesUid", "SE1"))));
        assertEquals("PACS_MULTIPART_TRUNCATED", ex.errorCode());
        assertTrue(ex.getMessage().contains("段号乱序或缺段"));
    }

    @Test
    void missingBoundaryFailsWithTruncatedCode() throws Exception {
        start(200, "multipart/related", multipart(
                "1.2.826.0.1.3680043.8.111.1", srJson("右下肺结节"),
                "1.2.826.0.1.3680043.8.111.2", nonSrJson()));
        FetchException ex = assertThrows(FetchException.class, () -> adapter().fetch(new FetchQuery(
                "B-1", null, Map.of("studyUid", "S1", "seriesUid", "SE1"))));
        assertEquals("PACS_MULTIPART_TRUNCATED", ex.errorCode());
    }

    @Test
    void truncatedBodyWithoutClosingBoundaryFails() throws Exception {
        String body = "--WADO_BND\r\nContent-Type: application/dicom+json\r\n\r\n"
                + srJson("右下肺结节") + "\r\n";
        start(200, "multipart/related; boundary=WADO_BND", body);
        FetchException ex = assertThrows(FetchException.class, () -> adapter().fetch(new FetchQuery(
                "B-1", null, Map.of("studyUid", "S1", "seriesUid", "SE1"))));
        assertEquals("PACS_MULTIPART_TRUNCATED", ex.errorCode());
    }

    @Test
    void noSrObjectFailsWithoutFabricatingReport() throws Exception {
        start(200, "multipart/related; boundary=WADO_BND", multipart(
                "1.2.826.0.1.3680043.8.111.2", nonSrJson(),
                "1.2.826.0.1.3680043.8.111.3", nonSrJson()));
        FetchException ex = assertThrows(FetchException.class, () -> adapter().fetch(new FetchQuery(
                "B-1", null, Map.of("studyUid", "S1", "seriesUid", "SE1"))));
        assertEquals("PACS_SR_MISSING", ex.errorCode());
    }

    private WadoRsAdapter adapter() {
        return new WadoRsAdapter(new QidoConfig("http://127.0.0.1:" + server.getAddress().getPort(),
                "test-token", "IMAGINGAI", 3000));
    }

    private void start(int status, String contentType, String body) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            acceptHeader.set(exchange.getRequestHeaders().getFirst("Accept"));
            requestPath.set(exchange.getRequestURI().getPath());
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    private static String multipart(String uid1, String json1, String uid2, String json2) {
        return "--WADO_BND\r\nContent-Type: application/dicom+json\r\nContent-ID: <part=1>\r\n\r\n"
                + json1 + "\r\n"
                + "--WADO_BND\r\nContent-Type: application/dicom+json\r\nContent-ID: <part=2>\r\n\r\n"
                + json2 + "\r\n"
                + "--WADO_BND--\r\n";
    }

    private static String srJson(String text) {
        return "{\"00080018\":{\"vr\":\"UI\",\"Value\":[\"1.2.826.0.1.3680043.8.111.1\"]},"
                + "\"0040A040\":{\"vr\":\"SQ\",\"Value\":[{"
                + "\"0040A160\":{\"vr\":\"UT\",\"Value\":[\"" + text + "\"]}}]}}";
    }

    private static String nonSrJson() {
        return "{\"00080018\":{\"vr\":\"UI\",\"Value\":[\"1.2.826.0.1.3680043.8.111.2\"]},"
                + "\"00080060\":{\"vr\":\"CS\",\"Value\":[\"CT\"]}}";
    }
}
