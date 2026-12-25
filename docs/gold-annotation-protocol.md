# 金标准标注方案（tests/gold/）

## 1. 目的

本目录的 60 例是**人工标注金标准**，是「判得对」的唯一 truth 来源，参与通过判定。
它与 `tests/stress/`（生成器造的压力集，只做鲁棒性）物理分开，二者按输入哈希查重、无交集。

## 2. 标注人角色与裁定流程

| 角色 | 职责 |
|---|---|
| 放射科医师（主标） | 逐例给出 `primary_verdict` / `primary_basis` 与 `expected_verdict`，只看脱敏后的报告 finding 与厂商标注 finding |
| 临床数据中心 AI 评估岗（二标） | 独立给出 `secondary_verdict` / `secondary_basis`，不参照主标结果 |
| 医务部 | 两标不一致时裁定，把结果写入 `adjudicated_verdict` / `adjudicator` / `adjudicated_at`，并置 `labelers.adjudicated=true` |

两标之间的一致性由 `scripts/kappa.sh` 计算 Cohen's Kappa（四类判定：
`CONSISTENT / PARTIAL / NEEDS_REVIEW / LISTED_SEPARATELY`），分歧条目落 `reports/kappa-agreement.md`。
裁定回写只写裁定字段，原始两份标注与 `expected_verdict` 永不被覆盖。
本仓库的标注为可公开演示的合成标注，不来自真实医院。

标注人**不运行**判定内核来产生期望值 —— 期望值来自临床语义判断，否则就是「按规则造答案，规则当然全过」的自证循环。
`build_gold.py` 只是把本方案的人工标注表序列化为 `cases.json`，并做例数 / 占比 / 查重校验，**不计算** `expected_verdict`。

## 3. 夹具字段（`cases.json` 每例）

- `case_id`：金标准编号 G-001…G-060
- `input.exam_no`：脱敏检查号 `EXAM-Gxxx`（占位，无患者明细）
- `input.tolerance_mm` / `input.tolerance_configured`：尺寸容差与是否显式配置
- `input.binding_candidates`：三方绑定命中候选数（1 = 唯一命中，>1 = 歧义）
- `input.report_findings[]` / `input.ai_annotations[]`：两侧 finding（siteText / siteCode / sizeValue / sizeUnit / quantity / quantityIndeterminate）
- `expected_verdict`：`CONSISTENT | PARTIAL | INCONSISTENT | NEEDS_REVIEW | LISTED_SEPARATELY | REJECTED`
- `expected_basis`：命中规则编号（R1–R11）
- `is_negative`：是否为负样本（相对「一致」正类而言的「不一致 / 判不出 / 判错 / 需人工」）
- `basis`：规则编号 + 依据文号的可读说明
- `primary_verdict` / `primary_basis`：主标判定与依据
- `secondary_verdict` / `secondary_basis`：二标判定与依据
- `adjudicated_verdict` / `adjudicator` / `adjudicated_at` / `adjudication_note`：医务部裁定记录
- `labelers`：主标 / 二标角色与是否已裁定

## 4. 负样本构成（30 例，≥50%）

| 类别 | 例数 | case_id | expected_verdict | 依据规则 / 文号 |
|---|---|---|---|---|
| 应判不出（三方绑定不唯一） | 8 | G-031…G-038 | NEEDS_REVIEW | R11 + 实体绑定优先级（spec §5） |
| 应拒绝（AI 标注缺席 / 报告缺失） | 8 | G-039…G-046 | NEEDS_REVIEW / LISTED_SEPARATELY | R11 / R8 + 国卫医发〔2018〕8号 十、查对制度 |
| 应判错（尺寸超阈 / 数量不等） | 8 | G-047…G-054 | PARTIAL | R6（YY/T 1858—2022 Δ 口径）/ R7 |
| 需人工判定（同义异述 / 容差未配置） | 6 | G-055…G-060 | NEEDS_REVIEW | R5（DICOM PS3.16）/ R6（经验推断，须显式配置） |

正样本 30 例（G-001…G-030）期望 `CONSISTENT`：两侧部位归一到同一解剖编码、尺寸差在本批容差内（或该维度不可比）、数量相等（或不可确定）。

## 5. 依据文号（对齐 spec §6 规则表）

- **R5 部位一致**：DICOM PS3.16 解剖区域编码 + 部位同义词表；同义异述未命中 → 需人工判定。
- **R6 尺寸容差**：经验推断项（院内无量限文件），容差阈值参照 YY/T 1858—2022 的 Δ 允差区间思路，须显式配置并写进产物；未配置 → 拒判。
- **R7 数量一致**：经验推断，两侧病灶个数相等。
- **R8 报告未提及 ≠ 不一致**：国卫医发〔2018〕8号「十、查对制度」——产品只做对照项，不代替医务人员复核。
- **R11 显式拒判**：绑定不唯一 / 标注缺席 / 报告缺失 / 同义异述 / 容差未配置，均列「判不了」清单，不混入一致率。

## 6. 防泄漏与三集隔离

1. 本夹具**不得**由判定规则或合成器产出；`build_gold.py` 仅序列化人工标注表。
2. `tests/gold/`（参与判定）、`tests/stress/`（生成器压力集）、`tests/samples/`（单测边界样例）三目录物理分开。
3. 按输入哈希（检查号 + 两侧 finding 规范化后 SHA-256）两两查重，三集无交集。
4. 夹具中不写产品内部常量名，产品源码不写夹具答案（`G-xxx` 仅出现在夹具与回归读取器）。

## 7. 可复算入口

```
python3 tests/gold/build_gold.py --verify     # 校验例数 / 负样本占比 / 输入哈希查重
mvn -q -Dtest=GoldFixtureTest test           # Java 侧加载夹具并断言，输出例数与负样本占比
```
