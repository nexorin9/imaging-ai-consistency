package com.imagingai.consistency.adapter;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.imagingai.consistency.adapter.DimsePdu.*;

/**
 * C-FIND（DIMSE over TCP，Study Root Query/Retrieve FIND）适配器。
 *
 * <p>面向只开 C-FIND 的国产 PACS。握手（A-ASSOCIATE-RQ / AC / RJ）与
 * C-FIND-RQ / RSP 全部走真实 DIMSE PDU；协商失败、AE 不匹配、超时都显式抛
 * 带错误码的异常并提示「改用 QIDO-RS 或检查 CF_PACS_AE」，
 * 代码中不存在静默回退分支。</p>
 *
 * <p>机制对照：`dcm4che-net/.../ConnectionMonitor.java` 的连接建立/失败/拒绝五回调，
 * 与 `dcm4che-hl7/.../MLLPConnection.java` 的 NAK 显式抛错语义 —— 失败是异常，
 * 不是静默跳过。</p>
 */
public final class CFindAdapter implements FetchAdapter<ExamRecord> {

    private static final String HINT = "改用 QIDO-RS 或检查 CF_PACS_AE";

    private final CFindConfig config;

    public CFindAdapter(CFindConfig config) {
        this.config = config;
    }

    @Override
    public FetchResult<ExamRecord> fetch(FetchQuery query) throws FetchException {
        Map<String, String> keys = new LinkedHashMap<>();
        for (String key : List.of("StudyInstanceUID", "AccessionNumber", "StudyDate", "Modality", "StudyID")) {
            String value = query.options().get(key);
            if (value != null && !value.isBlank()) {
                keys.put(key, value);
            }
        }
        int limit = parseLimit(query.options().get("limit"));

        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(config.host(), config.port()), (int) config.timeoutMs());
            socket.setSoTimeout((int) config.timeoutMs());
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();

            writePdu(out, PDU_ASSOCIATE_RQ, associateRq(config.callingAe(), config.calledAe()));
            Pdu associateResponse = readPdu(in);
            if (associateResponse.type() == PDU_ASSOCIATE_RJ) {
                AssociateReject rj = associateRj(associateResponse.payload());
                throw new FetchException("C_FIND_NEGOTIATION_FAILED",
                        "C-FIND 关联被拒（result=" + rj.result() + ", source=" + rj.source()
                                + ", reason=" + rj.reason() + "），" + HINT);
            }
            if (associateResponse.type() != PDU_ASSOCIATE_AC) {
                throw new FetchException("C_FIND_NEGOTIATION_FAILED",
                        "C-FIND 关联阶段收到意外 PDU=0x" + Integer.toHexString(associateResponse.type())
                                + "，" + HINT);
            }
            AssociateAccept ac = associateAc(associateResponse.payload());
            if (ac.protocolVersion() != 1) {
                throw new FetchException("C_FIND_NEGOTIATION_FAILED",
                        "C-FIND 协议版本不匹配：" + ac.protocolVersion() + "，" + HINT);
            }
            if (!config.calledAe().equals(ac.calledAe())) {
                throw new FetchException("C_FIND_AE_MISMATCH",
                        "C-FIND 对端 AE 不匹配：期望 " + config.calledAe() + "，实际 " + ac.calledAe()
                                + "，" + HINT);
            }
            if (ac.acceptResult() == null || ac.acceptResult() != 0
                    || !STUDY_ROOT_FIND_UID.equals(ac.abstractSyntax())
                    || !IMPLICIT_VR_LE.equals(ac.transferSyntax())) {
                throw new FetchException("C_FIND_NEGOTIATION_FAILED",
                        "C-FIND 表示上下文协商失败（result=" + ac.acceptResult()
                                + ", transferSyntax=" + ac.transferSyntax() + "），" + HINT);
            }

            List<ExamRecord> records = new ArrayList<>();
            List<String> missing = new ArrayList<>();
            writePdu(out, PDU_DATA_TF, pData(1, cFindRq(1, keys)));
            boolean finished = false;
            while (!finished) {
                Pdu pdu = readPdu(in);
                if (pdu.type() == PDU_ABORT) {
                    throw new FetchException("C_FIND_PDU_ERROR", "C-FIND 连接被对端异常中止（A-ABORT）");
                }
                if (pdu.type() != PDU_DATA_TF) {
                    throw new FetchException("C_FIND_PDU_ERROR",
                            "C-FIND 响应阶段收到意外 PDU=0x" + Integer.toHexString(pdu.type()));
                }
                List<byte[]> fragments = pdvFragments(pdu.payload());
                if (fragments.isEmpty()) {
                    throw new FetchException("C_FIND_PDU_ERROR", "C-FIND P-DATA-TF 无有效 PDV 片段");
                }
                byte[] message = fragments.get(0);
                CFindResponse rsp = cFindRsp(message);
                if (rsp.status() == STATUS_PENDING) {
                    String uid = rsp.dataset().get(0x0020000D);
                    String accession = rsp.dataset().get(0x00080050);
                    String examNo = rsp.dataset().get(0x00200010);
                    String date = rsp.dataset().get(0x00080020);
                    String modality = rsp.dataset().get(0x00080060);
                    if (uid == null || accession == null || examNo == null) {
                        missing.add("C-FIND 响应缺少绑定键：uid=" + uid + ", accession=" + accession + ", exam=" + examNo);
                    } else {
                        records.add(new ExamRecord(uid, accession, examNo, modality, date, query.batchId()));
                    }
                    if (records.size() >= limit) {
                        finished = true;
                    }
                    continue;
                }
                if (rsp.status() != STATUS_SUCCESS) {
                    throw new FetchException("C_FIND_QUERY_FAILED",
                            "C-FIND 查询失败，status=0x" + String.format("%04X", rsp.status())
                                    + (rsp.errorComment() == null ? "" : "，" + rsp.errorComment()));
                }
                finished = true;
            }
            writePdu(out, PDU_RELEASE_RQ, releaseRq());
            Pdu releaseRp = readPdu(in);
            if (releaseRp.type() != PDU_RELEASE_RP) {
                throw new FetchException("C_FIND_PDU_ERROR", "C-FIND 释放关联失败");
            }
            if (records.isEmpty()) {
                throw new FetchException("C_FIND_EMPTY_RESULT", "C-FIND 按给定抽查条件未检索到研究");
            }
            return new FetchResult<>(records, missing, List.of(), "c-find", null);
        } catch (SocketTimeoutException e) {
            throw new FetchException("C_FIND_TIMEOUT",
                    "C-FIND 超时（" + config.timeoutMs() + "ms），" + HINT, e);
        } catch (IOException e) {
            throw new FetchException("C_FIND_CONNECT_FAILED",
                    "C-FIND 连接或协议失败：" + e.getMessage() + "，" + HINT, e);
        }
    }

    private static int parseLimit(String raw) throws FetchException {
        if (raw == null || raw.isBlank()) {
            return 100;
        }
        try {
            int value = Integer.parseInt(raw);
            if (value <= 0) {
                throw new NumberFormatException();
            }
            return value;
        } catch (NumberFormatException e) {
            throw new FetchException("C_FIND_BAD_QUERY", "limit 必须为正整数：" + raw);
        }
    }
}
