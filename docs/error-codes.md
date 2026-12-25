# 取数失败错误码与处置矩阵

本表由 `adapter/ErrorCatalog.java` 生成，是六个取数 adapter 失败码的唯一事实来源。
任何失败路径均抛带错误码的异常，不使用旧数据、默认空集顶替本批结果。

| 错误码 | 含义 | 处置建议（谁该做什么） | 评估表固定列 | 批跑摘要固定列 |
|---|---|---|---|---|
| `ANNOTATION_BAD_ENCODING` | 厂商标注清单编码既非 UTF-8 也非 GB18030 | 信息科：要求厂商按 UTF-8 或 GB18030 重投；逐行标脏行并落 reports/dirty-rows.md，不中断整批 | 标注脏行码 | 脏行数 |
| `ANNOTATION_BAD_JSON` | 厂商标注 JSON 不可解析 | 信息科：要求厂商重投合法 JSON；不静默跳过整份交付 | 标注脏行码 | 脏行数 |
| `ANNOTATION_IO_ERROR` | 标注文件读写失败 | 信息科：检查投递目录权限与磁盘空间 | 标注脏行码 | 未取数数 |
| `ANNOTATION_MISSING_COLUMN` | 厂商标注清单缺必需列 | 信息科：要求厂商补齐检查号/模型版本/交付批次/部位列；该文件不可用，不静默补默认值 | 标注脏行码 | 脏行数 |
| `ANNOTATION_NO_DELIVERY` | 该批次无标注交付 | 信息科/厂商：核对 CF_AI_ANNOTATION_DROP_DIR 与 delivery_batch 文件名；本批不出一致率 | 标注脏行码 | 未取数数 |
| `C_FIND_AE_MISMATCH` | C-FIND 对端 AE Title 不匹配 | 信息科：改用 QIDO-RS 或检查 CF_PACS_AE；禁止静默回退 | 取数错误码 | 取数失败数 |
| `C_FIND_BAD_QUERY` | C-FIND 查询参数非法 | 临床数据中心 AI 评估岗：检查 limit 与查询键 | 取数错误码 | 取数失败数 |
| `C_FIND_CONNECT_FAILED` | C-FIND 连接失败 | 信息科：改用 QIDO-RS 或检查 CF_PACS_AE / HOST / PORT | 取数错误码 | 取数失败数 |
| `C_FIND_EMPTY_RESULT` | C-FIND 按抽查条件无命中 | 临床数据中心 AI 评估岗：核对抽查条件；不以旧批次顶替 | 取数错误码 | 未取数数 |
| `C_FIND_NEGOTIATION_FAILED` | C-FIND 关联协商被拒 | 信息科：改用 QIDO-RS 或检查 CF_PACS_AE；不静默回退，避免科室误以为查全 | 取数错误码 | 取数失败数 |
| `C_FIND_PDU_ERROR` | C-FIND PDU 异常或连接中止 | 信息科：检查 PACS DIMSE 服务稳定性与网络；本批标「未取数」 | 取数错误码 | 取数失败数 |
| `C_FIND_QUERY_FAILED` | C-FIND 查询返回失败状态 | 信息科：核对 Study Root FIND 查询键与 PACS 权限 | 取数错误码 | 取数失败数 |
| `C_FIND_TIMEOUT` | C-FIND 超时 | 信息科：检查 CF_PACS_HOST/PORT 与 PACS 负载；改用 QIDO-RS 或检查 CF_PACS_AE | 取数错误码 | 取数失败数 |
| `LEDGER_VIEW_BAD_QUERY` | 台账视图缺少 batch_id 或 model_version | 临床数据中心 AI 评估岗：补全批次与模型版本 | 台账视图码 | 未取数数 |
| `LEDGER_VIEW_PERMISSION_DENIED` | 台账只读视图权限不足 | 信息科：为 CF_LEDGER_USER 授予只读视图 SELECT 权限；不返回空集 | 台账视图码 | 未取数数 |
| `LEDGER_VIEW_SCHEMA_CHANGED` | 台账视图字段改名或缺失 | 信息科：核对视图字段 batch_id/model_version/exam_no/verdict/receipt_no；拒绝返回空集 | 台账视图码 | 未取数数 |
| `LEDGER_VIEW_UNAVAILABLE` | 台账只读视图不可用 | 信息科：检查 CF_LEDGER_DSN 与只读账号连通性；不返回空集，待补偿后重查 | 台账视图码 | 未取数数 |
| `PACS_BAD_QUERY` | WADO-RS 缺少 studyUid/seriesUid | 临床数据中心 AI 评估岗：核对抽查条件与检索结果 | 取数错误码 | 取数失败数 |
| `PACS_BAD_URL` | WADO-RS URL 非法 | 信息科：检查 CF_PACS_BASE_URL 与 Study/Series UID | 取数错误码 | 取数失败数 |
| `PACS_HTTP_ERROR` | WADO-RS 返回非 200 | 信息科：按状态码排查 PACS 服务 | 取数错误码 | 取数失败数 |
| `PACS_INTERRUPTED` | WADO-RS 取回被中断 | 信息科：重跑该批次；不得复用半截对象 | 取数错误码 | 取数失败数 |
| `PACS_MULTIPART_TRUNCATED` | WADO-RS 多段报文截断或边界/段号异常 | 信息科：重取该序列或联系 PACS 厂商修复 multipart 输出；半截报文整段作废，不出部分结论 | 取数错误码 | 取数失败数 |
| `PACS_NOT_FOUND` | PACS 研究或序列不存在 | 信息科：核对检查号与 PACS 归档路径；本例标「未取数」，不计入不一致 | 取数错误码 | 取数失败数 |
| `PACS_SR_MISSING` | WADO-RS 取回对象中无 SR | 信息科：确认 PACS 已归档结构化报告；不伪造报告内容，该例标「报告缺失」 | 报告缺失码 | 未取数数 |
| `PACS_TIMEOUT` | PACS 检索/取回超时 | 信息科：检查 PACS 服务与网络连通性，必要时调大 CF_PACS_TIMEOUT_MS；本例标「未取数」，不得拿旧数据顶替 | 取数错误码 | 取数失败数 |
| `PACS_UNAUTHORIZED` | PACS 凭据无效 | 信息科：核对 CF_PACS_TOKEN 是否过期、CF_PACS_AE 是否已登记；本例标「未取数」 | 取数错误码 | 取数失败数 |
| `PACS_UNAUTHORIZED_OR_NETWORK` | WADO-RS 网络错误 | 信息科：检查网络与 CF_PACS_TOKEN；本例标「未取数」 | 取数错误码 | 取数失败数 |
| `QIDO_BAD_QUERY` | QIDO-RS 查询参数非法 | 临床数据中心 AI 评估岗：检查 limit/offset 与查询键 | 取数错误码 | 取数失败数 |
| `QIDO_BAD_REQUEST` | QIDO-RS 查询被拒绝 | 信息科：核对查询键 StudyDate/Modality/AccessionNumber 取值格式 | 取数错误码 | 取数失败数 |
| `QIDO_BAD_RESPONSE` | QIDO-RS 响应不是 DICOM JSON 数组 | 信息科：确认 PACS 支持 application/dicom+json；拒绝解析半截响应 | 取数错误码 | 取数失败数 |
| `QIDO_BAD_URL` | QIDO-RS URL 非法 | 信息科：检查 CF_PACS_BASE_URL 配置 | 取数错误码 | 取数失败数 |
| `QIDO_EMPTY_RESULT` | QIDO-RS 按抽查条件无命中 | 临床数据中心 AI 评估岗：核对抽查条件与日期范围；不以旧批次顶替 | 取数错误码 | 未取数数 |
| `QIDO_HTTP_ERROR` | QIDO-RS 返回非 200 | 信息科：按响应状态码排查 PACS 服务；本批标「未取数」 | 取数错误码 | 取数失败数 |
| `QIDO_INCLUDEFIELD_UNSUPPORTED` | PACS 不支持请求的 includefield | 信息科：调整 includefield 列表或联系 PACS 厂商；不降低字段要求静默出数 | 取数错误码 | 取数失败数 |
| `QIDO_INTERRUPTED` | QIDO-RS 检索被中断 | 信息科：重跑该批次；不得复用半截结果 | 取数错误码 | 取数失败数 |
| `QIDO_NETWORK_ERROR` | QIDO-RS 网络错误 | 信息科：检查 CF_PACS_BASE_URL 与网络连通性；本批标「未取数」 | 取数错误码 | 取数失败数 |
| `QIDO_NOT_FOUND` | QIDO-RS 检索路径不存在（404） | 信息科：核对 CF_PACS_BASE_URL 与 /studies 路径 | 取数错误码 | 取数失败数 |
| `QIDO_TIMEOUT` | QIDO-RS 检索超时 | 信息科：检查 PACS QIDO-RS 服务与 CF_PACS_TIMEOUT_MS；本批标「未取数」 | 取数错误码 | 取数失败数 |
| `QIDO_UNAUTHORIZED` | QIDO-RS 凭据无效（401） | 信息科：核对 CF_PACS_TOKEN；不静默重试旧结果 | 取数错误码 | 取数失败数 |
| `RIS_BAD_QUERY` | RIS 缺少 accession_no | 临床数据中心 AI 评估岗：核对检查与 AccessionNumber 绑定 | 报告缺失码 | 未取数数 |
| `RIS_BAD_RESPONSE` | RIS 响应不是合法 JSON | 信息科：联系 RIS 厂商修复响应格式；不把半截响应当报告 | 报告缺失码 | 未取数数 |
| `RIS_BAD_URL` | RIS URL 非法 | 信息科：检查 CF_RIS_BASE_URL | 报告缺失码 | 未取数数 |
| `RIS_HTTP_ERROR` | RIS 返回非 200 | 信息科：按状态码排查 RIS 服务 | 报告缺失码 | 未取数数 |
| `RIS_INTERRUPTED` | RIS 报告取回被中断 | 信息科：重跑该批次；不得复用半截结果 | 报告缺失码 | 未取数数 |
| `RIS_NETWORK_ERROR` | RIS 网络错误 | 信息科：检查 CF_RIS_BASE_URL 与网络 | 报告缺失码 | 未取数数 |
| `RIS_REPORT_MISSING` | RIS 报告未归档或缺失 | 放射科/信息科：先确认报告是否已归档；未归档例标「报告缺失」，计入「未取数」，不计入不一致 | 报告缺失码 | 未取数数 |
| `RIS_TIMEOUT` | RIS 报告取回超时 | 信息科：检查 RIS 服务与 CF_RIS_TIMEOUT_MS；本例标「报告缺失」 | 报告缺失码 | 未取数数 |
| `RIS_UNAUTHORIZED` | RIS 凭据无效（401） | 信息科：核对 CF_RIS_TOKEN | 报告缺失码 | 未取数数 |
| `WRITEBACK_BAD_REQUEST` | 台账写回请求被拒（400） | 临床数据中心 AI 评估岗：核对写回字段 batch_id/model_version/exam_no/verdict/consistency_rate 与 reviewed_by | 写回状态 | 写回失败数 |
| `WRITEBACK_BAD_RESPONSE` | 台账写回响应格式异常 | 信息科：核对台账接口响应体 JSON 格式；不把半截响应当成功 | 写回状态 | 写回失败数 |
| `WRITEBACK_CONFIG_MISSING` | 台账写回凭据或地址缺失 | 信息科：配置 CF_MODEL_EVAL_BASE_URL 与 CF_MODEL_EVAL_TOKEN；不得改用无凭据写入 | 写回状态 | 写回失败数 |
| `WRITEBACK_IDEMPOTENT_CONFLICT` | 台账写回幂等命中（409） | 信息科：核对回执号是否为本批次原评估；取既有回执号，不重复创建评估 | 写回状态 | 写回重试数 |
| `WRITEBACK_INTERRUPTED` | 台账写回被中断 | 信息科：重投该条待补偿写回；不得复用半截响应 | 写回状态 | 写回失败数 |
| `WRITEBACK_MISSING_RECEIPT` | 台账响应缺回执号 | 信息科：要求台账接口返回 receipt_no；缺回执号一律判写回失败，不得当作成功 | 写回状态 | 写回失败数 |
| `WRITEBACK_NETWORK_ERROR` | 台账写回网络错误 | 信息科：检查网络连通与 CF_MODEL_EVAL_BASE_URL；落待补偿，不得标记已写回 | 写回状态 | 写回失败数 |
| `WRITEBACK_SERVER_ERROR` | 台账服务端错误（5xx） | 信息科：检查评估台账服务；有界重试后仍未成功则落待补偿，不得标记已写回 | 写回状态 | 写回失败数 |
| `WRITEBACK_TIMEOUT` | 台账写回超时 | 信息科：检查网络与 CF_MODEL_EVAL_TIMEOUT_MS；有界重试后落待补偿，不得标记已写回 | 写回状态 | 写回失败数 |
| `WRITEBACK_UNAUTHORIZED` | 台账写回凭据无效（401/403） | 信息科：核对 CF_MODEL_EVAL_TOKEN 与台账写回权限；落待补偿，不改写业务状态 | 写回状态 | 写回失败数 |
