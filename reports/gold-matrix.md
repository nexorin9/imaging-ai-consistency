# 金标准混淆矩阵（人读版）

> 数字直接取自 `reports/gold-matrix.json`（由 `GoldRegressionTest` 跑 60 例人工金标准产出）；
> `tests/stress/` 压力集仅测鲁棒性与性能，不参与通过判定，也不写入本报告。

## 混淆矩阵

| 期望 \ 实际 | 一致 | 不一致 | 拒判 | 需人工判定 |
| --- | --- | --- | --- | --- |
| 一致 | 30 | 0 | 0 | 0 |
| 不一致 | 0 | 8 | 0 | 0 |
| 拒判 | 0 | 0 | 4 | 0 |
| 需人工判定 | 0 | 0 | 0 | 18 |

合计 60 例（负样本 30 例）；TP=30 FP=0 FN=0 TN=8。

## 三个关键数

| 指标 | 实测 | 阈值 | 是否达标 |
| --- | --- | --- | --- |
| precision（精确率） | 1.0000 | 0.90 | 是 |
| recall（敏感度） | 1.0000 | 0.85 | 是 |
| 拒判率 | 1.0000 | 0.90 | 是 |

口径：阳性=期望一致(CONSISTENT)；阴性=期望不一致(PARTIAL/INCONSISTENT)；precision=TP/(TP+FP)；recall=TP/(TP+FN)；拒判率=该拒判且拒对数/期望拒判或需人工判定数；LISTED_SEPARATELY 归拒判类，不进不一致。

## 误判 Top 清单

本批误判 0 条。以下列出 5 条该拒判 / 需人工判定的代表性用例，供医务部复核依据（均命中）：

| case_id | 负样本 | 期望 | 实际 | 原因码 |
| --- | --- | --- | --- | --- |
| G-031 | 是 | 需人工判定 | 需人工判定 | BINDING_AMBIGUOUS |
| G-032 | 是 | 需人工判定 | 需人工判定 | BINDING_AMBIGUOUS |
| G-033 | 是 | 需人工判定 | 需人工判定 | BINDING_AMBIGUOUS |
| G-034 | 是 | 需人工判定 | 需人工判定 | BINDING_AMBIGUOUS |
| G-035 | 是 | 需人工判定 | 需人工判定 | BINDING_AMBIGUOUS |

逐例明细见 `reports/misjudged.md`。
