#!/usr/bin/env bash
# تشغيل خدمة الـ VPS (FastAPI + browser-use) على الـ VPS.
# تفتح HTTP API على 0.0.0.0:8080 ليصل إليها بوابة Vercel عبر tunnel.

set -e

cd "$(dirname "$0")"

# تأكد أن Ollama يشتغل
if ! curl -s http://127.0.0.1:11434/api/tags >/dev/null 2>&1; then
  echo "→ Ollama لا يشتغل، بتشغيله..."
  sudo systemctl start ollama || (ollama serve &>/tmp/ollama.log &)
  sleep 3
fi

echo "→ تحقق من النموذج:"
curl -s http://127.0.0.1:11434/api/tags | python3 -c "import sys,json; d=json.load(sys.stdin); print('  ', [m['name'] for m in d.get('models',[])])" 2>/dev/null || true

echo "→ تشغيل خدمة الـ agent على 0.0.0.0:${PORT:-8080}..."
source service/.venv/bin/activate
export OLLAMA_BASE=http://127.0.0.1:11434
export AGENT_MODEL=qwen3-vl:4b
export PORT="${PORT:-8080}"

# ضبطات Ollama لتحسين أداء النموذج على CPU (4 أنوية):
# - OLLAMA_NUM_CTX: حجم السياق (أقل = أسرع، 4096 مناسب)
# - OLLAMA_TEMPERATURE: قرب من deterministic لإنتاج JSON صالح (0.1)
# هذه المتغيرات تؤثر على كيفية استدعاء النموذج عبر Ollama API.
export OLLAMA_NUM_CTX="${OLLAMA_NUM_CTX:-4096}"
export OLLAMA_TEMPERATURE="${OLLAMA_TEMPERATURE:-0.1}"

# تشغيل في الخلفية مع logging (استخدم start_process أو screen/tmux للاستمرارية)
exec uvicorn agent:app --host 0.0.0.0 --port "$PORT" --app-dir service
