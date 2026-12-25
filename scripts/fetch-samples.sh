#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

OUT="${CF_SAMPLE_OUT:-tests/samples/synthetic}"
N="${CF_SAMPLE_N:-500}"
URLS="${CF_SAMPLE_URLS:-}"

python3 tests/samples/build_samples.py --out "$OUT" --n "$N" --urls "$URLS"
