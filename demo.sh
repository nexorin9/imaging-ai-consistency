#!/usr/bin/env bash
# 一条命令跑通主业务路径：造样例 → 跑批次 → 出评估表 → 人工确认 → 写回拿回执号。
# 台账服务由 scripts/mock-ledger.py 在本地 127.0.0.1 起替身，仅用于可复现演示；
# 产品代码仍走真实 HTTP 协议与环境变量凭据，不读取 .env。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

PY="$(command -v python3 || command -v python)"
MVN="${MVN:-mvn}"
WORK="${DEMO_WORK_DIR:-$ROOT/out/demo-run}"
JAR="$ROOT/target/imaging-ai-consistency.jar"

if [ "${DEMO_SKIP_BUILD:-0}" != "1" ]; then
  if [ ! -f "$MVN" ] && ! command -v "$MVN" >/dev/null 2>&1; then
    echo "DEMO_ERROR 未找到 Maven；请先执行 mvn -q -DskipTests package，或设置 MVN 指向 mvn" >&2
    exit 1
  fi
  "$MVN" -q -DskipTests package
fi
if [ ! -f "$JAR" ]; then
  echo "DEMO_ERROR 构建产物缺失：$JAR" >&2
  exit 1
fi

rm -rf "$WORK"
mkdir -p "$WORK"

# 1) 造样例（固定种子、无患者明细），并整理成报告正文格式
"$PY" tests/samples/build_samples.py --out "$WORK/samples" --n 40
"$PY" - "$WORK/samples" <<'PY'
import json, sys
from pathlib import Path
samples = Path(sys.argv[1])
lines = ["示例报告正文（脱敏合成样例，仅含占位检查号）"]
for raw in (samples / "report-findings.jsonl").read_text(encoding="utf-8").splitlines():
    if not raw.strip():
        continue
    row = json.loads(raw)
    lines.append("检查号: " + row["examNo"])
    lines.append("所见: %s见结节影，最大径约 %smm，数量 %s。" % (
        row["siteText"], row["sizeValue"], row["quantity"]))
    lines.append("")
(samples / "report-findings.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
PY

# 2) 起本地台账替身（仅 127.0.0.1；Bearer 凭据只注入子进程）
PORT="$("$PY" -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1]); s.close()')"
export CF_MODEL_EVAL_BASE_URL="http://127.0.0.1:$PORT"
export CF_MODEL_EVAL_TOKEN="demo-local-token"
"$PY" scripts/mock-ledger.py --port "$PORT" --out "$WORK/ledger" > "$WORK/ledger.log" 2>&1 &
LEDGER_PID=$!
trap 'kill "$LEDGER_PID" 2>/dev/null || true' EXIT

for _ in $(seq 1 50); do
  if curl -fsS "$CF_MODEL_EVAL_BASE_URL/health" >/dev/null 2>&1; then
    break
  fi
  sleep 0.1
done
curl -fsS "$CF_MODEL_EVAL_BASE_URL/health" >/dev/null

# 3) 跑批次 → 出评估表 → 人工确认 → 写回拿回执号 → 日志与审计
java -jar "$JAR" demo \
  --batch DEMO-001 \
  --samples "$WORK/samples" \
  --out "$WORK/out" \
  --reviewer "放射科医师甲" \
  | tee "$WORK/demo.log"

# 4) 断言产物齐备
"$PY" - "$WORK" <<'PY'
import json, sys
from pathlib import Path
work = Path(sys.argv[1])
out = work / "out"
tables = sorted(out.glob("评估表-DEMO-001-*.xlsx"))
csvs = sorted(out.glob("评估表-DEMO-001-*.csv"))
assert tables and csvs, "评估表 xlsx/csv 缺失"
receipts = [json.loads(l) for l in (out / "writeback-receipts.jsonl").read_text(encoding="utf-8").splitlines() if l.strip()]
assert receipts and all(r.get("receipt_no") for r in receipts), "回执号缺失"
ledger = [json.loads(l) for l in (work / "ledger" / "ledger.jsonl").read_text(encoding="utf-8").splitlines() if l.strip()]
assert len(ledger) == len(receipts), "台账落盘条数与回执号不一致"
assert {r["receipt_no"] for r in receipts} == {r["receipt_no"] for r in ledger}, "回执号与台账不一致"
summary = (out / "logs" / "batch-summary.log").read_text(encoding="utf-8")
assert "BATCH_SUMMARY" in summary, "每批摘要缺失"
assert "写入状态" not in summary  # 避免未确认数据被误标
print("DEMO_ASSERT xlsx=%s csv=%s receipts=%d ledger=%d audit=%s"
      % (tables[0].name, csvs[0].name, len(receipts), len(ledger), (out / "audit.db").name))
PY

echo "DEMO_OK work=$WORK"
