package com.imagingai.consistency.adapter;

import java.util.Arrays;
import java.util.Locale;

/**
 * 六个取数 adapter 的失败错误码矩阵：稳定错误码 → 中文处置建议（谁该做什么）→ 产物固定落点。
 *
 * <p>失败必须显式：任何错误码都不允许把旧数据或默认空集当作本批结果返回。</p>
 */
public enum ErrorCatalog {

    // ===== 规格要求的 9 个核心错误码 =====
    PACS_TIMEOUT("PACS 检索/取回超时", "信息科：检查 PACS 服务与网络连通性，必要时调大 CF_PACS_TIMEOUT_MS；本例标「未取数」，不得拿旧数据顶替", "取数错误码", "取数失败数"),
    PACS_UNAUTHORIZED("PACS 凭据无效", "信息科：核对 CF_PACS_TOKEN 是否过期、CF_PACS_AE 是否已登记；本例标「未取数」", "取数错误码", "取数失败数"),
    PACS_NOT_FOUND("PACS 研究或序列不存在", "信息科：核对检查号与 PACS 归档路径；本例标「未取数」，不计入不一致", "取数错误码", "取数失败数"),
    PACS_MULTIPART_TRUNCATED("WADO-RS 多段报文截断或边界/段号异常", "信息科：重取该序列或联系 PACS 厂商修复 multipart 输出；半截报文整段作废，不出部分结论", "取数错误码", "取数失败数"),
    C_FIND_NEGOTIATION_FAILED("C-FIND 关联协商被拒", "信息科：改用 QIDO-RS 或检查 CF_PACS_AE；不静默回退，避免科室误以为查全", "取数错误码", "取数失败数"),
    RIS_REPORT_MISSING("RIS 报告未归档或缺失", "放射科/信息科：先确认报告是否已归档；未归档例标「报告缺失」，计入「未取数」，不计入不一致", "报告缺失码", "未取数数"),
    ANNOTATION_BAD_ENCODING("厂商标注清单编码既非 UTF-8 也非 GB18030", "信息科：要求厂商按 UTF-8 或 GB18030 重投；逐行标脏行并落 reports/dirty-rows.md，不中断整批", "标注脏行码", "脏行数"),
    ANNOTATION_MISSING_COLUMN("厂商标注清单缺必需列", "信息科：要求厂商补齐检查号/模型版本/交付批次/部位列；该文件不可用，不静默补默认值", "标注脏行码", "脏行数"),
    LEDGER_VIEW_UNAVAILABLE("台账只读视图不可用", "信息科：检查 CF_LEDGER_DSN 与只读账号连通性；不返回空集，待补偿后重查", "台账视图码", "未取数数"),

    // ===== QIDO-RS 细粒度 =====
    QIDO_TIMEOUT("QIDO-RS 检索超时", "信息科：检查 PACS QIDO-RS 服务与 CF_PACS_TIMEOUT_MS；本批标「未取数」", "取数错误码", "取数失败数"),
    QIDO_NETWORK_ERROR("QIDO-RS 网络错误", "信息科：检查 CF_PACS_BASE_URL 与网络连通性；本批标「未取数」", "取数错误码", "取数失败数"),
    QIDO_UNAUTHORIZED("QIDO-RS 凭据无效（401）", "信息科：核对 CF_PACS_TOKEN；不静默重试旧结果", "取数错误码", "取数失败数"),
    QIDO_NOT_FOUND("QIDO-RS 检索路径不存在（404）", "信息科：核对 CF_PACS_BASE_URL 与 /studies 路径", "取数错误码", "取数失败数"),
    QIDO_INCLUDEFIELD_UNSUPPORTED("PACS 不支持请求的 includefield", "信息科：调整 includefield 列表或联系 PACS 厂商；不降低字段要求静默出数", "取数错误码", "取数失败数"),
    QIDO_BAD_REQUEST("QIDO-RS 查询被拒绝", "信息科：核对查询键 StudyDate/Modality/AccessionNumber 取值格式", "取数错误码", "取数失败数"),
    QIDO_HTTP_ERROR("QIDO-RS 返回非 200", "信息科：按响应状态码排查 PACS 服务；本批标「未取数」", "取数错误码", "取数失败数"),
    QIDO_BAD_RESPONSE("QIDO-RS 响应不是 DICOM JSON 数组", "信息科：确认 PACS 支持 application/dicom+json；拒绝解析半截响应", "取数错误码", "取数失败数"),
    QIDO_EMPTY_RESULT("QIDO-RS 按抽查条件无命中", "临床数据中心 AI 评估岗：核对抽查条件与日期范围；不以旧批次顶替", "取数错误码", "未取数数"),
    QIDO_BAD_QUERY("QIDO-RS 查询参数非法", "临床数据中心 AI 评估岗：检查 limit/offset 与查询键", "取数错误码", "取数失败数"),
    QIDO_BAD_URL("QIDO-RS URL 非法", "信息科：检查 CF_PACS_BASE_URL 配置", "取数错误码", "取数失败数"),
    QIDO_INTERRUPTED("QIDO-RS 检索被中断", "信息科：重跑该批次；不得复用半截结果", "取数错误码", "取数失败数"),

    // ===== C-FIND 细粒度 =====
    C_FIND_AE_MISMATCH("C-FIND 对端 AE Title 不匹配", "信息科：改用 QIDO-RS 或检查 CF_PACS_AE；禁止静默回退", "取数错误码", "取数失败数"),
    C_FIND_TIMEOUT("C-FIND 超时", "信息科：检查 CF_PACS_HOST/PORT 与 PACS 负载；改用 QIDO-RS 或检查 CF_PACS_AE", "取数错误码", "取数失败数"),
    C_FIND_PDU_ERROR("C-FIND PDU 异常或连接中止", "信息科：检查 PACS DIMSE 服务稳定性与网络；本批标「未取数」", "取数错误码", "取数失败数"),
    C_FIND_QUERY_FAILED("C-FIND 查询返回失败状态", "信息科：核对 Study Root FIND 查询键与 PACS 权限", "取数错误码", "取数失败数"),
    C_FIND_EMPTY_RESULT("C-FIND 按抽查条件无命中", "临床数据中心 AI 评估岗：核对抽查条件；不以旧批次顶替", "取数错误码", "未取数数"),
    C_FIND_CONNECT_FAILED("C-FIND 连接失败", "信息科：改用 QIDO-RS 或检查 CF_PACS_AE / HOST / PORT", "取数错误码", "取数失败数"),
    C_FIND_BAD_QUERY("C-FIND 查询参数非法", "临床数据中心 AI 评估岗：检查 limit 与查询键", "取数错误码", "取数失败数"),

    // ===== WADO-RS 细粒度 =====
    PACS_SR_MISSING("WADO-RS 取回对象中无 SR", "信息科：确认 PACS 已归档结构化报告；不伪造报告内容，该例标「报告缺失」", "报告缺失码", "未取数数"),
    PACS_BAD_URL("WADO-RS URL 非法", "信息科：检查 CF_PACS_BASE_URL 与 Study/Series UID", "取数错误码", "取数失败数"),
    PACS_UNAUTHORIZED_OR_NETWORK("WADO-RS 网络错误", "信息科：检查网络与 CF_PACS_TOKEN；本例标「未取数」", "取数错误码", "取数失败数"),
    PACS_INTERRUPTED("WADO-RS 取回被中断", "信息科：重跑该批次；不得复用半截对象", "取数错误码", "取数失败数"),
    PACS_HTTP_ERROR("WADO-RS 返回非 200", "信息科：按状态码排查 PACS 服务", "取数错误码", "取数失败数"),
    PACS_BAD_QUERY("WADO-RS 缺少 studyUid/seriesUid", "临床数据中心 AI 评估岗：核对抽查条件与检索结果", "取数错误码", "取数失败数"),

    // ===== RIS 细粒度 =====
    RIS_TIMEOUT("RIS 报告取回超时", "信息科：检查 RIS 服务与 CF_RIS_TIMEOUT_MS；本例标「报告缺失」", "报告缺失码", "未取数数"),
    RIS_NETWORK_ERROR("RIS 网络错误", "信息科：检查 CF_RIS_BASE_URL 与网络", "报告缺失码", "未取数数"),
    RIS_UNAUTHORIZED("RIS 凭据无效（401）", "信息科：核对 CF_RIS_TOKEN", "报告缺失码", "未取数数"),
    RIS_HTTP_ERROR("RIS 返回非 200", "信息科：按状态码排查 RIS 服务", "报告缺失码", "未取数数"),
    RIS_BAD_RESPONSE("RIS 响应不是合法 JSON", "信息科：联系 RIS 厂商修复响应格式；不把半截响应当报告", "报告缺失码", "未取数数"),
    RIS_BAD_QUERY("RIS 缺少 accession_no", "临床数据中心 AI 评估岗：核对检查与 AccessionNumber 绑定", "报告缺失码", "未取数数"),
    RIS_BAD_URL("RIS URL 非法", "信息科：检查 CF_RIS_BASE_URL", "报告缺失码", "未取数数"),
    RIS_INTERRUPTED("RIS 报告取回被中断", "信息科：重跑该批次；不得复用半截结果", "报告缺失码", "未取数数"),

    // ===== 标注投递目录细粒度 =====
    ANNOTATION_NO_DELIVERY("该批次无标注交付", "信息科/厂商：核对 CF_AI_ANNOTATION_DROP_DIR 与 delivery_batch 文件名；本批不出一致率", "标注脏行码", "未取数数"),
    ANNOTATION_IO_ERROR("标注文件读写失败", "信息科：检查投递目录权限与磁盘空间", "标注脏行码", "未取数数"),
    ANNOTATION_BAD_JSON("厂商标注 JSON 不可解析", "信息科：要求厂商重投合法 JSON；不静默跳过整份交付", "标注脏行码", "脏行数"),

    // ===== 台账只读视图细粒度 =====
    LEDGER_VIEW_PERMISSION_DENIED("台账只读视图权限不足", "信息科：为 CF_LEDGER_USER 授予只读视图 SELECT 权限；不返回空集", "台账视图码", "未取数数"),
    LEDGER_VIEW_SCHEMA_CHANGED("台账视图字段改名或缺失", "信息科：核对视图字段 batch_id/model_version/exam_no/verdict/receipt_no；拒绝返回空集", "台账视图码", "未取数数"),
    LEDGER_VIEW_BAD_QUERY("台账视图缺少 batch_id 或 model_version", "临床数据中心 AI 评估岗：补全批次与模型版本", "台账视图码", "未取数数"),

    // ===== 台账写回细粒度 =====
    WRITEBACK_CONFIG_MISSING("台账写回凭据或地址缺失", "信息科：配置 CF_MODEL_EVAL_BASE_URL 与 CF_MODEL_EVAL_TOKEN；不得改用无凭据写入", "写回状态", "写回失败数"),
    WRITEBACK_BAD_REQUEST("台账写回请求被拒（400）", "临床数据中心 AI 评估岗：核对写回字段 batch_id/model_version/exam_no/verdict/consistency_rate 与 reviewed_by", "写回状态", "写回失败数"),
    WRITEBACK_UNAUTHORIZED("台账写回凭据无效（401/403）", "信息科：核对 CF_MODEL_EVAL_TOKEN 与台账写回权限；落待补偿，不改写业务状态", "写回状态", "写回失败数"),
    WRITEBACK_IDEMPOTENT_CONFLICT("台账写回幂等命中（409）", "信息科：核对回执号是否为本批次原评估；取既有回执号，不重复创建评估", "写回状态", "写回重试数"),
    WRITEBACK_SERVER_ERROR("台账服务端错误（5xx）", "信息科：检查评估台账服务；有界重试后仍未成功则落待补偿，不得标记已写回", "写回状态", "写回失败数"),
    WRITEBACK_TIMEOUT("台账写回超时", "信息科：检查网络与 CF_MODEL_EVAL_TIMEOUT_MS；有界重试后落待补偿，不得标记已写回", "写回状态", "写回失败数"),
    WRITEBACK_NETWORK_ERROR("台账写回网络错误", "信息科：检查网络连通与 CF_MODEL_EVAL_BASE_URL；落待补偿，不得标记已写回", "写回状态", "写回失败数"),
    WRITEBACK_INTERRUPTED("台账写回被中断", "信息科：重投该条待补偿写回；不得复用半截响应", "写回状态", "写回失败数"),
    WRITEBACK_MISSING_RECEIPT("台账响应缺回执号", "信息科：要求台账接口返回 receipt_no；缺回执号一律判写回失败，不得当作成功", "写回状态", "写回失败数"),
    WRITEBACK_BAD_RESPONSE("台账写回响应格式异常", "信息科：核对台账接口响应体 JSON 格式；不把半截响应当成功", "写回状态", "写回失败数");

    private final String title;
    private final String advice;
    private final String tableColumn;
    private final String summaryColumn;

    ErrorCatalog(String title, String advice, String tableColumn, String summaryColumn) {
        this.title = title;
        this.advice = advice;
        this.tableColumn = tableColumn;
        this.summaryColumn = summaryColumn;
    }

    public String code() {
        return name();
    }

    public String title() {
        return title;
    }

    /** 院内口语处置建议：谁该做什么。 */
    public String advice() {
        return advice;
    }

    /** 评估表中的固定列，不散落。 */
    public String tableColumn() {
        return tableColumn;
    }

    /** 批跑摘要中的固定列。 */
    public String summaryColumn() {
        return summaryColumn;
    }

    public static ErrorCatalog fromCode(String code) {
        return Arrays.stream(values())
                .filter(e -> e.name().equalsIgnoreCase(code))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未登记的错误码：" + code));
    }

    public static String adviceOf(String code) {
        return fromCode(code).advice();
    }

    /** 全部条目按 code 排序，用于文档与自检。 */
    public static String markdownTable() {
        StringBuilder sb = new StringBuilder();
        sb.append("| 错误码 | 含义 | 处置建议（谁该做什么） | 评估表固定列 | 批跑摘要固定列 |\n");
        sb.append("|---|---|---|---|---|\n");
        Arrays.stream(values())
                .sorted((a, b) -> a.name().compareToIgnoreCase(b.name()))
                .forEach(e -> sb.append("| `").append(e.code()).append("` | ")
                        .append(e.title()).append(" | ").append(e.advice()).append(" | ")
                        .append(e.tableColumn()).append(" | ").append(e.summaryColumn()).append(" |\n"));
        return sb.toString();
    }
}
