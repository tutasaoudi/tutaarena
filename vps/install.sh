#!/usr/bin/env bash
# تثبيت كل ما يلزم على الـ VPS (CPU فقط) لتشغيل browser-use مع qwen3-vl:4b.
# شغّله بصلاحيات sudo:  sudo bash vps/install.sh

set -e

echo "═══════════════════════════════════════════════"
echo "  تثبيت متجا browser-use + Ollama + qwen3-vl:4b"
echo "═══════════════════════════════════════════════"

# 0. تثبيت الحزم الأساسية — بما فيها zstd (تستخدمها tar/apt لفك ضغط الملفات)
#    عدم وجود zstd هو سبب شائع لفشل التثبيت، لذا نثبتها أولاً.
echo "[0/6] تثبيت الحزم الأساسية (zstd, ca-certificates, curl, ...)..."
sudo apt-get update
sudo apt-get install -y --no-install-recommends \
  zstd ca-certificates curl wget unzip tar gzip xz-utils \
  build-essential python3 python3-venv python3-pip

# 1. تحقق من Ollama
if ! command -v ollama >/dev/null 2>&1; then
  echo "[1/6] تثبيت Ollama..."
  curl -fsSL https://ollama.com/install.sh | sh
  # تأكد أن service بدأ
  sudo systemctl enable ollama 2>/dev/null || true
  sudo systemctl start ollama 2>/dev/null || true
else
  echo "[1/6] Ollama مثبّت بالفعل."
fi

# 2. تحميل النموذج (qwen3-vl:4b) — يحتاج اتصالاً بـ ollama.com/huggingface
echo "[2/6] تحميل النموذج qwen3-vl:4b..."
ollama pull qwen3-vl:4b

# 3. بيئة Python افتراضية للمكتبات
echo "[3/6] إعداد بيئة Python افتراضية..."
cd "$(dirname "$0")"
if [ ! -d "service/.venv" ]; then
  python3 -m venv service/.venv
fi
source service/.venv/bin/activate
pip install --upgrade pip
pip install -r service/requirements.txt

# 4. تثبيت متصفح Chromium لـ Playwright
echo "[4/7] تثبيت Chromium لـ Playwright..."
playwright install chromium
# تثبيت依赖 النظام اللازمة لـ Chromium
playwright install-deps chromium 2>/dev/null || \
  sudo apt-get update && sudo apt-get install -y $( \
    playwright install-deps --dry-run chromium 2>/dev/null | tr '\n' ' ' ) 2>/dev/null || true

# 5. تثبيت Google Chrome الحقيقي + Xvfb (للوضع headed وتسجيل دخول قوقل)
#    - Chrome الحقيقي: channel="chrome" في BrowserProfile (أكثر مقاومة للكشف من Chromium)
#    - Xvfb: شاشة افتراضية لتشغيل Chrome بوضع headed على الـ VPS بدون شاشة حقيقية
echo "[5/7] تثبيت Google Chrome + Xvfb (للوضع headed وتسجيل دخول قوقل)..."
if ! command -v google-chrome >/dev/null 2>&1 && ! command -v google-chrome-stable >/dev/null 2>&1; then
  # أضيف repo Google Chrome
  wget -q -O - https://dl.google.com/linux/linux_signing_key.pub | sudo gpg --dearmor -o /usr/share/keyrings/google-chrome.gpg
  echo "deb [arch=amd64 signed-by=/usr/share/keyrings/google-chrome.gpg] http://dl.google.com/linux/chrome/deb/ stable main" \
    | sudo tee /etc/apt/sources.list.d/google-chrome.list
  sudo apt-get update
  sudo apt-get install -y google-chrome-stable
else
  echo "  Google Chrome مثبّت بالفعل."
fi
# Xvfb: شاشة افتراضية لتشغيل headed
sudo apt-get install -y xvfb

# 6. التحقق النهائي
echo "[6/7] التحقق النهائي..."
echo "→ تحقق من Ollama والنموذج:"
curl -s http://127.0.0.1:11434/api/tags | python3 -c "import sys,json; d=json.load(sys.stdin); print('النماذج المتاحة:', [m['name'] for m in d.get('models',[])])" 2>/dev/null || echo "(Ollama لا يرد بعد، انتظر لحظات)"

echo ""
echo "═══════════════════════════════════════════════"
echo "  اكتمل التثبيت. الخطوة التالية:"
echo "  شغّل:  bash vps/start.sh"
echo "═══════════════════════════════════════════════"
