#!/usr/bin/env bash
# ماتلوق — إطار benchmarks (بدون اعتماديات خارجية).
# يقيس زمن تنفيذ الأمثلة عبر المفسّر (والـnative لاحقاً).
set -u
cd "$(dirname "$0")"
BIN="target/debug/mlc"
EXAMPLES="${1:-examples/*.mlog}"

if [ ! -x "$BIN" ]; then
  echo "building..." >&2
  cargo build --bin mlc >/dev/null 2>&1 || { echo "build failed" >&2; exit 1; }
fi

printf "%-40s %10s\n" "example" "ms"
for f in $EXAMPLES; do
  [ -f "$f" ] || continue
  start=$(date +%s%N)
  "$BIN" run "$f" >/dev/null 2>&1
  end=$(date +%s%N)
  ms=$(( (end - start) / 1000000 ))
  printf "%-40s %10s\n" "$(basename "$f")" "$ms"
done