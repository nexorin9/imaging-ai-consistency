#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""压力集生成器（tests/stress/，与 tests/gold/ 物理隔离）。

文件头标注：本压力集不参与通过判定，只做鲁棒性与性能验证。
固定随机种子，无患者明细；含空集合 / 超长文本 / 缺列 / 脏行 / 极端尺寸五类边界。

用法：
  python3 tests/stress/build_stress.py --n 600
  python3 tests/stress/build_stress.py --verify
"""
from __future__ import annotations

import argparse
import hashlib
import json
import random
from pathlib import Path

HERE = Path(__file__).resolve().parent
OUT = HERE / "cases.ndjson"
GOLD = HERE.parent / "gold" / "cases.json"
SEED = 20261219
NOTICE = "本压力集不参与通过判定，只做鲁棒性与性能验证，禁止据此声称准确率"
EDGE_KINDS = ("空集合", "超长文本", "缺列", "脏行", "极端尺寸")

PAIRS = [
    ("右下肺", "右肺下叶", "T-D4003"),
    ("右肺上叶", "右上肺", "T-D4001"),
    ("左上肺", "左肺上叶", "T-D4004"),
    ("左下肺", "左肺下叶", "T-D4006"),
    ("右肺中叶", "右肺中叶", "T-D4002"),
]


def f(site, code, size, qty=1):
    return {
        "siteText": site,
        "siteCode": code,
        "sizeValue": size,
        "sizeUnit": "mm",
        "quantity": qty,
        "quantityIndeterminate": False,
    }


def ann(site, code, size, qty=1):
    a = f(site, code, size, qty)
    a["modelVersion"] = "v-stress"
    a["deliveryBatch"] = "STRESS-LOT"
    return a


def input_hash(c: dict) -> str:
    payload = {
        "exam_no": c["input"]["exam_no"],
        "report": sorted(json.dumps(x, ensure_ascii=False, sort_keys=True)
                         for x in c["input"]["report_findings"]),
        "ai": sorted(json.dumps(x, ensure_ascii=False, sort_keys=True)
                     for x in c["input"]["ai_annotations"]),
    }
    return hashlib.sha256(json.dumps(payload, ensure_ascii=False, sort_keys=True)
                          .encode("utf-8")).hexdigest()


def case_of(case_id: str, exam: str, rpt: list, ai: list,
            verdict: str, edge_kind: str = "") -> dict:
    return {
        "case_id": case_id,
        "edge_kind": edge_kind,
        "not_for_pass_decision": True,
        "input": {
            "exam_no": exam,
            "tolerance_mm": 1.0,
            "tolerance_configured": True,
            "binding_candidates": 1,
            "report_findings": rpt,
            "ai_annotations": ai,
        },
        "expected_verdict": verdict,
        "expected_basis": ["R5", "R6", "R7"],
        "is_negative": verdict != "CONSISTENT",
        "basis": NOTICE,
        "primary_verdict": verdict,
        "primary_basis": "合成主标",
        "secondary_verdict": verdict,
        "secondary_basis": "合成二标",
        "adjudicated_verdict": verdict,
        "adjudicator": "",
        "adjudicated_at": "",
        "adjudication_note": "",
        "labelers": {"primary": "合成主标", "secondary": "合成二标", "adjudicated": False},
    }


def generate(n: int) -> list[dict]:
    rng = random.Random(SEED)
    cases = []
    for i in range(1, n + 1):
        exam = f"EXAM-S{i:04d}"
        kind = i % 10
        rpt, ai, verdict = [], [], "CONSISTENT"
        site_r, site_a, code = PAIRS[i % len(PAIRS)]
        base = round(rng.uniform(4.0, 20.0), 1)
        if kind < 7:
            rpt = [f(site_r, code, base)]
            ai = [ann(site_a, code, round(base + rng.uniform(-0.8, 0.8), 1))]
        elif kind < 9:
            verdict = "PARTIAL"
            rpt = [f(site_r, code, base)]
            ai = [ann(site_a, code, round(base + rng.uniform(3.0, 8.0), 1))]
        else:
            verdict = "NEEDS_REVIEW"
            rpt = [f("右下肺背段", None, base)]
            ai = [ann(site_a, code, base)]
        cases.append(case_of(f"S-{i:04d}", exam, rpt, ai, verdict))

    # 五类边界压力：每类 10 例，合计 50 例；只测鲁棒性与性能，不参与通过判定。
    for idx, edge in enumerate(EDGE_KINDS, start=1):
        for j in range(1, 11):
            seq = n + (idx - 1) * 10 + j
            exam = f"EXAM-E{seq:04d}"
            site_r, site_a, code = PAIRS[seq % len(PAIRS)]
            base = round(rng.uniform(4.0, 20.0), 1)
            if edge == "空集合":
                rpt, ai, verdict = [], [], "NEEDS_REVIEW"
            elif edge == "超长文本":
                long_text = ("右上肺随访复查描述" * 60) + f"-{seq}"
                rpt = [f(long_text, code, base)]
                ai = [ann(site_a, code, base)]
                verdict = "NEEDS_REVIEW"
            elif edge == "缺列":
                rpt = [{"siteText": site_r, "siteCode": code, "sizeValue": base}]
                ai = [{"siteText": site_a, "siteCode": code, "sizeValue": base,
                       "modelVersion": "v-stress", "deliveryBatch": "STRESS-LOT"}]
                verdict = "NEEDS_REVIEW"
            elif edge == "脏行":
                # 交付清单中的脏行在解析层被拒，结构化输入保持严格 JSON 类型，
                # 原始脏文本存 dirty_raw，供适配层脏行处理压测。
                bad = ["abc", "", "-3", "12mm", "未见数字"][j % 5]
                rpt = [f(site_r, code, base)]
                ai = [ann(site_a, code, None)]
                verdict = "NEEDS_REVIEW"
            else:  # 极端尺寸
                extreme = [0.0, 999999.0, 123456.5, -1.0, 0.25][j % 5]
                rpt = [f(site_r, code, base)]
                ai = [ann(site_a, code, extreme)]
                verdict = "INCONSISTENT"
            c = case_of(f"E-{seq:04d}", exam, rpt, ai, verdict, edge)
            if edge == "脏行":
                c["dirty_raw"] = f"{exam},{site_a},{bad},1,v-stress,STRESS-LOT"
            cases.append(c)
    return cases


def load(path: Path) -> list[dict]:
    lines = [l for l in path.read_text(encoding="utf-8").splitlines() if l.strip()]
    assert lines and json.loads(lines[0]).get("not_for_pass_decision") is True, \
        "压力集文件头必须标注不参与通过判定"
    return [json.loads(l) for l in lines[1:]]


def verify(cases: list[dict]) -> None:
    assert len(cases) >= 300, f"压力集例数不足: {len(cases)}"
    ids = [c["case_id"] for c in cases]
    assert len(set(ids)) == len(ids), "压力集 case_id 重复"
    hashes = [input_hash(c) for c in cases]
    assert len(set(hashes)) == len(hashes), "压力集输入哈希重复"
    assert all(c.get("not_for_pass_decision") is True for c in cases), "每条须标注不参与通过判定"
    edges = {c.get("edge_kind") for c in cases if c.get("edge_kind")}
    assert set(EDGE_KINDS).issubset(edges), f"边界类缺失: {set(EDGE_KINDS) - edges}"
    assert sum(1 for c in cases if c.get("dirty_raw")) == 10, "脏行样例应有 10 条"
    if GOLD.exists():
        gold_hashes = {input_hash(c) for c in json.loads(GOLD.read_text(encoding="utf-8"))["cases"]}
        assert not (set(hashes) & gold_hashes), "压力集与金标准存在交集，违反三集隔离"


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--n", type=int, default=600)
    ap.add_argument("--verify", action="store_true", help="只校验现有文件，不重写")
    args = ap.parse_args()

    if args.verify:
        cases = load(OUT)
    else:
        cases = generate(args.n)
        header = {
            "_meta": True,
            "notice": NOTICE,
            "seed": SEED,
            "not_for_pass_decision": True,
            "edge_kinds": list(EDGE_KINDS),
        }
        OUT.write_text("\n".join([json.dumps(header, ensure_ascii=False, sort_keys=True)]
                                 + [json.dumps(c, ensure_ascii=False, sort_keys=True) for c in cases])
                       + "\n", encoding="utf-8")
    verify(cases)
    print(f"STRESS cases={len(cases)} seed={SEED} gold_overlap=0 edges={','.join(EDGE_KINDS)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
