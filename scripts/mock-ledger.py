#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""本地台账替身（仅用于 demo.sh 端到端验证，不是产品代码）。

严格遵守写回协议：POST /api/v1/model-evaluations、Bearer 凭据、12 个约定字段、
2xx 必须返回 receipt_no；同 idempotency_key 重放返回既有回执号（409/幂等）。
仅绑定 127.0.0.1，凭据从环境变量读取，不落盘。
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

FIELDS = (
    "batch_id", "model_name", "model_version", "exam_no", "verdict",
    "basis_text", "consistency_rate", "numerator", "denominator",
    "reviewed_by", "reviewed_at", "idempotency_key",
)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, required=True)
    ap.add_argument("--out", required=True, help="落盘接收记录的目录")
    args = ap.parse_args()

    out_dir = Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)
    records_path = out_dir / "ledger.jsonl"
    expected_token = os.environ.get("CF_MODEL_EVAL_TOKEN", "")
    if not expected_token:
        print("MOCK_LEDGER_ERROR missing CF_MODEL_EVAL_TOKEN", flush=True)
        return 2
    lock = threading.Lock()
    seen: dict[str, str] = {}

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, fmt, *a):
            return

        def do_POST(self):
            if self.path != "/api/v1/model-evaluations":
                self._json(404, {"error": "NOT_FOUND"})
                return
            auth = self.headers.get("Authorization", "")
            if auth != "Bearer " + expected_token:
                self._json(401, {"error": "WRITEBACK_UNAUTHORIZED"})
                return
            try:
                length = int(self.headers.get("Content-Length", "0"))
                body = json.loads(self.rfile.read(length).decode("utf-8"))
            except Exception:
                self._json(400, {"error": "WRITEBACK_BAD_REQUEST"})
                return
            missing = [f for f in FIELDS if f not in body or body[f] is None]
            if missing:
                self._json(400, {"error": "WRITEBACK_BAD_REQUEST", "missing": missing})
                return
            key = str(body["idempotency_key"])
            with lock:
                if key in seen:
                    self._json(409, {"error": "WRITEBACK_IDEMPOTENT_CONFLICT",
                                     "receipt_no": seen[key]})
                    return
                receipt = "RC-LEDGER-%04d" % (len(seen) + 1)
                seen[key] = receipt
                with records_path.open("a", encoding="utf-8") as fh:
                    fh.write(json.dumps({"receipt_no": receipt, **body},
                                        ensure_ascii=False, sort_keys=True) + "\n")
            self._json(200, {"receipt_no": receipt, "status": "ACCEPTED"})

        def do_GET(self):
            if self.path == "/health":
                self._json(200, {"status": "UP", "received": len(seen)})
                return
            self._json(404, {"error": "NOT_FOUND"})

        def _json(self, status: int, payload: dict):
            raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)

    server = ThreadingHTTPServer(("127.0.0.1", args.port), Handler)
    print(f"MOCK_LEDGER_UP url=http://127.0.0.1:{args.port} file={records_path}", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
