package com.imagingai.consistency.adapter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DICOM 上层协议（PS3.8）最小 PDU 与 DIMSE 命令/数据集编解码。
 *
 * <p>仅实现 Study Root Query/Retrieve Information Model - FIND 所需的
 * A-ASSOCIATE-RQ / AC / RJ、P-DATA-TF、A-RELEASE-RQ / RP、A-ABORT，
 * 以及 Implicit VR Little Endian（1.2.840.10008.1.2）命令集与数据集。
 * 只用于本院 PACS 的 C-FIND 检索，不搬运影像像素。</p>
 */
final class DimsePdu {

    static final String STUDY_ROOT_FIND_UID = "1.2.840.10008.5.1.4.1.2.2.1";
    static final String IMPLICIT_VR_LE = "1.2.840.10008.1.2";

    static final int PDU_ASSOCIATE_RQ = 0x01;
    static final int PDU_ASSOCIATE_AC = 0x02;
    static final int PDU_ASSOCIATE_RJ = 0x03;
    static final int PDU_DATA_TF = 0x04;
    static final int PDU_RELEASE_RQ = 0x05;
    static final int PDU_RELEASE_RP = 0x06;
    static final int PDU_ABORT = 0x07;

    static final int COMMAND_C_FIND_RQ = 0x0020;
    static final int COMMAND_C_FIND_RSP = 0x8020;

    static final int STATUS_PENDING = 0xFF00;
    static final int STATUS_SUCCESS = 0x0000;

    private DimsePdu() {
    }

    /** 读一个完整 PDU：1B type + 1B reserved + 4B length + payload。 */
    static Pdu readPdu(InputStream in) throws IOException {
        byte[] head = readFully(in, 6);
        int type = head[0] & 0xFF;
        long length = u32(head, 2);
        if (length < 0 || length > 64L * 1024 * 1024) {
            throw new IOException("PDU 长度非法：" + length);
        }
        byte[] payload = readFully(in, (int) length);
        return new Pdu(type, payload);
    }

    static void writePdu(OutputStream out, int type, byte[] payload) throws IOException {
        out.write(type);
        out.write(0);
        out.write(i32(payload.length));
        out.write(payload);
        out.flush();
    }

    static byte[] associateRq(String callingAe, String calledAe) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(0);                           // protocol version（大端 0x0001）
        body.write(1);
        body.write(0);                           // reserved
        body.write(0);
        writeAe(body, callingAe);                // calling AE (16)
        writeAe(body, calledAe);                 // called AE (16)
        writeZeros(body, 32);                    // reserved

        ByteArrayOutputStream pc = new ByteArrayOutputStream();
        pc.write(0x10);
        pc.write(0);
        int uidPad = STUDY_ROOT_FIND_UID.length() % 2;
        int tsPad = IMPLICIT_VR_LE.length() % 2;
        int abstractItemLen = 2 + STUDY_ROOT_FIND_UID.length() + uidPad;
        int transferItemLen = 2 + IMPLICIT_VR_LE.length() + tsPad;
        byte[] pcBody = new byte[4 + (2 + abstractItemLen) + (2 + transferItemLen)];
        ByteBuffer bb = ByteBuffer.wrap(pcBody).order(ByteOrder.LITTLE_ENDIAN);
        bb.put((byte) 1);                        // presentation context id
        bb.put((byte) 0);
        bb.putShort((short) (pcBody.length - 4));
        bb.putShort((short) abstractItemLen);
        bb.put(STUDY_ROOT_FIND_UID.getBytes(StandardCharsets.US_ASCII));
        if (STUDY_ROOT_FIND_UID.length() % 2 != 0) {
            bb.put((byte) 0);
        }
        bb.put((byte) 0x40);                     // transfer syntax sub-item
        bb.put((byte) 0);
        bb.putShort((short) (2 + IMPLICIT_VR_LE.length() + (IMPLICIT_VR_LE.length() % 2)));
        bb.put(IMPLICIT_VR_LE.getBytes(StandardCharsets.US_ASCII));
        if (IMPLICIT_VR_LE.length() % 2 != 0) {
            bb.put((byte) 0);
        }
        byte[] pcLenBytes = i16(pcBody.length);
        pc.write(pcLenBytes, 0, pcLenBytes.length);
        pc.write(pcBody, 0, pcBody.length);
        byte[] pcBytes = pc.toByteArray();
        body.write(pcBytes, 0, pcBytes.length);

        byte[] maxPdu = new byte[] {0x51, 0, 0, 0, 4, 0, 0, 16, 0};
        body.write(0x50);
        body.write(0);
        byte[] uiLenBytes = i16(maxPdu.length);
        body.write(uiLenBytes, 0, uiLenBytes.length);
        body.write(maxPdu, 0, maxPdu.length);
        return body.toByteArray();
    }

    /** 解析 A-ASSOCIATE-AC：返回被接受的抽象语法 / 传输语法 / 对端 AE 与协商结果。 */
    static AssociateAccept associateAc(byte[] payload) throws IOException {
        if (payload.length < 68) {
            throw new IOException("A-ASSOCIATE-AC 长度不足");
        }
        ByteBuffer bb = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN);
        int version = bb.getShort() & 0xFFFF;
        bb.getShort(); // reserved
        bb.order(ByteOrder.LITTLE_ENDIAN);
        String calledAe = ascii(bb, 16).trim();
        bb.get(new byte[32]); // reserved
        String abstractSyntax = null;
        String transferSyntax = null;
        Integer acceptResult = null;
        while (bb.remaining() >= 4) {
            int itemType = bb.get() & 0xFF;
            bb.get();
            int itemLen = bb.getShort() & 0xFFFF;
            if (itemLen > bb.remaining()) {
                throw new IOException("A-ASSOCIATE-AC 子项越界");
            }
            int end = bb.position() + itemLen;
            if (itemType == 0x21 && itemLen >= 8) {
                bb.get(); // context id
                bb.get(); // reserved
                int result = bb.get() & 0xFF;
                bb.get(); // reserved
                int tsLen = bb.getShort() & 0xFFFF;
                String ts = ascii(bb, Math.min(tsLen, Math.max(0, end - bb.position()))).trim();
                acceptResult = result;
                abstractSyntax = STUDY_ROOT_FIND_UID;
                transferSyntax = ts;
            }
            bb.position(end);
        }
        return new AssociateAccept(version, calledAe, abstractSyntax, transferSyntax, acceptResult);
    }

    static AssociateReject associateRj(byte[] payload) throws IOException {
        if (payload.length < 4) {
            throw new IOException("A-ASSOCIATE-RJ 长度不足");
        }
        return new AssociateReject(payload[1] & 0xFF, payload[2] & 0xFF, payload[3] & 0xFF);
    }

    static byte[] releaseRq() {
        return new byte[4];
    }

    static byte[] abort() {
        return new byte[] {0, 0, 0, 0};
    }

    static byte[] pData(int contextId, byte[] data) {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        byte[] pdvLen = i32(data.length + 4);
        payload.write(pdvLen, 0, pdvLen.length);
        payload.write(contextId);
        payload.write(0);
        payload.write(0);
        payload.write(0);
        payload.write(data, 0, data.length);
        return payload.toByteArray();
    }

    /** 从 P-DATA-TF 中取出所有 PDV 的数据段。 */
    static List<byte[]> pdvFragments(byte[] payload) throws IOException {
        ByteBuffer bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN);
        List<byte[]> fragments = new ArrayList<>();
        while (bb.remaining() >= 4) {
            int len = bb.getInt();
            if (len < 4 || len - 4 > bb.remaining()) {
                throw new IOException("P-DATA-TF 片段长度非法：" + len);
            }
            bb.get(); // context id
            bb.get(new byte[3]); // reserved
            byte[] fragment = new byte[len - 4];
            bb.get(fragment);
            fragments.add(fragment);
        }
        return fragments;
    }

    static byte[] cFindRq(int messageId, Map<String, String> keys) {
        Map<Integer, String> command = new LinkedHashMap<>();
        command.put(0x00000002, STUDY_ROOT_FIND_UID);
        command.put(0x00000100, u16Value(COMMAND_C_FIND_RQ));
        command.put(0x00000110, u16Value(messageId));
        command.put(0x00000800, u16Value(0x0000)); // 0x0101=无数据集，其余=有数据集
        byte[] commandBytes = encodeImplicit(command);

        Map<Integer, String> dataset = new LinkedHashMap<>();
        dataset.put(0x00080052, "STUDY");
        keys.forEach((k, v) -> {
            if (v != null && !v.isBlank()) {
                dataset.put(tagOf(k), v);
            }
        });
        byte[] datasetBytes = encodeImplicit(dataset);

        byte[] merged = new byte[commandBytes.length + datasetBytes.length];
        System.arraycopy(commandBytes, 0, merged, 0, commandBytes.length);
        System.arraycopy(datasetBytes, 0, merged, commandBytes.length, datasetBytes.length);
        return merged;
    }

    /** 解析一个 C-FIND-RSP 的 DIMSE 消息：命令集 + 可选数据集。 */
    static CFindResponse cFindRsp(byte[] message) throws IOException {
        Map<Integer, String> command = decodeImplicit(message, 0, true);
        String statusHex = command.get(0x00000900);
        int status = statusHex == null ? -1 : Integer.parseInt(statusHex, 16);
        String errorComment = command.get(0x00000902);
        boolean hasDataset = !"0101".equals(command.get(0x00000800));
        Map<Integer, String> dataset = hasDataset
                ? responseDataset(message, commandByteLength(message))
                : Map.of();
        return new CFindResponse(status, errorComment, dataset);
    }

    static int tagOf(String keyword) {
        return switch (keyword) {
            case "StudyInstanceUID" -> 0x0020000D;
            case "AccessionNumber" -> 0x00080050;
            case "StudyID" -> 0x00200010;
            case "StudyDate" -> 0x00080020;
            case "Modality" -> 0x00080060;
            default -> throw new IllegalArgumentException("不支持的 C-FIND 查询键：" + keyword);
        };
    }

    private static byte[] encodeImplicit(Map<Integer, String> elements) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        elements.forEach((tag, value) -> {
            byte[] raw = value.getBytes(StandardCharsets.US_ASCII);
            if (raw.length % 2 != 0) {
                raw = java.util.Arrays.copyOf(raw, raw.length + 1);
            }
            int group = (tag >> 16) & 0xFFFF;
            int element = tag & 0xFFFF;
            out.write(group & 0xFF);
            out.write((group >> 8) & 0xFF);
            out.write(element & 0xFF);
            out.write((element >> 8) & 0xFF);
            byte[] lenBytes = i32(raw.length);
            out.write(lenBytes, 0, lenBytes.length);
            out.write(raw, 0, raw.length);
        });
        return out.toByteArray();
    }

    private static int commandByteLength(byte[] message) throws IOException {
        int pos = 0;
        while (pos + 8 <= message.length) {
            int start = pos;
            int group = message[pos] & 0xFF | ((message[pos + 1] & 0xFF) << 8);
            int len = (int) u32(message, pos + 4);
            if (len < 0 || pos + 8 + len > message.length) {
                throw new IOException("DIMSE 命令集长度越界");
            }
            if (group != 0x0000) {
                return start;
            }
            pos += 8 + len;
        }
        return pos;
    }

    private static Map<Integer, String> decodeImplicit(byte[] message, int offset, boolean commandOnly)
            throws IOException {
        Map<Integer, String> result = new LinkedHashMap<>();
        int pos = offset;
        while (pos + 8 <= message.length) {
            int group = message[pos] & 0xFF | ((message[pos + 1] & 0xFF) << 8);
            if (commandOnly && group != 0x0000) {
                break;
            }
            int element = message[pos + 2] & 0xFF | ((message[pos + 3] & 0xFF) << 8);
            long len = u32(message, pos + 4);
            if (len < 0 || pos + 8 + len > message.length) {
                throw new IOException("DIMSE 元素长度越界");
            }
            int tag = (group << 16) | element;
            byte[] value = java.util.Arrays.copyOfRange(message, pos + 8, pos + 8 + (int) len);
            if (tag == 0x00000002 || tag == 0x00000902 || tag == 0x00000010) {
                result.put(tag, new String(value, StandardCharsets.US_ASCII).trim().replace("\0", ""));
            } else if (len >= 2) {
                result.put(tag, String.format("%04X", value[0] & 0xFF | ((value[1] & 0xFF) << 8)));
            }
            pos += 8 + (int) len;
        }
        return result;
    }

    private static Map<Integer, String> decodeDataset(byte[] message, int offset) throws IOException {
        Map<Integer, String> result = new LinkedHashMap<>();
        int pos = offset;
        while (pos + 8 <= message.length) {
            int group = message[pos] & 0xFF | ((message[pos + 1] & 0xFF) << 8);
            int element = message[pos + 2] & 0xFF | ((message[pos + 3] & 0xFF) << 8);
            long len = u32(message, pos + 4);
            if (len < 0 || pos + 8 + len > message.length) {
                throw new IOException("DICOM 数据集元素长度越界");
            }
            int tag = (group << 16) | element;
            String value = new String(message, pos + 8, (int) len, StandardCharsets.US_ASCII)
                    .trim().replace("\0", "");
            result.put(tag, value);
            pos += 8 + (int) len;
        }
        return result;
    }

    /** 用隐式 VR 解析 Study 级 C-FIND 响应数据集。 */
    static Map<Integer, String> responseDataset(byte[] message, int offset) throws IOException {
        return decodeDataset(message, offset);
    }

    private static void writeAe(ByteArrayOutputStream out, String ae) {
        byte[] raw = ae.getBytes(StandardCharsets.US_ASCII);
        byte[] padded = new byte[16];
        System.arraycopy(raw, 0, padded, 0, Math.min(raw.length, 16));
        out.write(padded, 0, 16);
    }

    private static void writeU16(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >> 8) & 0xFF);
    }

    private static void writeZeros(ByteArrayOutputStream out, int count) {
        out.write(new byte[count], 0, count);
    }

    private static byte[] i16(int value) {
        return new byte[] {(byte) (value & 0xFF), (byte) ((value >> 8) & 0xFF)};
    }

    private static byte[] i32(int value) {
        return new byte[] {(byte) (value & 0xFF), (byte) ((value >> 8) & 0xFF),
                (byte) ((value >> 16) & 0xFF), (byte) ((value >> 24) & 0xFF)};
    }

    private static long u32(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFFL)
                | ((bytes[offset + 1] & 0xFFL) << 8)
                | ((bytes[offset + 2] & 0xFFL) << 16)
                | ((bytes[offset + 3] & 0xFFL) << 24);
    }

    private static String u16Value(int value) {
        return String.format("%04X", value);
    }

    private static String ascii(ByteBuffer bb, int len) {
        byte[] raw = new byte[len];
        bb.get(raw);
        return new String(raw, StandardCharsets.US_ASCII);
    }

    private static byte[] readFully(InputStream in, int len) throws IOException {
        byte[] out = new byte[len];
        int read = 0;
        while (read < len) {
            int n = in.read(out, read, len - read);
            if (n < 0) {
                throw new IOException("DIMSE 连接提前关闭，已读 " + read + "/" + len);
            }
            read += n;
        }
        return out;
    }

    record Pdu(int type, byte[] payload) {
    }

    record AssociateAccept(int protocolVersion, String calledAe, String abstractSyntax,
                           String transferSyntax, Integer acceptResult) {
    }

    record AssociateReject(int result, int source, int reason) {
    }

    record CFindResponse(int status, String errorComment, Map<Integer, String> dataset) {
    }
}
