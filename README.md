# 影像 AI 模型一致性评估系统

> 临床数据中心 AI 评估岗在群里下达一次抽查批次，机器人把本院报告与厂商 AI 标注按部位 / 尺寸 / 数量逐条对拍，交回一张带「公式」与「分母」两列、评审方当场能复算的一致率评估表，每条分歧都能点回原检查号与原句。

第三方影像 AI 厂商说自家模型「准确率 95%」，医院信不信？现有做法是抽 100 例，人工把两份报告摊开逐条比，比完给出一个数 —— 但那个数没有分母、没有公式，说不清是 90% 还是 95%，评审时也答不出「原始记录在哪」。

本系统把这段活接管过来：批次在群里下达，检查与报告从院内系统取回，厂商标注从交付目录取回，两侧按同一套规则逐条对拍，最后交回一张表 —— 每条判定都写着依据的规则编号、报告原句、标注原句和它们在原始文件里的行号；尺寸容差、分母口径、分子分母都写在表里，医务部当场就能按公式复算。

**结论一律是草稿。** 人工逐条确认或改判之后才写回院内评估台账；系统不下临床结论、不代签、不替医务人员判对错。

## 适用场景 / 目标岗位

| 岗位 | 什么时候用 | 得到什么 |
|------|------------|----------|
| 临床数据中心 AI 评估岗 | 第三方影像 AI 上线前评估，或每季度的例行抽查 | 一张带公式与分母的一致率评估表，一份逐条可点回原句的分歧清单 |
| 放射科医师 | 评估岗把分歧条目发到群里，需要逐条过一遍 | 报告原句与标注原句并排摆在一处，改判留痕（原判、原依据、改判人、时间、理由） |
| 医务部 | 评审、迎检时问「这个数怎么算的、原始记录在哪」 | 带「公式」「分母」两列的评估表，每条结论都能点回原句与原检查号 |
| 信息科 | 厂商交付格式不统一、接口时好时坏 | 明确的取数失败原因码与处置建议，失败不静默跳过、不拿旧数据顶替本批结果 |

## 能力要点

- **一句话下达批次，群里直接拿到评估表**：批次号、模型版本、计划例数、分母三段构成都写在表里，不用再翻聊天记录拼上下文
- **每条分歧都能点回原句**：结论行带着报告原句、厂商标注原句与它们在原始文件里的行号，评审时不必再翻原始报告
- **口径写进产物，第三方当场复算**：尺寸容差用绝对还是相对、阈值原值多少、分母取哪一段，全部落在表里 —— 复算不靠相信机器
- **判不了的明确单列，不混进一致率**：脏行、缺列、AI 标注缺席、两侧指代不明、容差未配置，各自带原因码，评审方看得见「这一批有多少条根本没法判」
- **失败不静默改数据**：取不到、超时、编码不对、目录是空的，各有独立错误码与处置建议，不拿上一批的数据顶替
- **结论先落草稿，人工确认后才写回**：写回带幂等键，同一批重复下达不会产生第二份评估

## 快速开始

### 依赖

| 项目 | 版本 | 说明 |
|------|------|------|
| JDK | 17 或更高 | 编译与运行同一份工具链 |
| Maven | 3.8 或更高 | 构建与跑测试 |
| 外部服务 | 本轮竖切不需要 | 真实院内对接（PACS / RIS / IM / 台账）的凭据位见「对接现有系统」 |

### 安装

```bash
cd imaging-ai-consistency
mvn -q -DskipTests package
# 产出 target/imaging-ai-consistency.jar（可执行 fat jar）
```

### 配置

本轮竖切跑的是**样例目录**里的脱敏文件，不连院内系统，因此不需要任何凭据。真实对接用的配置项按「对接现有系统」一节读取，全部来自环境变量，缺失即启动失败，不静默用默认值。

### 构建与验证

```bash
# 全量单测：230 个测试（含 60 例金标准回归、压力集隔离、写回恢复与 IM 回调）
mvn -q test

# 一条命令跑通：造样例 → 跑批次 → 出评估表 → 人工确认 → 写回拿回执号
# （demo.sh 自动在当前目录起本机 127.0.0.1 台账替身，凭据只注入子进程环境变量）
bash demo.sh
```

### 主命令速查

```bash
# 跑一批对拍：读样例目录，产出 out/verdicts.csv 与 out/pending-review.csv，并落日志与审计
java -jar target/imaging-ai-consistency.jar run --batch demo --samples tests/samples \
  --out out --log-dir logs --audit-db audit.db --model-version v3.2 \
  --confirmed-by reviewer-a --receipt RC-LEDGER-0001

# 换尺寸容差（毫米），阈值会写进产物供复算
java -jar target/imaging-ai-consistency.jar run --batch demo --samples tests/samples --size-tolerance-mm 2.0

# 按院内一致率口径复核公式与分母（一致性断言）
java -jar target/imaging-ai-consistency.jar verify

# 回溯某批次审计记录（结果等级 0 / 4 / 8 / 12）
java -jar target/imaging-ai-consistency.jar audit --batch demo --audit-db audit.db

# 60 例金标准回归，写 reports/gold-matrix.json 与 reports/misjudged.md
java -jar target/imaging-ai-consistency.jar gold

# 看可用子命令
java -jar target/imaging-ai-consistency.jar help
```

## 命令 / API / 配置说明

### 关键配置项

| 配置项 | 默认值 | 说明 |
|--------|--------|------|
| `--batch` | `demo` | 批次号，写进产物每一行，评审方按批次号回溯 |
| `--samples` | 无（必填或改用 `--report` / `--annotation`） | 样例目录：其中 `*.txt` 视为报告正文，`*.csv` / `*.json` 视为厂商标注交付清单 |
| `--report` | 取样例目录下全部 `*.txt` | 显式指定报告正文，可重复 |
| `--annotation` | 取样例目录下全部 `*.csv` / `*.json` | 显式指定厂商标注交付清单，可重复 |
| `--out` | `out` | 产物目录，写 `verdicts.csv`、`pending-review.csv`、评估表与卡片 |
| `--planned` | 输入去重检查号数 | 本批计划抽查例数（分母）；低于 50 例的群指令会被拒并提示 `YY/T 1858—2022` |
| `--size-tolerance-mm` | `1.0` | 尺寸容差（毫米）。阈值原值写进产物，供第三方复算 |
| `--log-dir` | `logs` | 结构化 JSON 行日志（`structured.jsonl`）与每批摘要（`batch-summary.log`） |
| `--audit-db` | `audit.db` | SQLite 审计库（`BATCH_ASSESS` / `OBJECT_FETCH` / `WRITE_BACK`） |
| `--model-version` | `v3.2` | 幂等键与评估表、台账写回共用的模型版本 |
| `--confirmed-by` | 空 | 人工确认人；为空时摘要标 `DRAFT`，不产生写回审计 |
| `--receipt` | 空 | 台账回执号；非空时写回审计记为 `WRITTEN_BACK` |
| `CF_MODEL_EVAL_BASE_URL` / `CF_MODEL_EVAL_TOKEN` | 无（必填） | 台账写回地址与 Bearer 凭据，仅读环境变量；`CF_MODEL_EVAL_TIMEOUT_MS` 默认 5000 |
| `CF_IM_WEBHOOK_URL` / `CF_IM_SECRET` | 无（必填） | 群卡片出站 webhook 与 HMAC-SHA256 签名密钥 |
| `CF_IM_CALLBACK_PORT` / `CF_IM_CALLBACK_TOKEN` | 无（必填） | 按钮回调服务监听端口与常量时间比对 token；**仅绑 127.0.0.1** |

### CLI 子命令 / 接口端点

| 命令或路径 | 用途 | 关键参数 / 协议 |
|------------|------|----------------|
| `run` | 跑一批对拍，产出判定表、评估表、卡片、结构化日志与审计 | `--batch` `--samples` `--out` `--planned` `--size-tolerance-mm` `--log-dir` `--audit-db` `--model-version` `--confirmed-by` `--receipt` |
| `demo` | 一条命令跑通评估表 → 人工确认闸门 → 写回拿回执号 | `--samples` `--batch` `--out` `--reviewer` `--model-name` `--model-version` `--state-db` `--audit-db` `--log-dir` `--receipt-out` |
| `serve` | 常驻本机按钮回调服务，仅绑 `127.0.0.1` | `CF_IM_CALLBACK_PORT` `CF_IM_SECRET` `CF_IM_CALLBACK_TOKEN` |
| `batch --cron` | 按定时任务口径跑一批（转发 `run` 参数） | `--samples` `--batch` 及 `run` 全部参数 |
| `verify` | 校验三路取数一致性与错误码文档 | 无（输出 `VERIFY conformance_cases=60 differences=0`） |
| `audit --batch` | 回溯某批审计记录（结果等级 0 / 4 / 8 / 12） | `--batch` `--audit-db` |
| `gold` / `benchmark` / `kappa` | 60 例金标准回归 / 简单规则基线对比 / 双标一致性 | 无（写 `reports/`） |
| `adjudicate` / `scale` | 医务部裁定回写夹具 / 数百例规模基准 | `--decisions` / `--input` `--n` `--chunk` |
| `help` | 打印子命令与参数说明 | 无 |
| `POST {CF_IM_WEBHOOK_URL}` | 出站：评估卡 / 指令卡 / 日报卡 / 告警卡 | HMAC-SHA256 签名 `timestamp + "\n" + payload`；`CardPrivacy` 拦截患者标识出站 |
| `POST http://127.0.0.1:{CF_IM_CALLBACK_PORT}/api/v1/callback` | 入站：按钮回调 `CONFIRM` / `AMEND` / `BATCH_CONFIRM` | 签名校验 + token 常量时间比对 + `event_id` 去重；失败写 `reports/callback-alerts.jsonl` |
| `POST {CF_MODEL_EVAL_BASE_URL}/api/v1/model-evaluations` | 出站：人工确认后幂等写回院内 AI 模型评估台账 | 12 字段 JSON + `Authorization: Bearer` + `Idempotency-Key`；2xx 必须带 `receipt_no` |
| `GET {CF_PACS_BASE_URL}/studies` | 入站：按抽查条件检索本院 PACS（QIDO-RS） | `CF_PACS_BASE_URL` / `CF_PACS_TOKEN` / `CF_PACS_TIMEOUT_MS` |

### 错误与降级

| 场景 | 表现 | 处理方式 |
|------|------|----------|
| 交付清单不是 UTF-8 | 自动回退 GB18030 解码 | 终端打印实际使用的编码；仍解不出则逐行标脏行 |
| 表头找不到 | 抛出「未找到表头（需含检查号与部位列）」 | 显式失败，不猜列名 |
| 某行数量列写了非数字 | 该行标脏行 | 不参与对拍，进 `pending-review.csv` 的拒判行，写明行号与原因 |
| 某行缺列 | 该行仍可解析，缺失字段按「不可确定」处理 | 不补 0；缺失维度判「不可比」，不进不一致分子 |
| 某行缺模型版本或交付批次 | 该行标脏行 | 厂商侧没有权威系统，这两个字段是唯一可追溯线索，缺一不可 |
| 报告写了但厂商没标 | 判「需人工判定」，原因码 `AI_ANNOTATION_ABSENT` | 单列，不计入不一致，也不进分母 |
| 厂商标了但报告没提 | 判「单列-报告未提及」，原因码 `REPORT_NOT_MENTIONED` | 单列，不计入不一致 |
| 两侧部位对不上 | 判「需人工判定」，原因码 `AMBIGUOUS_REFERENCE` | 不判不一致 —— 可能是同义异述未归一，交人工裁决 |
| 某一侧没写尺寸 | 该维度判「不可比」 | 不进不一致分子，也不进分母 |
| 样例目录里没有交付清单 | 打印「未找到厂商标注交付清单」并以非零码退出 | 显式失败，不静默出一张空表 |
| PACS 检索超时 / 401 / C-FIND 协商失败 | `PACS_TIMEOUT` / `PACS_UNAUTHORIZED` / `C_FIND_*` | 本例标「未取数」，各有「该找谁」处置建议；不得拿旧数据顶替 |
| 未确认草稿请求写回 | `ReviewGate.assertWriteBackAllowed` 抛错 | 不产生任何出站调用；确认/改判人不得为空，系统不代签 |
| 批量确认含拒判 / 需人工判定项 | 整批拒绝并列出首个未确认结论 | 须逐条人工处理，不允许批量放行 |
| 台账写回 400 / 401 / 403 | `WRITEBACK_BAD_REQUEST` / `WRITEBACK_UNAUTHORIZED` | 落 `PENDING_COMPENSATION` 与补偿队列，不标记已写回 |
| 台账写回 5xx / 超时 / 断网 | `WRITEBACK_SERVER_ERROR` / `WRITEBACK_TIMEOUT` / `WRITEBACK_NETWORK_ERROR` | 指数退避有界重试（默认 3 次），仍失败落待补偿，支持定时与人工重投 |
| 台账写回 409 幂等命中 | `WRITEBACK_IDEMPOTENT_CONFLICT` | 取既有 `receipt_no` 推进 `WRITTEN_BACK`，不重复建评估 |
| 台账 2xx 但缺 `receipt_no` | `WRITEBACK_MISSING_RECEIPT` | 一律判写回失败；评估表、评估卡、告警卡、群消息流四处同标「未写回」 |
| IM 回调签名或 token 错误 | 拒绝并返回 401，不泄露密钥与异常栈 | 写 `reports/callback-alerts.jsonl`；`event_id` 去重，重放不重复改判 |
| 群指令缺字段 / 低于 50 例下限 | 回询问卡或下限提示卡，写明 `YY/T 1858—2022` | 不建批次、不猜模型版本或计划例数 |

### 对接现有系统

真实院内对接按「同一批次、同一份台账」设计，凭据一律读环境变量，缺失即启动失败：

| 对端系统 | 形态 | 方向 | 凭据位 |
|----------|------|------|--------|
| 院内 PACS（QIDO-RS） | HTTP，检索返回 DICOM JSON | 读 | `CF_PACS_BASE_URL` / `CF_PACS_TOKEN` / `CF_PACS_AE` / `CF_PACS_TIMEOUT_MS` |
| 院内 PACS（WADO-RS） | HTTP，multipart/related 取回报告 SR 与标注对象 | 读 | 同上 |
| 院内 PACS（仅开放 C-FIND 时） | DIMSE over TCP | 读 | `CF_PACS_HOST` / `CF_PACS_PORT` / `CF_PACS_AE` |
| 院内 RIS | HTTP REST，取回结构化报告 findings | 读 | `CF_RIS_BASE_URL` / `CF_RIS_TOKEN` |
| 厂商 AI 标注交付目录 | 文件投递（CSV / JSON，GB18030） | 读 | `CF_AI_ANNOTATION_DROP_DIR` |
| 院内 AI 模型评估台账（只读视图） | JDBC 只读 | 读 | `CF_LEDGER_DSN` / `CF_LEDGER_USER` / `CF_LEDGER_PASSWORD` |
| IM 群（企业微信 / 飞书） | HTTP webhook，发卡片 / 收按钮回调 | 写 + 读（回调仅绑 127.0.0.1） | `CF_IM_WEBHOOK_URL` / `CF_IM_SECRET` / `CF_IM_APP_ID` / `CF_IM_APP_SECRET` / `CF_IM_CALLBACK_PORT` |
| 院内 AI 模型评估台账 | HTTP POST JSON，幂等键 `batch_id + model_version + exam_no` | 写 | `CF_MODEL_EVAL_BASE_URL` / `CF_MODEL_EVAL_TOKEN` |

以上适配器与写回客户端均保留正式协议边界与环境变量凭据；本地演示（`demo.sh`）用 `scripts/mock-ledger.py` 在 `127.0.0.1` 起台账替身验证真实 HTTP 写回与回执号，产品代码不含故障注入或替身分支。院内 PACS / RIS / IM / 台账的真实地址与凭据需由院方配置，未实连的外部系统不在本仓库内伪造数据；故障注入开关仅存在于测试层。

## 典型场景

### 场景 1：临床数据中心 AI 评估岗下达一次抽查批次

1. 评估岗在群里说「评估 CT 肺结节 AI v3.2，抽查 120 例」；机器人回一张确认卡，写明批次号、模型版本与计划例数。
2. 机器人到本院 PACS 取回这批检查与报告，到厂商交付目录取回这批 AI 标注；取不到的条目带原因码单列。
3. 两侧按部位 / 尺寸 / 数量逐条对拍，群内收到一张评估卡：五个计数 + 前 5 条分歧 + 确认 / 改判按钮。
4. 完整评估表可下载（带公式与分母两列），医务部当场可复算。

```bash
# 运维通道等价命令：跑一批并落盘评估表、结构化日志与审计
java -jar target/imaging-ai-consistency.jar run \
  --batch B-2026-03-A --samples tests/samples \
  --out out --log-dir logs --audit-db audit.db --model-version v3.2 --planned 120
```

### 场景 2：放射科医师逐条改判

1. 群里收到评估卡，前 5 条分歧每条并排给出 AI 标注原句与报告原句，标注差在哪个字段。
2. 医师点「确认」或「改判」；改判必须写理由，原判定与原依据一并留痕，撤回也是一条改判，不删记录。
3. 未确认的结论不允许写回台账 —— 写回请求会被直接拒绝，不产生出站调用。

```bash
# 查看待人工判定清单，并启动本机回调服务接收群卡按钮（CONFIRM / AMEND / BATCH_CONFIRM）
cat out/pending-review.csv
CF_IM_CALLBACK_PORT=8080 CF_IM_SECRET=... CF_IM_CALLBACK_TOKEN=... \
  java -jar target/imaging-ai-consistency.jar serve
```

### 场景 3：医务部评审时当场复算一致率

1. 评审拿到评估表，表里有「公式」列与「分母」列，以及每个分项一致率。
2. 按表里的分母口径与公式重算，与引擎结果逐位比对；不一致即报错并指出是哪一行哪一列对不上。
3. 抽查任一条结论，能点回报告原句与标注原句，以及它们在原始文件里的行号。

```bash
# 校验三路取数一致性与错误码文档，并回溯该批审计记录
java -jar target/imaging-ai-consistency.jar verify
java -jar target/imaging-ai-consistency.jar audit --batch B-2026-03-A --audit-db audit.db
```

## 输出样例

### 对拍结论表 `out/verdicts.csv`

UTF-8 with BOM，院内 Excel 双击打开不乱码。每一行是一条结论：结论类型 + 三个维度分判 + 尺寸差 + 容差原值 + 规则编号 + 报告原句与行号 + 标注原句与行号。

```csv
batch_id,verdict_id,exam_no,model_version,delivery_batch,verdict,site_verdict,size_verdict,quantity_verdict,size_diff_mm,size_tolerance_mm,rule_ids,reason_code,note,report_evidence,report_source,report_line,ai_evidence,ai_source,ai_line
demo,V-1,EXAM-0001,v3.2,<EXAMPLE_LOT>,一致,一致,一致,一致,0.2,1,R5|R6|R7,MATCHED,,右下肺见类圆形结节影，边界清楚，最大径约 8mm。,report-findings.txt,3,"EXAM-0001,v3.2,<EXAMPLE_LOT>,右下肺,8.2,mm,1",vendor-ai-annotations-GB18030.csv,3
demo,V-2,EXAM-0002,v3.2,<EXAMPLE_LOT>,部分一致,一致,不一致,一致,1.6,1,R5|R6|R7,DIMENSION_MISMATCH,不一致维度：尺寸,右肺下叶见结节影，最大径约 12mm,report-findings.txt,6,"EXAM-0002,v3.2,<EXAMPLE_LOT>,右肺下叶,13.6,mm,1",vendor-ai-annotations-GB18030.csv,5
```

### 需人工判定清单 `out/pending-review.csv`

列结构与结论表一致，可直接并表。判不了与单列的条目在这里，每条带原因码与说明。

```csv
demo,V-5,EXAM-0005,,,需人工判定,需人工判定,,,,1,R11,AI_ANNOTATION_ABSENT,报告写了本次检查，但厂商标注里没有对应条目 —— 判不了，不计入不一致,左肺下叶见磨玻璃结节影，最大径约 5mm。,report-findings.txt,12,,,
demo,V-6,EXAM-0004,v3.2,<EXAMPLE_LOT>,单列-报告未提及,,,,,1,R8,REPORT_NOT_MENTIONED,AI 标注未被报告采纳 —— 单列，不计入不一致,,,,"EXAM-0004,v3.2,<EXAMPLE_LOT>,右肺中叶,5.0,mm,1",vendor-ai-annotations-GB18030.csv,8
```

### 终端输出

```
批次 demo · 样例目录 tests/samples
报告正文：report-findings.txt
交付清单：vendor-ai-annotations-GB18030.csv（编码 GB18030（空行 2，表头前说明 1 行））
尺寸容差：1.0 mm（写进产物，评审方可复算）

对拍结论 3 一致 / 1 部分一致 / 0 不一致
需人工判定 1 · 单列 1 · 拒判 1 · 脏行 1（不参与对拍）

首条结论 V-1：EXAM-0001 部位=一致 尺寸=一致 数量=一致 → 一致（规则 R5、R6、R7）
  报告原句：右下肺见类圆形结节影，边界清楚，最大径约 8mm。（report-findings.txt:3）
  标注原句：EXAM-0001,v3.2,<EXAMPLE_LOT>,右下肺,8.2,mm,1（vendor-ai-annotations-GB18030.csv:3）
  脏行：vendor-ai-annotations-GB18030.csv:9 数量列非数字: 待定（不参与对拍）

产物：out/verdicts.csv
产物：out/pending-review.csv
```

## 概念 / 实测对照

### 视觉目标

结构化视觉目标卡见 [`docs/concepts/visual-target-card.md`](docs/concepts/visual-target-card.md)：评估卡预览页的三个状态（起始态 / 首个可用瞬间 / 成形态）、配色（主色 `#0891b2` + 语义四色）、字体与信息层级，以及「只用当前依赖做得出来」的可达性约束。

本仓库运行环境不具备图像生成能力，因此**没有概念图**，只有这张卡 —— 不放占位图，也不拿设计稿冒充实测。

### 实测证据

以下均为真实运行截图（卡片预览页用真实样例跑出的 payload 渲染，CLI 会话为终端原样输出，评估表片段来自 `demo.sh` 的真实导出），全部保存在 `docs/screenshots/`：

- ![1440 视口：满数据主屏与真实评估卡 payload](docs/screenshots/viewport-1440.png)
- ![1024 视口：主屏布局不塌、数字右对齐](docs/screenshots/viewport-1024.png)
- ![768 视口：平板宽度单列折叠](docs/screenshots/viewport-768.png)
- ![390 视口：手机宽度无横向溢出](docs/screenshots/viewport-390.png)
- ![空态：本批未取到可对拍的检查并给下一步动作](docs/screenshots/state-empty.png)
- ![错态：PACS 检索失败、错误码与处置建议同时出现](docs/screenshots/state-error.png)
- ![加载态：正在取回本批检查与标注](docs/screenshots/state-loading.png)
- ![告警卡变体：真实失败 payload 渲染](docs/screenshots/variant-alert.png)
- ![指令卡变体：真实批次下达 payload 渲染](docs/screenshots/variant-instruction.png)
- ![日报卡变体：真实汇总 payload 渲染](docs/screenshots/variant-daily.png)
- ![真实 CLI 会话：run / verify / audit 终端输出](docs/screenshots/cli-session.png)
- ![真实导出评估表片段：16 列含公式、分母、分项一致率与确认人](docs/screenshots/assessment-table.png)

> **诚实标注**：视觉目标卡描述起始态 / 首个可用瞬间 / 成形态三阶段，以及成形态的抽屉与常驻摘要行；实测预览页与令牌、卡片骨架和语义四色一致，已覆盖四档视口、七态、三变体、真实 CLI 与真实评估表，但**抽屉与常驻摘要行尚未接入真实业务数据**，两者并不完全一致。CLI 与评估表截图是把真实终端文本与真实 CSV 原样渲染为 HTML 后截图，未改写内容，也不等同院内 PACS 生产界面。

## 架构与数据流

```
   ┌──────────────────────┐        ┌──────────────────────┐
   │ 院内 PACS            │        │ 厂商 AI 标注交付目录  │
   │ QIDO-RS 检索(读)     │        │ CSV / JSON 文件(读)  │
   │ WADO-RS 取回(读)     │        │ GB18030 / 缺列 / 脏行 │
   │ C-FIND 降级面(读)    │        └──────────┬───────────┘
   └──────────┬───────────┘                   │
              │                               │
              ▼                               ▼
   ┌──────────────────────────────────────────────────────┐
   │ 取数适配层：统一内部结构 + 缺字段登记 + 脏行登记      │
   │   ExamRecord / ReportFinding / AiAnnotation          │
   └──────────────────────────┬───────────────────────────┘
                              ▼
   ┌──────────────────────────────────────────────────────┐
   │ 取值层：同一棵属性树 + 按属性路径取字段（带锚点）      │
   │   报告正文 → 病灶条目（部位 / 尺寸 / 数量 + 行号）    │
   └──────────────────────────┬───────────────────────────┘
                              ▼
   ┌──────────────────────────────────────────────────────┐
   │ 三方实体绑定：StudyInstanceUID > AccessionNumber+日期 │
   │              > 院内检查号+日期+科别；唯一命中才算绑上 │
   └──────────────────────────┬───────────────────────────┘
                              ▼
   ┌──────────────────────────────────────────────────────┐
   │ 对拍指标引擎                                          │
   │   R5 部位一致 / R6 尺寸容差 / R7 数量一致             │
   │   R8 报告未提及单列 / R11 显式拒判                   │
   │   一致率 = 分子 / 分母（分母取本批计划抽查例数）      │
   └──────────────────────────┬───────────────────────────┘
                              ▼
        ┌─────────────────────┴─────────────────────┐
        ▼                                           ▼
 ┌────────────────────┐                  ┌────────────────────┐
 │ IM 群卡片          │                  │ 评估表导出          │
 │ 评估卡/指令卡/      │                  │ XLSX + CSV，16 列   │
 │ 日报卡/告警卡       │                  │ 公式列 + 分母列    │
 └─────────┬──────────┘                  └─────────┬──────────┘
           │  按钮回调（仅绑 127.0.0.1）              │
           ▼                                          ▼
 ┌──────────────────────────────────────────────────────────┐
 │ state.db 草稿态 → 人工确认 / 改判闸门（ReviewGate）       │
 │ 改判留痕 · 未确认不得出站 · 回调按 event_id 去重          │
 └──────────────────────────┬───────────────────────────────┘
                            ▼
 ┌──────────────────────────────────────────────────────────┐
 │ 幂等写回（IdempotencyGuard + RetryPolicy）                │
 │ 幂等键 = batch_id|model_version|exam_no                  │
 │ 409 取既有回执 · 5xx/超时有界重试 · 失败落补偿队列        │
 └──────────────────────────┬───────────────────────────────┘
                            ▼
 ┌──────────────────────────────────────────────────────────┐
 │ 院内 AI 模型评估台账（receipt_no 回执落 state.db）       │
 │ 结构化 JSON 行日志 + audit.db 审计（等级 0/4/8/12）      │
 └──────────────────────────────────────────────────────────┘
```

### 关键不变量

- **每条结论带锚点**：报告原句、标注原句与它们在原始文件里的行号随结论一起落盘，结论不脱离原文。
- **不可比 ≠ 不一致**：某一侧没写尺寸 / 数量不可确定 / 绑定不唯一时，该维度判「不可比」或「需人工判定」，不进不一致分子，也不进分母。
- **分母口径唯一**：分母只能取本批计划抽查例数；任何试图用已取回数 / 已判定数覆盖分母的路径都必须抛错并记审计。
- **失败不静默改数据**：取不到、超时、编码不对、目录为空，各有独立错误码；任何失败路径都不得拿旧数据顶替本批结果。
- **写回幂等**：写回请求带幂等键 `batch_id + model_version + exam_no`，同批次重复下达复用已有批次，不产生第二份评估。
- **模型降级不改口径**：语义归并不可用时降级到确定性匹配，仅分歧条目数变化，分母与公式不变。
- **人工确认闸门**：`DRAFT` 结论不得写回；改判与撤回均留痕（原判、原依据、改判人、时间、理由），不物理删除结论。
- **写回必须持回执号**：台账 2xx 缺 `receipt_no` 一律判失败；失败时评估表、评估卡、告警卡、群消息流四处同标「未写回」，并落 `PENDING_COMPENSATION` 补偿队列。
- **回调不重复执行**：`event_id` 去重 + 签名与 token 常量时间比对；处理失败回滚事件占位并写告警，不泄露密钥或异常栈。
- **出站卡片不泄患者信息**：`CardPrivacy` 仅允许内部检查号，拦截患者姓名、住院号、身份证号、手机号与长数字。

## 安全与合规边界

- 本系统只做**一致性评估**，不输出诊断与治疗建议，不代替放射科医师判读。
- 所有对拍结论都是**草稿**，须由医务人员逐条确认或改判后才写回院内台账；系统不代签、不自动签名。
- 产物只落内部检查号与病灶属性值，不落患者姓名、住院号等可识别明细；送模型的文本先做去标识。
- 命中危急值描述时只提示「须走院内危急值报告流程」，不代发、不自动通知患者，且该条不进入自动写回集合。
- 所有外部凭据只从环境变量读取，不提交 `.env`、不落日志；IM 回调服务只绑 `127.0.0.1`，显式拒绝 `0.0.0.0` / `::` / `*`。
- 产品代码不含故障注入分支；`DISCONNECT` / `FIXED_DELAY` / `FIXED_5XX` 仅存在于测试层，用于演练失败不静默改数据。

## 验收与自检

| 验收项 | 命令 | 期望结果 |
|--------|------|----------|
| 全量单测通过 | `mvn -q test` | `Tests run: 230, Failures: 0, Errors: 0` |
| 金标准回归三数达阈值 | `java -jar target/imaging-ai-consistency.jar gold` | `GOLD_REPORT ... precision=1.0000 recall=1.0000 reject_rate=1.0000 passed=true`；明细见 `reports/gold-matrix.md` |
| 一条命令端到端真跑 | `mvn -q -DskipTests package && bash demo.sh` | `DEMO_OK`、`DEMO_WRITEBACK written=12`、`DEMO_ASSERT ... receipts=12 ledger=12 audit=audit.db` |
| 三路取数一致性复核 | `java -jar target/imaging-ai-consistency.jar verify` | `VERIFY conformance_cases=60 differences=0` |
| 审计回溯 | `java -jar target/imaging-ai-consistency.jar audit --batch demo --audit-db audit.db` | `AUDIT_SUMMARY batch_id=demo events>=3`，单次干净跑批为 3 条，结果等级落在 0 / 4 / 8 / 12 |
| 产物带依据 | `head -2 out/verdicts.csv` | 表头含 `verdict` / `report_evidence` / `report_line` / `rule_ids`；首行含 `EXAM-0001`、`R5`、`report-findings.txt` |
| 判不了的单列 | `cat out/pending-review.csv` | 含「需人工判定」「单列-报告未提及」「拒判」三类行，各带原因码 |
| 压力集不参与判定 | `python3 tests/stress/build_stress.py --verify` | `STRESS cases=650 ... gold_overlap=0 edges=五类齐全` |
| UI 基线体检 | `python3 ../../../cf_ui_ref.py --audit .` | `全部通过`（0 error / 0 warn） |
| 产物不含患者明细 | `grep -E '姓名|住院号|身份证' out/verdicts.csv` | 无匹配 |
| README 丰度与占位自检 | `python3 scripts/check-readme.py` | `README_CHECK h2=13 h3=18 ...` 与 `README_OK`（含截图引用文件存在、无占位词与上游名） |

## 项目结构

```
imaging-ai-consistency/
├── pom.xml                     # Java 17 + Maven 构建（shade 出可执行 fat jar）
├── README.md                   # 本文件：产品说明
├── qrcode.jpg                  # 关注二维码
├── .gitignore                  # 排除运行时产物，不排除 qrcode.jpg
├── demo.sh                     # 一条命令跑通全流程（造样例→评估表→确认→写回回执）
├── docs/
│   ├── concepts/               # 视觉目标卡与概念约束
│   │   └── visual-target-card.md
│   ├── DESIGN.md               # 设计令牌清单、改写记录、卡片用法约定
│   ├── ui-stack.md             # 前端选型六项决策
│   ├── error-codes.md          # 58+ 错误码与「该找谁」处置建议
│   └── screenshots/            # 12 张真实运行截图（四视口/七态/三变体/CLI/评估表）
├── design-system/              # 设计令牌与设计系统（tokens.css 为可执行真源）
│   ├── tokens.css
│   ├── tokens.json
│   └── MASTER.md
├── reports/                    # 金标准与基准产物
│   ├── gold-matrix.json        # 60 例混淆矩阵（机器可读）
│   ├── gold-matrix.md          # 人读版混淆矩阵 + 三个数 + 误判 Top 清单
│   ├── misjudged.md            # 逐例结果与误判明细
│   └── benchmark-baseline.md   # 简单规则基线对比
├── ui/card-preview/            # 评估卡预览页（真实 payload + 七态 + 三变体）
│   ├── index.html
│   ├── preview.js
│   ├── preview.css
│   ├── payloads.js             # 由真实样例跑出的四变体 payload
│   └── payloads/
├── scripts/
│   ├── capture-ui.py           # CDP 真实视口与状态截图
│   ├── render-evidence-html.py # 真实 CLI 输出与评估表片段渲染
│   ├── render-gold-matrix.py   # 人读混淆矩阵渲染
│   └── mock-ledger.py          # 仅用于 demo.sh 的本机台账替身
├── tests/
│   ├── gold/                   # 60 例人工金标准夹具与序列化器
│   ├── stress/                 # 650 例压力集与生成器（不参与通过判定）
│   └── samples/                # 脱敏形态样例（报告正文 + GB18030 标注清单）
├── out/                        # 运行产物（demo.sh 生成，发布前清理）
└── src/
    ├── main/
    │   ├── java/com/imagingai/consistency/
    │   │   ├── Main.java                 # 进程入口
    │   │   ├── adapter/                  # PACS/RIS/标注交付/台账视图适配器
    │   │   ├── cli/                      # RunCommand / DemoPipeline / 日志与审计
    │   │   ├── compare/                  # 对拍内核、拒判、危急值规则
    │   │   ├── gold/                     # 金标准回归与报告写入
    │   │   ├── im/                       # 卡片 payload、隐私护栏、回调服务、指令解析
    │   │   ├── metrics/                  # 分母守护、指标引擎、公式核验
    │   │   ├── model/                    # 取值锚点 / 两侧条目 / 结论结构
    │   │   ├── parse/                    # 报告正文切分、交付清单解析、部位同义词表
    │   │   ├── report/                   # 评估表 XLSX/CSV 导出与结论落盘
    │   │   ├── state/                    # 状态库 v4、人工确认闸门、幂等、补偿队列
    │   │   └── writeback/                # 台账 HTTP 客户端、回执、有界重试与补偿
    │   └── resources/anatomy/site-synonyms.csv  # 部位同义词表
    └── test/java/com/imagingai/consistency/      # 230 个单测与回归测试
```

## License

MIT

---

## 关注我们

欢迎扫码关注公众号，获取项目更新与交流加群：

![关注我们](qrcode.jpg)