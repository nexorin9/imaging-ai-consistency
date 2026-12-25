#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""脚本化样例获取器：先试公开 URL，失败即降级到本地合成器。

固定种子、无时间戳、无患者明细；两次同参数运行结果逐字节一致。
输出：DICOM JSON NDJSON / SR NDJSON / 报告 findings JSONL / GB18030 AI 标注 CSV / manifest.json。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
import urllib.request
from pathlib import Path

SEED = 20261219
DIRTY_FORMS = ["GB18030", "缺列", "多表头", "空行", "同一检查多行", "超长文本"]
SITES = [("右下肺", "T-D4003"), ("右肺下叶", "T-D4003"), ("右肺上叶", "T-D4001"),
         ("左上肺", "T-D4004"), ("左肺下叶", "T-D4006")]


def try_public(urls: list[str], timeout: float) -> tuple[bool, str]:
    for url in urls:
        if not url.strip():
            continue
        try:
            with urllib.request.urlopen(url.strip(), timeout=timeout) as resp:
                payload = resp.read(4096)
            if payload and (payload[:1] in (b"{", b"[", b"P") or b"StudyInstanceUID" in payload):
                return True, url.strip()
        except Exception:
            continue
    return False, ""


def build(out: Path, n: int, source: str) -> dict:
    out.mkdir(parents=True, exist_ok=True)
    dicom = out / "dicom-json.ndjson"
    sr = out / "sr.ndjson"
    report = out / "report-findings.jsonl"
    ai = out / "vendor-ai-annotations-GB18030.csv"

    dicom_rows, sr_rows, report_rows, ai_rows = [], [], [], []
    for i in range(1, n + 1):
        exam = f"EXAM-S{i:04d}"
        study_uid = f"2.25.1000.{i}"
        accession = f"ACC-S{i:04d}"
        site, code = SITES[i % len(SITES)]
        size = round(4.0 + (i % 17) * 0.5, 1)
        qty = 1 + (i % 3)
        dicom_rows.append(json.dumps({
            "StudyInstanceUID": study_uid, "AccessionNumber": accession,
            "StudyID": exam, "Modality": "CT", "StudyDate": "20260101",
            "SourceBatch": "SYNTHETIC-PLACEHOLDER", "PatientName": "", "PatientID": ""
        }, ensure_ascii=False, sort_keys=True))
        sr_rows.append(json.dumps({
            "studyUid": study_uid,
            "content": [{"concept": "373098009", "text": site},
                        {"concept": "363673000", "value": size, "unit": "mm"}]
        }, ensure_ascii=False, sort_keys=True))
        report_rows.append(json.dumps({
            "examNo": exam, "siteText": site, "siteCode": code,
            "sizeValue": size, "sizeUnit": "mm", "quantity": qty,
            "source": "synthetic-report", "line": i
        }, ensure_ascii=False, sort_keys=True))
        ai_rows.append([exam, site, f"{size}mm", str(qty), "v-synth", "LOT-SYNTH", f"{site}结节"])

    # 同一检查多行：EXAM-S0001 再补两行不同部位。
    for extra in range(2):
        site, code = SITES[(extra + 1) % len(SITES)]
        report_rows.append(json.dumps({
            "examNo": "EXAM-S0001", "siteText": site, "siteCode": code,
            "sizeValue": 6.0 + extra, "sizeUnit": "mm", "quantity": 1,
            "source": "synthetic-report", "line": n + extra + 1
        }, ensure_ascii=False, sort_keys=True))
        ai_rows.append(["EXAM-S0001", site, f"{6.0 + extra}mm", "1", "v-synth", "LOT-SYNTH", f"同检查第{extra + 2}行"])

    dicom.write_text("\n".join(dicom_rows) + "\n", encoding="utf-8")
    sr.write_text("\n".join(sr_rows) + "\n", encoding="utf-8")
    report.write_text("\n".join(report_rows) + "\n", encoding="utf-8")

    # 多表头：前置说明行 + 重复表头；空行；缺列；超长文本。
    lines = [
        "# 厂商标注交付清单（占位标识，无患者明细）",
        "检查号,部位,大小,数量,模型版本,交付批次,原文",
        "检查号,部位,大小,数量,模型版本,交付批次,原文",
        "",
    ]
    for row in ai_rows:
        lines.append(",".join(row))
    lines.insert(6, "EXAM-S0002,右下肺,8mm")  # 缺列
    lines.insert(7, "EXAM-S0003,右下肺,9mm,1,v-synth,LOT-SYNTH," + "超长随访描述" * 200)  # 超长文本
    with ai.open("w", encoding="gb18030", newline="") as fh:
        fh.write("\r\n".join(lines) + "\r\n")

    files = [dicom, sr, report, ai]
    digest = hashlib.sha256()
    for path in sorted(files, key=lambda p: p.name):
        digest.update(path.name.encode("utf-8"))
        digest.update(path.read_bytes())
    return {
        "source": source,
        "seed": SEED,
        "cases": n,
        "dirty_forms": DIRTY_FORMS,
        "files": [p.name for p in sorted(files, key=lambda p: p.name)],
        "payload_sha256": digest.hexdigest(),
        "notice": "脚本化合成样例，仅用于适配层单测，不参与通过判定；无患者明细",
    }


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True)
    ap.add_argument("--n", type=int, default=500)
    ap.add_argument("--urls", default="")
    ap.add_argument("--timeout", type=float, default=2.0)
    args = ap.parse_args()

    urls = [u for u in args.urls.split(",") if u.strip()]
    ok, used = try_public(urls, args.timeout)
    source = f"public:{used}" if ok else "local-synthetic"
    if not ok:
        print(f"SAMPLE_FALLBACK reason=network_unavailable urls={len(urls)}")
    manifest = build(Path(args.out), args.n, source)
    (Path(args.out) / "manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"SAMPLE_SOURCE={source}")
    print(f"SAMPLE_CASES={manifest['cases']}")
    print(f"SAMPLE_HASH={manifest['payload_sha256']}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
