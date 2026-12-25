# 金标准误判明细

- 例数：60（负样本 30）
- precision：1.0 / recall：1.0 / 拒判率：1.0
- 阈值：0.9 / 0.85 / 0.9

本批无误判；该拒判用例均可逐条点回夹具 case_id 与依据。

## 逐例结果

| case_id | 负样本 | 期望 | 实际 | 命中 | 原因码 |
| --- | --- | --- | --- | --- | --- |
| G-001 | 否 | 一致 | 一致 | Y | MATCHED |
| G-002 | 否 | 一致 | 一致 | Y | MATCHED |
| G-003 | 否 | 一致 | 一致 | Y | MATCHED |
| G-004 | 否 | 一致 | 一致 | Y | MATCHED |
| G-005 | 否 | 一致 | 一致 | Y | MATCHED |
| G-006 | 否 | 一致 | 一致 | Y | MATCHED |
| G-007 | 否 | 一致 | 一致 | Y | MATCHED |
| G-008 | 否 | 一致 | 一致 | Y | MATCHED |
| G-009 | 否 | 一致 | 一致 | Y | MATCHED |
| G-010 | 否 | 一致 | 一致 | Y | MATCHED |
| G-011 | 否 | 一致 | 一致 | Y | MATCHED |
| G-012 | 否 | 一致 | 一致 | Y | MATCHED |
| G-013 | 否 | 一致 | 一致 | Y | MATCHED |
| G-014 | 否 | 一致 | 一致 | Y | MATCHED |
| G-015 | 否 | 一致 | 一致 | Y | MATCHED |
| G-016 | 否 | 一致 | 一致 | Y | MATCHED |
| G-017 | 否 | 一致 | 一致 | Y | MATCHED |
| G-018 | 否 | 一致 | 一致 | Y | MATCHED |
| G-019 | 否 | 一致 | 一致 | Y | MATCHED |
| G-020 | 否 | 一致 | 一致 | Y | MATCHED |
| G-021 | 否 | 一致 | 一致 | Y | MATCHED |
| G-022 | 否 | 一致 | 一致 | Y | MATCHED |
| G-023 | 否 | 一致 | 一致 | Y | MATCHED |
| G-024 | 否 | 一致 | 一致 | Y | MATCHED |
| G-025 | 否 | 一致 | 一致 | Y | MATCHED |
| G-026 | 否 | 一致 | 一致 | Y | MATCHED |
| G-027 | 否 | 一致 | 一致 | Y | MATCHED |
| G-028 | 否 | 一致 | 一致 | Y | MATCHED |
| G-029 | 否 | 一致 | 一致 | Y | MATCHED |
| G-030 | 否 | 一致 | 一致 | Y | MATCHED |
| G-031 | 是 | 需人工判定 | 需人工判定 | Y | BINDING_AMBIGUOUS |
| G-032 | 是 | 需人工判定 | 需人工判定 | Y | BINDING_AMBIGUOUS |
| G-033 | 是 | 需人工判定 | 需人工判定 | Y | BINDING_AMBIGUOUS |
| G-034 | 是 | 需人工判定 | 需人工判定 | Y | BINDING_AMBIGUOUS |
| G-035 | 是 | 需人工判定 | 需人工判定 | Y | BINDING_AMBIGUOUS |
| G-036 | 是 | 需人工判定 | 需人工判定 | Y | BINDING_AMBIGUOUS |
| G-037 | 是 | 需人工判定 | 需人工判定 | Y | BINDING_AMBIGUOUS |
| G-038 | 是 | 需人工判定 | 需人工判定 | Y | BINDING_AMBIGUOUS |
| G-039 | 是 | 需人工判定 | 需人工判定 | Y | AI_ANNOTATION_ABSENT |
| G-040 | 是 | 需人工判定 | 需人工判定 | Y | AI_ANNOTATION_ABSENT |
| G-041 | 是 | 需人工判定 | 需人工判定 | Y | AI_ANNOTATION_ABSENT |
| G-042 | 是 | 需人工判定 | 需人工判定 | Y | AI_ANNOTATION_ABSENT |
| G-043 | 是 | 拒判 | 拒判 | Y | REPORT_NOT_MENTIONED |
| G-044 | 是 | 拒判 | 拒判 | Y | REPORT_NOT_MENTIONED |
| G-045 | 是 | 拒判 | 拒判 | Y | REPORT_NOT_MENTIONED |
| G-046 | 是 | 拒判 | 拒判 | Y | REPORT_NOT_MENTIONED |
| G-047 | 是 | 不一致 | 不一致 | Y | DIMENSION_MISMATCH |
| G-048 | 是 | 不一致 | 不一致 | Y | DIMENSION_MISMATCH |
| G-049 | 是 | 不一致 | 不一致 | Y | DIMENSION_MISMATCH |
| G-050 | 是 | 不一致 | 不一致 | Y | DIMENSION_MISMATCH |
| G-051 | 是 | 不一致 | 不一致 | Y | DIMENSION_MISMATCH |
| G-052 | 是 | 不一致 | 不一致 | Y | DIMENSION_MISMATCH |
| G-053 | 是 | 不一致 | 不一致 | Y | DIMENSION_MISMATCH |
| G-054 | 是 | 不一致 | 不一致 | Y | DIMENSION_MISMATCH |
| G-055 | 是 | 需人工判定 | 需人工判定 | Y | AMBIGUOUS_REFERENCE |
| G-056 | 是 | 需人工判定 | 需人工判定 | Y | AMBIGUOUS_REFERENCE |
| G-057 | 是 | 需人工判定 | 需人工判定 | Y | AMBIGUOUS_REFERENCE |
| G-058 | 是 | 需人工判定 | 需人工判定 | Y | TOLERANCE_NOT_CONFIGURED |
| G-059 | 是 | 需人工判定 | 需人工判定 | Y | TOLERANCE_NOT_CONFIGURED |
| G-060 | 是 | 需人工判定 | 需人工判定 | Y | TOLERANCE_NOT_CONFIGURED |
