# 双标注一致性（Cohen's Kappa）

- 例数：60；一致 55；分歧 5
- 实际一致率 po = 0.916667
- 偶然一致率 pe = 0.359444
- Cohen's Kappa = (po - pe) / (1 - pe) = 0.869905
- 判定类别：CONSISTENT / PARTIAL / NEEDS_REVIEW / LISTED_SEPARATELY

## 四分类矩阵（行=主标，列=二标）

| 主标\二标 | CONSISTENT | PARTIAL | NEEDS_REVIEW | LISTED_SEPARATELY |
| --- | ---: | ---: | ---: | ---: |
|CONSISTENT| 28 | 1 | 1 | 0 |
|PARTIAL| 1 | 7 | 0 | 0 |
|NEEDS_REVIEW| 1 | 1 | 16 | 0 |
|LISTED_SEPARATELY| 0 | 0 | 0 | 4 |

## 分歧清单（供医务部裁定）

| case_id | 主标 | 主标依据 | 二标 | 二标依据 | 裁定 | 裁定人 | 时间 |
| --- | --- | --- | --- | --- | --- | --- | --- |
|G-002|CONSISTENT|R5 部位同义归一到同一解剖编码（DICOM PS3.16）；R6 尺寸差在本批容差内；R7 数量相等|PARTIAL|第二标关注 12.0mm 与 11.5mm 的测量可重复性，建议人工复核|CONSISTENT|医务部|2026-12-18|
|G-015|CONSISTENT|R5 部位同义归一到同一解剖编码（DICOM PS3.16）；R6 尺寸差在本批容差内；R7 数量相等|NEEDS_REVIEW|第二标认为左上肺与左肺上叶需确认是否同一解剖分区|CONSISTENT|医务部|2026-12-18|
|G-047|PARTIAL|R5 部位同义归一到同一编码（一致）；R6 尺寸差 7.0mm 远超容差 1mm——尺寸维度不一致，整体部分一致；容差口径参照 YY/T 1858—2022 Δ 思路（经验推断）|CONSISTENT|第二标认为 8mm 与 15mm 可能为不同测量口径，暂不判不一致|PARTIAL|医务部|2026-12-18|
|G-055|NEEDS_REVIEW|R5 报告写「右下肺背段」未命中部位同义词表，与 AI「右肺下叶」是否同一位置需临床裁决；DICOM PS3.16 解剖编码无法归一 → R11 需人工判定，不产生伪一致|PARTIAL|第二标认为部位存疑但尺寸与数量一致，倾向部分一致|NEEDS_REVIEW|医务部|2026-12-18|
|G-058|NEEDS_REVIEW|R6 本批尺寸容差未显式配置（经验推断项不得用默认值糊过去）——按 spec 判拒判 TOLERANCE_NOT_CONFIGURED，不出一致也不出不一致；R11 需人工补齐阈值|CONSISTENT|第二标误用了默认 1mm 容差，认为尺寸差在容差内|NEEDS_REVIEW|医务部|2026-12-18|
