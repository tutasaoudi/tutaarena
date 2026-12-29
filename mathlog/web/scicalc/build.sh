#!/usr/bin/env bash
# Build the Mathlog scientific calculator web page.
#
#   examples/scicalc.mlog  --(mlc check / run)-->  sanity
#   examples/scicalc.mlog  --(mljs build)------->  web/scicalc/dist/app.js
#   web/scicalc/index.html --(copy)------------->  web/scicalc/dist/index.html
#
# Used locally and as the Vercel build command (see vercel.json).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"
export PATH="$HOME/.cargo/bin:$PATH"

OUT="web/scicalc/dist"
rm -rf "$OUT"
mkdir -p "$OUT"

echo "== mlc check examples/scicalc.mlog"
cargo run --quiet --release --bin mlc -- check examples/scicalc.mlog

echo "== interpreter demo (examples/scicalc.mlog main)"
cargo run --quiet --release --bin mlc -- run examples/scicalc.mlog

echo "== mljs build -> $OUT/app.js"
cargo run --quiet --release --bin mljs -- build examples/scicalc.mlog -o "$OUT"

# mljs writes a generic index.html; replace it with the calculator UI
cp web/scicalc/index.html "$OUT/index.html"

# the generated JS must contain the engine entry points
for fn in calc calc_check env_set stmt_is_assign; do
  grep -q "function $fn(" "$OUT/app.js" || { echo "missing $fn in app.js"; exit 1; }
done

if command -v node >/dev/null 2>&1; then
  echo "== node smoke test"
  node web/scicalc/smoke.js "$OUT/app.js"
fi

echo "== done: $OUT"
