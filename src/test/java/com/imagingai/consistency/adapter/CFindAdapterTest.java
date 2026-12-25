package com.imagingai.consistency.adapter;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static com.imagingai.consistency.adapter.DimsePdu.*;
import static org.junit.jupiter.api.Assertions.*;

/** C-FIND 适配器：本地 TCP 替身上成功路径 + 协商失败 / AE 不匹配 / 超时三类失败路径。 */
class CFindAdapterTest {

    @Test
    void successPathReturnsStudyLevelRecordsAndSendsRealDimsePdu() throws Exception {
        AtomicReference<byte[]> rqCapture = new AtomicReference<>();
        AtomicReference<byte[]> commandCapture = new AtomicReference<>();
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread stub = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    socket.setSoTimeout(3000);
                    InputStream in = socket.getInputStream();
                    OutputStream out = socket.getOutputStream();
                    Pdu rq = readPdu(in);
                    assertEquals(PDU_ASSOCIATE_RQ, rq.type());
                    rqCapture.set(rq.payload());
                    writePdu(out, PDU_ASSOCIATE_AC, accept("IMAGING_PACS", 0));

                    Pdu data = readPdu(in);
                    assertEquals(PDU_DATA_TF, data.type());
                    byte[] msg = pdvFragments(data.payload()).get(0);
                    commandCapture.set(msg);
                    writePdu(out, PDU_DATA_TF, pData(1, cFindRsp(1, STATUS_PENDING, "1.2.826.0.1.3680043.8.111.1",
                            "ACC-0001", "EXAM-0001", "20261201", "CT")));
                    writePdu(out, PDU_DATA_TF, pData(1, cFindRsp(1, STATUS_PENDING, "1.2.826.0.1.3680043.8.111.2",
                            "ACC-0002", "EXAM-0002", "20261202", "CT")));
                    writePdu(out, PDU_DATA_TF, pData(1, cFindRsp(1, STATUS_SUCCESS, null, null, null, null, null)));
                    assertEquals(PDU_RELEASE_RQ, readPdu(in).type());
                    writePdu(out, PDU_RELEASE_RP, releaseRq());
                } catch (Exception ignored) {
                }
            });
            stub.start();

            CFindConfig config = new CFindConfig("127.0.0.1", server.getLocalPort(),
                    "IMAGING_PACS", "IMAGINGAI", 3000);
            FetchResult<ExamRecord> result = new CFindAdapter(config).fetch(new FetchQuery(
                    "B-2026-01", null, Map.of("StudyDate", "20261201-20261231", "Modality", "CT")));
            stub.join(3000);

            assertEquals(2, result.records().size());
            assertEquals("1.2.826.0.1.3680043.8.111.1", result.records().get(0).studyInstanceUid());
            assertEquals("ACC-0001", result.records().get(0).accessionNo());
            assertEquals("EXAM-0001", result.records().get(0).examNo());
            assertEquals("CT", result.records().get(0).modality());
            assertEquals("20261201", result.records().get(0).studyDate());
            assertEquals("B-2026-01", result.records().get(0).sourceBatch());
            assertEquals("c-find", result.sourceLabel());
            assertTrue(result.missing().isEmpty());

            String rqText = new String(rqCapture.get(), StandardCharsets.US_ASCII);
            assertTrue(rqText.contains("IMAGINGAI"));
            assertTrue(rqText.contains("IMAGING_PACS"));
            assertTrue(rqText.contains(STUDY_ROOT_FIND_UID));
            assertTrue(rqText.contains(IMPLICIT_VR_LE));
            String cmd = new String(commandCapture.get(), StandardCharsets.US_ASCII);
            assertTrue(cmd.contains("STUDY"));
            assertTrue(cmd.contains("20261201-20261231"));
            assertTrue(cmd.contains("CT"));
        }
    }

    @Test
    void negotiationRejectedFailsExplicitlyWithQidoHint() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread stub = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    readPdu(socket.getInputStream());
                    writePdu(socket.getOutputStream(), PDU_ASSOCIATE_RJ,
                            new byte[] {0, 1, 0, (byte) 0xA7, 0, 3, 0});
                } catch (Exception ignored) {
                }
            });
            stub.start();
            CFindConfig config = new CFindConfig("127.0.0.1", server.getLocalPort(),
                    "IMAGING_PACS", "IMAGINGAI", 3000);
            FetchException ex = assertThrows(FetchException.class,
                    () -> new CFindAdapter(config).fetch(new FetchQuery("B-1", null, Map.of())));
            assertEquals("C_FIND_NEGOTIATION_FAILED", ex.errorCode());
            assertTrue(ex.getMessage().contains("改用 QIDO-RS 或检查 CF_PACS_AE"));
            stub.join(3000);
        }
    }

    @Test
    void aeMismatchFailsExplicitlyWithoutSilentFallback() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread stub = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    readPdu(socket.getInputStream());
                    writePdu(socket.getOutputStream(), PDU_ASSOCIATE_AC, accept("WRONG_AE", 0));
                } catch (Exception ignored) {
                }
            });
            stub.start();
            CFindConfig config = new CFindConfig("127.0.0.1", server.getLocalPort(),
                    "IMAGING_PACS", "IMAGINGAI", 3000);
            FetchException ex = assertThrows(FetchException.class,
                    () -> new CFindAdapter(config).fetch(new FetchQuery("B-1", null, Map.of())));
            assertEquals("C_FIND_AE_MISMATCH", ex.errorCode());
            assertTrue(ex.getMessage().contains("WRONG_AE"));
            assertTrue(ex.getMessage().contains("改用 QIDO-RS 或检查 CF_PACS_AE"));
            stub.join(3000);
        }
    }

    @Test
    void timeoutFailsExplicitly() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread stub = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    Thread.sleep(600); // 故意不响应，触发客户端超时
                } catch (Exception ignored) {
                }
            });
            stub.start();
            CFindConfig config = new CFindConfig("127.0.0.1", server.getLocalPort(),
                    "IMAGING_PACS", "IMAGINGAI", 120);
            FetchException ex = assertThrows(FetchException.class,
                    () -> new CFindAdapter(config).fetch(new FetchQuery("B-1", null, Map.of())));
            assertEquals("C_FIND_TIMEOUT", ex.errorCode());
            stub.join(3000);
        }
    }

    @Test
    void configRequiresEnvironmentVariables() {
        assertThrows(IllegalStateException.class, () -> CFindConfig.fromEnv(key -> null));
        Map<String, String> env = Map.of(
                "CF_PACS_HOST", "127.0.0.1",
                "CF_PACS_PORT", "104",
                "CF_PACS_AE", "IMAGING_PACS",
                "CF_PACS_TIMEOUT_MS", "3000");
        CFindConfig cfg = CFindConfig.fromEnv(env::get);
        assertEquals("IMAGING_PACS", cfg.callingAe());
        assertEquals(104, cfg.port());
    }

    /** 本地替身构造 A-ASSOCIATE-AC。 */
    private static byte[] accept(String calledAe, int result) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        byte[] ae = new byte[16];
        byte[] src = calledAe.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(src, 0, ae, 0, Math.min(src.length, 16));
        body.write(new byte[] {0, 1, 0, 0});
        body.write(ae);
        body.write(new byte[32]);

        byte[] ts = IMPLICIT_VR_LE.getBytes(StandardCharsets.US_ASCII);
        int tsLen = ts.length + (ts.length % 2);
        int pcLen = 4 + 2 + tsLen;
        ByteBuffer pc = ByteBuffer.allocate(4 + pcLen).order(ByteOrder.LITTLE_ENDIAN);
        pc.put((byte) 0x21).put((byte) 0).putShort((short) pcLen);
        pc.put((byte) 1).put((byte) 0).put((byte) result).put((byte) 0);
        pc.putShort((short) tsLen).put(ts);
        if (ts.length % 2 != 0) {
            pc.put((byte) 0);
        }
        body.write(pc.array());
        return body.toByteArray();
    }

    /** 本地替身构造 C-FIND-RSP（隐式 VR LE）。 */
    private static byte[] cFindRsp(int messageId, int status, String uid, String accession,
                                   String examNo, String date, String modality) {
        ByteArrayOutputStream cmd = new ByteArrayOutputStream();
        addElement(cmd, 0x00000002, STUDY_ROOT_FIND_UID);
        addU16(cmd, 0x00000100, COMMAND_C_FIND_RSP);
        addU16(cmd, 0x00000110, messageId);
        addU16(cmd, 0x00000120, messageId);
        addU16(cmd, 0x00000800, status == STATUS_SUCCESS ? 0x0101 : 0x0000);
        addU16(cmd, 0x00000900, status);
        byte[] commandBytes = cmd.toByteArray();
        if (status == STATUS_SUCCESS) {
            return commandBytes;
        }
        ByteArrayOutputStream ds = new ByteArrayOutputStream();
        addElement(ds, 0x0020000D, uid);
        addElement(ds, 0x00080050, accession);
        addElement(ds, 0x00200010, examNo);
        addElement(ds, 0x00080020, date);
        addElement(ds, 0x00080060, modality);
        byte[] datasetBytes = ds.toByteArray();
        byte[] merged = new byte[commandBytes.length + datasetBytes.length];
        System.arraycopy(commandBytes, 0, merged, 0, commandBytes.length);
        System.arraycopy(datasetBytes, 0, merged, commandBytes.length, datasetBytes.length);
        return merged;
    }

    private static void addElement(ByteArrayOutputStream out, int tag, String value) {
        byte[] raw = value.getBytes(StandardCharsets.US_ASCII);
        if (raw.length % 2 != 0) {
            raw = java.util.Arrays.copyOf(raw, raw.length + 1);
        }
        writeTag(out, tag, raw.length);
        out.write(raw, 0, raw.length);
    }

    private static void addU16(ByteArrayOutputStream out, int tag, int value) {
        writeTag(out, tag, 2);
        out.write(value & 0xFF);
        out.write((value >> 8) & 0xFF);
    }

    private static void writeTag(ByteArrayOutputStream out, int tag, int len) {
        int group = (tag >> 16) & 0xFFFF;
        int element = tag & 0xFFFF;
        out.write(group & 0xFF);
        out.write((group >> 8) & 0xFF);
        out.write(element & 0xFF);
        out.write((element >> 8) & 0xFF);
        out.write(len & 0xFF);
        out.write((len >> 8) & 0xFF);
        out.write((len >> 16) & 0xFF);
        out.write((len >> 24) & 0xFF);
    }
}
