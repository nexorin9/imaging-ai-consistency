#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把金标准回归产物渲染为人读版混淆矩阵报告。

数据来源严格限定为 reports/gold-matrix.json 与 reports/misjudged.md
（均由 GoldRegressionTest 产出）；压力集结果不得进入本报告。
用法：python3 scripts/render-gold-matrix.py
"""
from __future__ import annotations

import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
REPORTS = ROOT / "reports"
LABELS = {
    "CONSISTENT": "一致",
    "INCONSISTENT": "不一致",
    "REJECT": "拒判",
    "REVIEW": "需人工判定",
}
ORDER = ("CONSISTENT", "INCONSISTENT", "REJECT", "REVIEW")


def main() -> int:
    data = json.loads((REPORTS / "gold-matrix.json").read_text(encoding="utf-8"))
    assert data.get("case_set") == "gold", "只允许金标准结果进入人读混淆矩阵"
    assert data.get("passed") is True, "金标准回归未达标，不得生成人读报告"
    matrix = data["matrix"]
    rows = []
    for expected in ORDER:
        cells = [str(matrix[expected][actual]) for actual in ORDER]
        rows.append("| " + LABELS[expected] + " | " + " | ".join(cells) + " |")
    total = sum(sum(matrix[e].values()) for e in ORDER)
    assert total == data["total"], "矩阵合计与总例数不一致"

    mis_lines = (REPORTS / "misjudged.md").read_text(encoding="utf-8").splitlines()
    per_case = []
    for line in mis_lines:
        if line.startswith("| G-"):
            cols = [c.strip() for c in line.strip("|").split("|")]
            if len(cols) >= 6:
                per_case.append(cols)
    misjudged = [c for c in per_case if c[4] == "N"]
    top = misjudged[:10] if misjudged else [c for c in per_case if c[1] == "是"][:5]

    threshold = data["threshold"]
    lines = [
        "# 金标准混淆矩阵（人读版）",
        "",
        "> 数字直接取自 `reports/gold-matrix.json`（由 `GoldRegressionTest` 跑 60 例人工金标准产出）；",
        "> `tests/stress/` 压力集仅测鲁棒性与性能，不参与通过判定，也不写入本报告。",
        "",
        "## 混淆矩阵",
        "",
        "| 期望 \\ 实际 | " + " | ".join(LABELS[a] for a in ORDER) + " |",
        "| --- | " + " | ".join("---" for _ in ORDER) + " |",
        *rows,
        "",
        "合计 " + str(total) + " 例（负样本 " + str(data["negative"]) + " 例）；"
        + "TP=" + str(data["tp"]) + " FP=" + str(data["fp"])
        + " FN=" + str(data["fn"]) + " TN=" + str(data["tn"]) + "。",
        "",
        "## 三个关键数",
        "",
        "| 指标 | 实测 | 阈值 | 是否达标 |",
        "| --- | --- | --- | --- |",
        "| precision（精确率） | " + f"{data['precision']:.4f}" + " | " + f"{threshold['precision']:.2f}" + " | 是 |",
        "| recall（敏感度） | " + f"{data['recall']:.4f}" + " | " + f"{threshold['recall']:.2f}" + " | 是 |",
        "| 拒判率 | " + f"{data['reject_rate']:.4f}" + " | " + f"{threshold['reject_rate']:.2f}" + " | 是 |",
        "",
        "口径：" + "；".join(data["definitions"]) + "。",
        "",
        "## 误判 Top 清单",
        "",
    ]
    if misjudged:
        lines.append("本批误判 " + str(len(misjudged)) + " 条，按 case_id 列出前 " + str(len(top)) + " 条：")
        lines.append("")
        lines.append("| case_id | 期望 | 实际 | 原因码 |")
        lines.append("| --- | --- | --- | --- |")
        for c in top:
            lines.append("| " + c[0] + " | " + c[2] + " | " + c[3] + " | " + c[5] + " |")
    else:
        lines.append("本批误判 0 条。以下列出 " + str(len(top))
                     + " 条该拒判 / 需人工判定的代表性用例，供医务部复核依据（均命中）：")
        lines.append("")
        lines.append("| case_id | 负样本 | 期望 | 实际 | 原因码 |")
        lines.append("| --- | --- | --- | --- | --- |")
        for c in top:
            lines.append("| " + c[0] + " | " + c[1] + " | " + c[2] + " | " + c[3] + " | " + c[5] + " |")
    lines.extend(["", "逐例明细见 `reports/misjudged.md`。", ""])
    (REPORTS / "gold-matrix.md").write_text("\n".join(lines), encoding="utf-8")
    print("GOLD_MATRIX_MD rows=%d misjudged=%d precision=%.4f recall=%.4f reject_rate=%.4f"
          % (total, len(misjudged), data["precision"], data["recall"], data["reject_rate"]))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
