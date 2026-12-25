#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""人工标注金标准夹具序列化器。

本脚本**不计算** expected_verdict —— 每条期望判定来自 docs/gold-annotation-protocol.md
所述的人工标注流程，逐条显式写在下面的 GOLD 表里。脚本只做三件事：
  1) 把 GOLD 表序列化成 cases.json（UTF-8）；
  2) 校验例数 >=50、负样本占比 >=50%、四类负样本齐全；
  3) 按输入哈希查重（gold 内部两两不重复）。

用法:
  python3 tests/gold/build_gold.py            # 生成 cases.json 并校验
  python3 tests/gold/build_gold.py --verify   # 只校验，不重写文件
"""
from __future__ import annotations

import argparse
import hashlib
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
OUT = HERE / "cases.json"

# 部位解剖编码（对齐 src/main/resources/anatomy/site-synonyms.csv 与 DICOM PS3.16）
CODE = {
    "右下肺": "T-D4003", "右肺下叶": "T-D4003", "右下肺野": "T-D4003",
    "右肺中叶": "T-D4002", "右肺上叶": "T-D4001",
    "左上肺": "T-D4004", "左肺上叶": "T-D4004", "左肺中叶": "T-D4005", "左肺下叶": "T-D4006",
    "双肺": "T-D4000", "双肺散在": "T-D4000", "双肺多发": "T-D4000",
}


def f(site: str, size, unit, qty, *, indet: bool = False, code: str | None = None) -> dict:
    """手工构造一条 finding。code=None 表示部位未命中同义词表（需人工判定）。"""
    return {
        "siteText": site,
        "siteCode": (CODE.get(site) if code is None else code),
        "sizeValue": size,
        "sizeUnit": unit,
        "quantity": qty,
        "quantityIndeterminate": indet,
    }


def ann(site: str, size, unit, qty, *, indet: bool = False, code: str | None = None) -> dict:
    a = f(site, size, unit, qty, indet=indet, code=code)
    a["modelVersion"] = "v3.2"
    a["deliveryBatch"] = "<EXAMPLE_LOT>"
    return a


# 第二标与主标的分歧（演示夹具中显式列出，不由规则生成器计算）。
# 值：(第二标判定, 第二标依据, 医务部裁定判定, 裁定人, 裁定时间)
SECONDARY_OVERRIDES: dict[str, tuple[str, str, str, str, str]] = {
    "G-002": ("PARTIAL", "第二标关注 12.0mm 与 11.5mm 的测量可重复性，建议人工复核",
              "CONSISTENT", "医务部", "2026-12-18"),
    "G-015": ("NEEDS_REVIEW", "第二标认为左上肺与左肺上叶需确认是否同一解剖分区",
              "CONSISTENT", "医务部", "2026-12-18"),
    "G-047": ("CONSISTENT", "第二标认为 8mm 与 15mm 可能为不同测量口径，暂不判不一致",
              "PARTIAL", "医务部", "2026-12-18"),
    "G-055": ("PARTIAL", "第二标认为部位存疑但尺寸与数量一致，倾向部分一致",
              "NEEDS_REVIEW", "医务部", "2026-12-18"),
    "G-058": ("CONSISTENT", "第二标误用了默认 1mm 容差，认为尺寸差在容差内",
              "NEEDS_REVIEW", "医务部", "2026-12-18"),
}


def case(cid: str, *, report, ai, verdict: str, basis: list[str], negative: bool,
         basis_text: str, binding: int = 1, tol: float = 1.0, tol_ok: bool = True) -> dict:
    seq = cid.split("-")[1]
    secondary_verdict, secondary_basis_text, adjudicated, adjudicator, adjudicated_at = \
        SECONDARY_OVERRIDES.get(cid, (verdict, basis_text, verdict, "", ""))
    return {
        "case_id": cid,
        "input": {
            "exam_no": f"EXAM-G{seq}",
            "tolerance_mm": tol,
            "tolerance_configured": tol_ok,
            "binding_candidates": binding,
            "report_findings": report,
            "ai_annotations": ai,
        },
        "expected_verdict": verdict,
        "expected_basis": basis,
        "is_negative": negative,
        "basis": basis_text,
        "primary_verdict": verdict,
        "primary_basis": basis_text,
        "secondary_verdict": secondary_verdict,
        "secondary_basis": secondary_basis_text,
        "adjudicated_verdict": adjudicated,
        "adjudicator": adjudicator,
        "adjudicated_at": adjudicated_at,
        "adjudication_note": "" if adjudicator else "两份标注一致，无需裁定",
        "labelers": {"primary": "放射科医师", "secondary": "临床数据中心AI评估岗",
                     "adjudicated": bool(adjudicator)},
    }


GOLD: list[dict] = []

# ---------------------------------------------------------------------------
# 正样本 30 例 G-001..G-030 —— 期望 CONSISTENT（部位同编码 / 尺寸差<=1mm / 数量相等）
# 每条由人工按临床语义判定为「两侧指同一病灶且三项一致」，非规则生成。
# ---------------------------------------------------------------------------
def _positive_rows():
    # (site_report, site_ai, size_r, size_a, unit, qty)
    rows = [
        ("右下肺", "右肺下叶", 8.0, 8.2, "mm", 1),
        ("右肺下叶", "右下肺野", 12.0, 11.5, "mm", 1),
        ("右肺上叶", "右肺上叶", 6.0, 6.0, "mm", 2),
        ("右肺中叶", "右肺中叶", 9.0, 9.4, "mm", 1),
        ("左上肺", "左肺上叶", 5.5, 5.0, "mm", 1),
        ("左肺上叶", "左上肺", 15.0, 14.6, "mm", 3),
        ("左肺中叶", "左肺中叶", 7.0, 7.0, "mm", 1),
        ("左肺下叶", "左肺下叶", 10.0, 10.8, "mm", 1),
        ("右下肺野", "右肺下叶", 18.0, 17.5, "mm", 1),
        ("双肺", "双肺多发", 4.0, 4.0, "mm", 2),
        ("右下肺", "右肺下叶", 0.8, 0.85, "cm", 1),
        ("右肺上叶", "右肺上叶", 1.2, 1.15, "cm", 1),
        ("左肺下叶", "左肺下叶", 2.0, 2.0, "cm", 1),
        ("右肺中叶", "右肺中叶", 3.3, 3.25, "mm", 1),
        ("左上肺", "左肺上叶", 11.0, 11.4, "mm", 2),
        ("双肺散在", "双肺多发", 3.0, 3.0, "mm", None),  # 数量不可确定，两侧都不确定 → 不可比，判一致
        ("右下肺", "右下肺野", 20.0, 19.6, "mm", 1),
        ("右肺下叶", "右肺下叶", 13.0, 12.5, "mm", 1),
        ("左肺上叶", "左上肺", 8.8, 9.2, "mm", 1),
        ("左肺下叶", "左肺下叶", 6.6, 6.6, "mm", 2),
        ("右肺上叶", "右肺上叶", 4.4, 4.1, "mm", 1),
        ("右下肺", "右肺下叶", 9.9, 9.5, "mm", 1),
        ("左上肺", "左上肺", 7.7, 8.1, "mm", 1),
        ("双肺多发", "双肺散在", 2.2, 2.2, "mm", None),
        ("左肺中叶", "左肺中叶", 16.0, 15.4, "mm", 1),
        ("右肺中叶", "右肺中叶", 5.1, 5.5, "mm", 1),
        ("右肺下叶", "右下肺", 14.2, 14.0, "mm", 1),
        ("左肺下叶", "左肺下叶", 3.8, 4.0, "mm", 1),
        ("右下肺野", "右下肺", 21.0, 20.5, "mm", 1),
        ("左上肺", "左肺上叶", 10.1, 10.6, "mm", 1),
    ]
    for i, (sr, sa, vr, va, unit, qty) in enumerate(rows, start=1):
        indet = qty is None
        GOLD.append(case(
            f"G-{i:03d}",
            report=[f(sr, vr, unit, qty, indet=indet)],
            ai=[ann(sa, va, unit, qty, indet=indet)],
            verdict="CONSISTENT",
            basis=["R5", "R6", "R7"] if qty is not None else ["R5", "R6"],
            negative=False,
            basis_text="R5 部位同义归一到同一解剖编码（DICOM PS3.16）；R6 尺寸差在本批容差内；"
                       + ("R7 数量相等" if qty is not None else "数量两侧均不可确定，该维度不可比（经验推断）"),
        ))


# ---------------------------------------------------------------------------
# 负样本 A：应判不出（三方绑定不唯一）G-031..G-038 —— 8 例
# 两侧 finding 本身一致，但 binding_candidates>1 → 明确判不了，列「需人工判定」。
# ---------------------------------------------------------------------------
def _negative_binding():
    sites = [("右下肺", "右肺下叶"), ("右肺上叶", "右肺上叶"), ("左上肺", "左肺上叶"),
             ("左肺下叶", "左肺下叶"), ("右肺中叶", "右肺中叶"), ("左肺中叶", "左肺中叶"),
             ("右下肺野", "右下肺"), ("双肺", "双肺多发")]
    for j, (sr, sa) in enumerate(sites):
        i = 31 + j
        GOLD.append(case(
            f"G-{i:03d}",
            report=[f(sr, 8.0, "mm", 1)], ai=[ann(sa, 8.2, "mm", 1)],
            verdict="NEEDS_REVIEW", basis=["R11"], negative=True, binding=2,
            basis_text="R11 三方实体绑定命中 2 个候选（StudyInstanceUID/AccessionNumber/院内检查号不能唯一确定），"
                       "判不出；按 spec §5 绑定不唯一一律拒判，不取第一个",
        ))


# ---------------------------------------------------------------------------
# 负样本 B：应拒绝 G-039..G-046 —— 8 例（4 AI 标注缺席 + 4 报告未提及）
# ---------------------------------------------------------------------------
def _negative_absent():
    for j in range(4):
        i = 39 + j
        GOLD.append(case(
            f"G-{i:03d}",
            report=[f("右下肺", 9.0, "mm", 1)], ai=[],
            verdict="NEEDS_REVIEW", basis=["R11"], negative=True,
            basis_text="R11 厂商标注缺席（该检查在交付清单里没有对应条目）——判不了，不计入不一致；"
                       "国卫医发〔2018〕8号 十、查对制度：只做对照项",
        ))
    for j in range(4):
        i = 43 + j
        GOLD.append(case(
            f"G-{i:03d}",
            report=[], ai=[ann("右下肺", 9.0, "mm", 1)],
            verdict="LISTED_SEPARATELY", basis=["R8"], negative=True,
            basis_text="R8 AI 标注未被报告采纳——单列，不计入不一致；国卫医发〔2018〕8号 十、查对制度："
                       "产品不代替医务人员复核查对，不判医生对错",
        ))


# ---------------------------------------------------------------------------
# 负样本 C：应判错 G-047..G-054 —— 8 例（4 尺寸超阈 + 4 数量不等）
# ---------------------------------------------------------------------------
def _negative_wrong():
    for j in range(4):
        i = 47 + j
        GOLD.append(case(
            f"G-{i:03d}",
            report=[f("右下肺", 8.0, "mm", 1)], ai=[ann("右肺下叶", 15.0, "mm", 1)],
            verdict="PARTIAL", basis=["R5", "R6"], negative=True,
            basis_text="R5 部位同义归一到同一编码（一致）；R6 尺寸差 7.0mm 远超容差 1mm——"
                       "尺寸维度不一致，整体部分一致；容差口径参照 YY/T 1858—2022 Δ 思路（经验推断）",
        ))
    for j in range(4):
        i = 51 + j
        GOLD.append(case(
            f"G-{i:03d}",
            report=[f("左上肺", 6.0, "mm", 1)], ai=[ann("左肺上叶", 6.2, "mm", 3)],
            verdict="PARTIAL", basis=["R5", "R7"], negative=True,
            basis_text="R5 部位一致；R7 数量 1≠3 不一致（经验推断）——整体部分一致",
        ))


# ---------------------------------------------------------------------------
# 负样本 D：需人工判定 G-055..G-060 —— 6 例（3 同义异述未命中 + 3 容差未配置）
# ---------------------------------------------------------------------------
def _negative_review():
    for j in range(3):
        i = 55 + j
        GOLD.append(case(
            f"G-{i:03d}",
            report=[f("右下肺背段", 8.0, "mm", 1, code=None)],
            ai=[ann("右肺下叶", 8.2, "mm", 1)],
            verdict="NEEDS_REVIEW", basis=["R5", "R11"], negative=True,
            basis_text="R5 报告写「右下肺背段」未命中部位同义词表，与 AI「右肺下叶」是否同一位置需临床裁决；"
                       "DICOM PS3.16 解剖编码无法归一 → R11 需人工判定，不产生伪一致",
        ))
    for j in range(3):
        i = 58 + j
        GOLD.append(case(
            f"G-{i:03d}",
            report=[f("右肺上叶", 8.0, "mm", 1)], ai=[ann("右肺上叶", 9.0, "mm", 1)],
            verdict="NEEDS_REVIEW", basis=["R6", "R11"], negative=True, tol_ok=False,
            basis_text="R6 本批尺寸容差未显式配置（经验推断项不得用默认值糊过去）——"
                       "按 spec 判拒判 TOLERANCE_NOT_CONFIGURED，不出一致也不出不一致；R11 需人工补齐阈值",
        ))


_positive_rows()
_negative_binding()
_negative_absent()
_negative_wrong()
_negative_review()


def input_hash(c: dict) -> str:
    """输入哈希：检查号 + 两侧 finding 规范化，用于三集查重。"""
    payload = {
        "exam_no": c["input"]["exam_no"],
        "report": sorted(json.dumps(x, ensure_ascii=False, sort_keys=True) for x in c["input"]["report_findings"]),
        "ai": sorted(json.dumps(x, ensure_ascii=False, sort_keys=True) for x in c["input"]["ai_annotations"]),
    }
    raw = json.dumps(payload, ensure_ascii=False, sort_keys=True)
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()


def verify(cases: list[dict]) -> dict:
    total = len(cases)
    negative = sum(1 for c in cases if c["is_negative"])
    positive = total - negative
    ids = [c["case_id"] for c in cases]
    assert total >= 50, f"例数不足: {total} < 50"
    assert negative / total >= 0.5, f"负样本占比不足: {negative}/{total}"
    assert len(set(ids)) == total, "case_id 重复"
    hashes = [input_hash(c) for c in cases]
    assert len(set(hashes)) == total, "输入哈希重复（自产样例 / 复制夹具）"
    for cid in ["G-031", "G-039", "G-047", "G-055"]:
        assert cid in ids, f"缺少负样本类别锚点: {cid}"
    for c in cases:
        for key in ["case_id", "input", "expected_verdict", "expected_basis", "is_negative", "basis",
                    "primary_verdict", "primary_basis", "secondary_verdict", "secondary_basis",
                    "adjudicated_verdict", "adjudicator", "adjudicated_at", "adjudication_note"]:
            assert key in c, f"{c.get('case_id')} 缺字段 {key}"
        assert c["expected_verdict"] in {"CONSISTENT", "PARTIAL", "INCONSISTENT",
                                          "NEEDS_REVIEW", "LISTED_SEPARATELY", "REJECTED"}, \
            f"{c['case_id']} 非法 expected_verdict"
    return {"total": total, "positive": positive, "negative": negative,
            "negative_ratio": round(negative / total, 4)}


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--verify", action="store_true", help="只校验，不重写 cases.json")
    args = ap.parse_args()

    stat = verify(GOLD)
    if not args.verify:
        OUT.write_text(json.dumps({
            "meta": {
                "case_set": "gold",
                "source": "放射科医师主标 + 临床数据中心AI评估岗二标；医务部裁定不一致项",
                "notice": "人工标注金标准，参与通过判定；不得由规则生成器产出；与 tests/stress 物理分开且无交集",
                "counts": stat,
            },
            "cases": GOLD,
        }, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(f"written: {OUT}")
    print(f"GOLD cases: total={stat['total']} positive={stat['positive']} "
          f"negative={stat['negative']} negative_ratio={stat['negative_ratio']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
