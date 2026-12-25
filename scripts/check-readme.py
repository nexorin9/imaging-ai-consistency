#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""README 丰度与发布态自检：章节数、表格、代码块、字数、架构图、截图引用、占位词与上游名。"""
from __future__ import annotations

import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
README = ROOT / "README.md"

PLACEHOLDERS = (
    "Phase 4 后" + "续",
    "TB" + "D",
    "待" + "补(?!偿)",  # 保留领域词「待补偿」
    "（填" + "写）",
    "后续 task",
    "后续任务",
    "落地后填充",
    "落地后引用",
)
UPSTREAM = ("dcm4che", "github.com", "upstream repo")


def main() -> int:
    text = README.read_text(encoding="utf-8")
    h2 = text.count("\n## ")
    h3 = text.count("\n### ")
    rows = text.count("\n|")
    fences = text.count("\n```")
    chars = len(text)
    diagrams = text.count("┌─")
    refs = re.findall(r"!\[[^\]]*\]\((docs/screenshots/[^)]+)\)", text)
    missing = [r for r in refs if not (ROOT / r).exists()]
    hits = [p for p in PLACEHOLDERS if re.search(p, text)] + [
        u for u in UPSTREAM if u.lower() in text.lower()]

    print("README_CHECK h2=%d h3=%d table_rows=%d fences=%d chars=%d ascii=%d screenshots=%d"
          % (h2, h3, rows, fences, chars, diagrams, len(refs)))
    errors = []
    if not (h2 >= 10 and h3 >= 8 and rows >= 5 and fences >= 8 and chars >= 5000):
        errors.append("丰度不足")
    if diagrams < 1:
        errors.append("缺 ASCII 架构图")
    if len(refs) < 1 or missing:
        errors.append("截图引用缺失或文件不存在: " + str(missing))
    if hits:
        errors.append("残留占位词或上游名: " + str(hits))
    if errors:
        for e in errors:
            print("README_ERROR " + e)
        return 1
    print("README_OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
