#!/usr/bin/env bash
# تثبيت كل ما يلزم على الـ VPS (CPU فقط) لتشغيل browser-use مع qwen3-vl:4b.
# شغّله بصلاحيات sudo:  sudo bash vps/install.sh

set -e

echo "═══════════════════════════════════════════════"
echo "  تثبيت متجا browser-use + Ollama + qwen3-vl:4b"
echo "═══════════════════════════════════════════════"

# 0. تثبيت الحزم الأساسية — بما فيها zstd (تستخدمها tar/apt لفك ضغط الملفات)
#    عدم وجود zstd هو سبب شائع لفشل التثبيت، لذا نثبتها أولاً.
echo "[0/8] تثبيت الحزم الأساسية (zstd, ca-certificates, curl, ...)..."
sudo apt-get update
sudo apt-get install -y --no-install-recommends \
  zstd ca-certificates curl wget unzip tar gzip xz-utils \
  build-essential python3 python3-venv python3-pip

# 1. تحقق من Ollama
if ! command -v ollama >/dev/null 2>&1; then
  echo "[1/8] تثبيت Ollama..."
  curl -fsSL https://ollama.com/install.sh | sh
  # تأكد أن service بدأ
  sudo systemctl enable ollama 2>/dev/null || true
  sudo systemctl start ollama 2>/dev/null || true
else
  echo "[1/8] Ollama مثبّت بالفعل."
fi

# 2. تحميل النموذج (qwen3-vl:4b) — يحتاج اتصالاً بـ ollama.com/huggingface
echo "[2/8] تحميل النموذج qwen3-vl:4b..."
ollama pull qwen3-vl:4b

# 3. بيئة Python افتراضية للمكتبات
echo "[3/8] إعداد بيئة Python افتراضية..."
cd "$(dirname "$0")"
if [ ! -d "service/.venv" ]; then
  python3 -m venv service/.venv
fi
source service/.venv/bin/activate
pip install --upgrade pip
pip install -r service/requirements.txt

# 4. تثبيت متصفح Chromium لـ Playwright
echo "[4/8] تثبيت Chromium لـ Playwright..."
playwright install chromium
# تثبيت依赖 النظام اللازمة لـ Chromium
playwright install-deps chromium 2>/dev/null || \
  sudo apt-get update && sudo apt-get install -y $( \
    playwright install-deps --dry-run chromium 2>/dev/null | tr '\n' ' ' ) 2>/dev/null || true

# 5. تثبيت Google Chrome الحقيقي + Xvfb (للوضع headed وتسجيل دخول قوقل)
#    - Chrome الحقيقي: channel="chrome" في BrowserProfile (أكثر مقاومة للكشف من Chromium)
#    - Xvfb: شاشة افتراضية لتشغيل Chrome بوضع headed على الـ VPS بدون شاشة حقيقية
echo "[5/8] تثبيت Google Chrome + Xvfb (للوضع headed وتسجيل دخول قوقل)..."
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

# 6. تثبيت Google Remote Desktop + Xfce Desktop
#    - Chrome Remote Desktop: يفتح جلسة سطح مكتب افتراضية (Xvfb داخلياً) تتحكم بها
#      من متصفحك (remotedesktop.google.com). داخله تفتح Chrome وتسجل دخول قوقل.
#    - Xfce: بيئة سطح مكتب خفيفة (لا تدعم 3D، تناسب الـ VPS).
#    - XScreenSaver: يمنع قفل الشاشة (Light Locker لا يعمل مع Remote Desktop).
#    ملاحظة: هذه الخطوة تحتاج اتصالاً بـ dl.google.com، وتحتاج تدخلاً يدوياً لاحقاً
#    لاستكمال التفعيل (انظر README: زيارة remotedesktop.google.com/headless).
echo "[6/8] تثبيت Chrome Remote Desktop + Xfce Desktop..."
if ! command -v /opt/google/chrome-remote-desktop/start-host >/dev/null 2>&1; then
  # ⚠️ ملاحظة: على Debian Trixie+، chrome-remote-desktop يعتمد على policykit-1
  #    الذي أُهمل (استُبدل بـ polkitd)، لذا يفشل التثبيت. الحل:
  #    1. تثبيت الاعتمادات الأساسية المطلوبة مسبقاً.
  #    2. تثبيت policykit-1 إذا كان متاحاً (بعض الإصدارات تسمَح به).
  #    3. تثبيت الـ .deb مباشرة مع apt (يحل الاعتمادات) ثم --fix-broken.

  # 1. الاعتمادات الأساسية التي تحتاجها CRD على الـ VPS (بدون شاشة)
  echo "  → تثبيت اعتمادات CRD الأساسية (xvfb, xbase-clients, ...)..."
  sudo DEBIAN_FRONTEND=noninteractive apt-get install --assume-yes \
    xvfb xserver-xorg-video-dummy xbase-clients \
    python3-psutil libutempter0 python3-packaging \
    policykit-1 2>/dev/null || \
    sudo DEBIAN_FRONTEND=noninteractive apt-get install --assume-yes \
      xvfb xserver-xorg-video-dummy xbase-clients \
      python3-psutil libutempter0 python3-packaging

  # 2. تثبيت الـ .deb مباشرة (أكثر موثوقية من repo على Debian Trixie)
  echo "  → تحميل وتثبيت chrome-remote-desktop من الـ .deb..."
  wget -q -O /tmp/chrome-remote-desktop.deb \
    https://dl.google.com/linux/direct/chrome-remote-desktop_current_amd64.deb
  # apt install للـ .deb يحل الاعتمادات تلقائياً
  sudo apt-get install -y /tmp/chrome-remote-desktop.deb 2>/dev/null || \
    sudo DEBIAN_FRONTEND=noninteractive apt-get install --assume-yes /tmp/chrome-remote-desktop.deb
  # إصلاح أي اعتمادات متبقية (مثل policykit-1 المُهمل)
  sudo apt-get install -f -y 2>/dev/null || true
  rm -f /tmp/chrome-remote-desktop.deb

  # 3. التأكد أن المجموعة وُجدت (apt --fix-broken تُنشئها أحياناً)
  if ! getent group chrome-remote-desktop >/dev/null 2>&1; then
    sudo groupadd chrome-remote-desktop
  fi
  # إضافة المستخدم إلى مجموعة chrome-remote-desktop
  sudo usermod -a -G chrome-remote-desktop "$(whoami)"
else
  echo "  Chrome Remote Desktop مثبّت بالفعل."
fi
# Xfce + XScreenSaver + dbus (تحتاجها Remote Desktop لسطح مكتب افتراضي)
sudo DEBIAN_FRONTEND=noninteractive apt-get install --assume-yes \
  xfce4 desktop-base dbus-x11 xscreensaver
# تحديد Xfce كجلسة افتراضية لـ Remote Desktop
sudo bash -c 'echo "exec /etc/X11/Xsession /usr/bin/xfce4-session" > /etc/chrome-remote-desktop-session'
# تفعيل systemd user instance (تحتاجها CRD في وضع user mode)
sudo loginctl enable-linger "$(whoami)" 2>/dev/null || true

# 7. التحقق النهائي
echo "[7/8] التحقق النهائي..."
echo "→ تحقق من Ollama والنموذج:"
curl -s http://127.0.0.1:11434/api/tags | python3 -c "import sys,json; d=json.load(sys.stdin); print('النماذج المتاحة:', [m['name'] for m in d.get('models',[])])" 2>/dev/null || echo "(Ollama لا يرد بعد، انتظر لحظات)"

echo ""
echo "═══════════════════════════════════════════════"
echo "  اكتمل التثبيت. الخطوة التالية:"
echo "  شغّل:  bash vps/start.sh"
echo "  ثم فعّل Chrome Remote Desktop (انظر README)."
echo "═══════════════════════════════════════════════"
