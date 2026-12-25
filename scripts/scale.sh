#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

python3 tests/stress/build_stress.py --n 600
mvn -q -DskipTests package
java -jar target/imaging-ai-consistency.jar scale --n 600 --small-n 300 --chunk 50
