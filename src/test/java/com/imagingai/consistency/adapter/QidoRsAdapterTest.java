package com.imagingai.consistency.adapter;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** QIDO-RS 成功路径、分页游标、五类失败路径与环境变量启动失败断言。 */
class QidoRsAdapterTest {

    private static final String STUDY = """
            {"0020000D":{"vr":"UI","Value":["2.25.1000.1"]},
             "00080050":{"vr":"SH","Value":["ACC-S0001"]},
             "00200010":{"vr":"SH","Value":["EXAM-S0001"]},
             "00080020":{"vr":"DA","Value":["20260101"]},
             "00080060":{"vr":"CS","Value":["CT"]}}
            """;

    @Test
    void 成功路径带Bearer与includefield并保留游标() throws Exception {
        try (StubServer server = new StubServer(200, "[" + STUDY + "," + STUDY.replace("1000.1", "1000.2")
                .replace("S0001", "S0002") + "]", 0)) {
            QidoRsAdapter adapter = new QidoRsAdapter(config(server, 3000));
            FetchQuery query = new FetchQuery("BATCH-Q", null, Map.of(
                    "limit", "2", "offset", "0", "StudyDate", "20260101", "Modality", "CT"));

            FetchResult<ExamRecord> result = adapter.fetch(query);

            assertEquals(2, result.records().size());
            assertEquals("2.25.1000.1", result.records().get(0).studyInstanceUid());
            assertEquals("ACC-S0002", result.records().get(1).accessionNo());
            assertEquals("EXAM-S0002", result.records().get(1).examNo());
            assertEquals("CT", result.records().get(0).modality());
            assertEquals("BATCH-Q", result.records().get(0).sourceBatch());
            assertEquals("2", result.nextCursor(), "满页时保留下一页游标");
            assertTrue(server.lastRequest().contains("includefield="));
            assertTrue(server.lastRequest().contains("StudyDate=20260101"));
            assertTrue(server.lastRequest().contains("limit=2"));
            assertTrue(server.lastHeaders().contains("Authorization: Bearer test-token"));
        }
    }

    @Test
    void 空结果与不满页不保留游标() throws Exception {
        try (StubServer server = new StubServer(200, "[" + STUDY + "]", 0)) {
            QidoRsAdapter adapter = new QidoRsAdapter(config(server, 3000));
            FetchResult<ExamRecord> result = adapter.fetch(new FetchQuery("B", null, Map.of("limit", "5")));
            assertEquals(1, result.records().size());
            assertNull(result.nextCursor());
        }
    }

    @Test
    void 五类失败路径各有独立错误码() throws Exception {
        expectCode(401, "unauthorized", 0, 3000, "QIDO_UNAUTHORIZED");
        expectCode(404, "not found", 0, 3000, "QIDO_NOT_FOUND");
        expectCode(200, "[]", 0, 3000, "QIDO_EMPTY_RESULT");
        expectCode(400, "unsupported includefield: 0020000D", 0, 3000,
                "QIDO_INCLUDEFIELD_UNSUPPORTED");
        expectCode(200, STUDY, 500, 100, "QIDO_TIMEOUT");
    }

    @Test
    void 缺少环境变量即启动失败() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> QidoConfig.fromEnv(key -> null));
        assertTrue(e.getMessage().contains("CF_PACS_BASE_URL"));

        assertThrows(IllegalStateException.class, () -> QidoConfig.fromEnv(Map.of(
                "CF_PACS_BASE_URL", "http://localhost",
                "CF_PACS_TOKEN", "t",
                "CF_PACS_AE", "AE",
                "CF_PACS_TIMEOUT_MS", "abc")::get));

        QidoConfig ok = QidoConfig.fromEnv(Map.of(
                "CF_PACS_BASE_URL", "http://localhost",
                "CF_PACS_TOKEN", "t",
                "CF_PACS_AE", "AE",
                "CF_PACS_TIMEOUT_MS", "1500")::get);
        assertEquals(1500L, ok.timeoutMs());
        assertNotNull(ok.ae());
    }

    private static void expectCode(int status, String body, long delayMs, long timeoutMs,
                                   String expected) throws Exception {
        try (StubServer server = new StubServer(status, body, delayMs)) {
            QidoRsAdapter adapter = new QidoRsAdapter(config(server, timeoutMs));
            FetchException e = assertThrows(FetchException.class,
                    () -> adapter.fetch(new FetchQuery("B", null, Map.of())));
            assertEquals(expected, e.errorCode());
        }
    }

    private static QidoConfig config(StubServer server, long timeoutMs) {
        return new QidoConfig("http://127.0.0.1:" + server.port() + "/", "test-token", "AE-CF", timeoutMs);
    }

    /** 最小 HTTP 服务器：只处理一次 GET，记录请求行与头，返回固定响应。 */
    private static final class StubServer implements AutoCloseable {
        private final ServerSocket serverSocket;
        private final Thread thread;
        private final int status;
        private final String body;
        private final long delayMs;
        private volatile String lastRequest = "";
        private volatile String lastHeaders = "";

        private StubServer(int status, String body, long delayMs) throws IOException {
            this.serverSocket = new ServerSocket(0);
            this.status = status;
            this.body = body;
            this.delayMs = delayMs;
            this.thread = new Thread(this::serve);
            this.thread.start();
        }

        private int port() {
            return serverSocket.getLocalPort();
        }

        private String lastRequest() {
            return lastRequest;
        }

        private String lastHeaders() {
            return lastHeaders;
        }

        private void serve() {
            try (Socket socket = serverSocket.accept()) {
                socket.setSoTimeout(5000);
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                lastRequest = reader.readLine();
                StringBuilder headers = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null && !line.isEmpty()) {
                    headers.append(line).append('\n');
                }
                lastHeaders = headers.toString();
                if (delayMs > 0) {
                    Thread.sleep(delayMs);
                }
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                OutputStream out = socket.getOutputStream();
                out.write(("HTTP/1.1 " + status + " OK\r\n"
                        + "Content-Type: application/dicom+json\r\n"
                        + "Content-Length: " + bytes.length + "\r\n"
                        + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.write(bytes);
                out.flush();
            } catch (SocketTimeoutException ignored) {
                // 客户端超时先断开，测试只关心错误码
            } catch (IOException | InterruptedException e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        @Override
        public void close() throws IOException {
            serverSocket.close();
            try {
                thread.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
