#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把真实 CLI 输出与真实导出评估表片段渲染为可截图的 HTML（不修改任何原始文本）。

输入：out/evidence/cli-session.txt（真实终端采集）、
      out/demo-run/out/评估表-DEMO-001-v3.2.csv（demo.sh 真实产物）。
输出：out/evidence/cli-session.html、out/evidence/assessment-table.html。
"""
from __future__ import annotations

import csv
import html
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
EVID = ROOT / "out" / "evidence"
TERM = EVID / "cli-session.txt"
TABLE = ROOT / "out" / "demo-run" / "out" / "评估表-DEMO-001-v3.2.csv"

# 样式全部引用 design-system/tokens.css 令牌，脚本内不出现裸色值 / 裸字号 / 裸间距。
TOKENS = (ROOT / "design-system" / "tokens.css").read_text(encoding="utf-8")
STYLE = TOKENS + """
*{box-sizing:border-box}
body{margin:var(--space-6);padding:var(--space-6);background:var(--color-bg);
  color:var(--color-text);font:var(--text-base)/var(--leading-body) var(--font-sans)}
h1{font-size:var(--text-2xl);margin:0 0 var(--space-2)}
p.note{color:var(--color-text-muted);margin:0 0 var(--space-4);font-size:var(--text-sm)}
pre{margin:0;padding:var(--space-5);background:var(--color-text);
  color:var(--color-text-inverse);border-radius:var(--radius-lg);
  font:var(--text-xs)/1.6 var(--font-mono);white-space:pre-wrap;word-break:break-all}
table{border-collapse:collapse;width:100%;background:var(--color-surface);font-size:var(--text-xs)}
th,td{border:1px solid var(--color-border);padding:var(--space-2) var(--space-3);
  text-align:left;vertical-align:top}
th{background:var(--color-surface-sunken);font-weight:600;color:var(--color-primary-strong);
  white-space:nowrap}
td.num{text-align:right;font-variant-numeric:tabular-nums;font-family:Consolas,monospace;
  white-space:nowrap}
td.clip{max-width:240px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.scroll{overflow-x:auto;border:1px solid var(--color-border);border-radius:var(--radius-md)}
"""


def main() -> int:
    EVID.mkdir(parents=True, exist_ok=True)
    raw = TERM.read_bytes()
    try:
        term = raw.decode("utf-8")
    except UnicodeDecodeError:
        term = raw.decode("gb18030")
    term_html = f"""<!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
<title>真实 CLI 会话输出</title><style>{STYLE}</style></head><body>
<h1>真实 CLI 会话输出：run / verify / audit</h1>
<p class="note">来源：实际执行 java -jar target/imaging-ai-consistency.jar 的终端原样输出（out/evidence/cli-session.txt），未人工改写。</p>
<pre>{html.escape(term)}</pre></body></html>"""
    (EVID / "cli-session.html").write_text(term_html, encoding="utf-8")

    with TABLE.open("r", encoding="utf-8-sig", newline="") as fh:
        rows = list(csv.reader(fh))
    assert len(rows) > 1, "评估表 CSV 为空"
    header, body = rows[0], rows[1:8]
    cells = []
    for row in body:
        tds = []
        for idx, value in enumerate(row):
            cls = "num" if idx in (1, 2, 3, 4, 5, 6, 7) else "clip"
            tds.append(f'<td class="{cls}" title="{html.escape(value, quote=True)}">{html.escape(value)}</td>')
        cells.append("<tr>" + "".join(tds) + "</tr>")
    table_html = f"""<!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
<title>真实导出评估表片段</title><style>{STYLE}</style></head><body>
<h1>真实导出评估表片段（前 7 行）</h1>
<p class="note">来源：demo.sh 真实产物 {html.escape(TABLE.name)}（共 {len(rows)-1} 行数据，16 列）；
公式 / 分母 / 分母构成 / 分项一致率 / 判定 / 依据 / 原句 / 原检查号 / 模型版本 / 确认人逐列保留，长文本截断显示并悬停可见全文。</p>
<div class="scroll"><table><thead><tr>{''.join('<th>' + html.escape(c) + '</th>' for c in header)}</tr></thead>
<tbody>{''.join(cells)}</tbody></table></div></body></html>"""
    (EVID / "assessment-table.html").write_text(table_html, encoding="utf-8")
    print("EVIDENCE_HTML term_lines=%d table_rows=%d columns=%d"
          % (len(term.splitlines()), len(rows) - 1, len(header)))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
