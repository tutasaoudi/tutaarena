#!/usr/bin/env bash
# تشغيل/إدارة Google Remote Desktop على الـ VPS.
#
# ما يفعله:
#   - يفتح Chrome بوضع headed داخل جلسة سطح مكتب افتراضية (Xvfb داخلياً
#     عبر Chrome Remote Desktop)، مع تفعيل منفذ CDP (9222).
#   - المنفذ 9222 هو الذي يصل إليه browser-use عبر cdpUrl ليستخدم نفس
#     Chrome المتعرّف — تسجيل الدخول يتم مرة واحدة هنا، والوكيل يستخدمه.
#
# الاستخدام:
#   bash vps/remote-desktop.sh start     # تشغيل Remote Desktop + Chrome (CDP)
#   bash vps/remote-desktop.sh status    # التحقق من حالة الخدمات
#   bash vps/remote-desktop.sh stop     # إيقاف Chrome + Remote Desktop
#
# الخطوة الأولى (يدوياً): فعّل Remote Desktop عبر متصفحك:
#   1. افتح https://remotedesktop.google.com/headless في متصفحك وسَجّل دخول Google.
#   2. اضغط Begin -> Authorize، ستظهر لك command Debian Linux.
#   3. انسخها وأشغّلها هنا على الـ VPS (تحتاج code صالح لدقيقتين).
#   4. ضع PIN (6 أرقام). بعدها يظهر جهازك في "Remote Devices".
#   ثم استخدم هذا السكربت لفتح Chrome مع CDP.

set -e

ACTION="${1:-status}"

start_chrome() {
  echo "→ تشغيل Chrome بوضع headed مع CDP على 9222..."
  # نافذة Chrome مفتوحة داخل الجلسة الافتراضية (Chrome Remote Desktop يديرها)
  # --remote-debugging-port=9222 يسمح لـ browser-use بالاتصال عبر CDP
  # --user-data-dir يحافظ على cookies/session بين التشغيلات
  mkdir -p "$HOME/chrome-remote-profile"
  # تُشغّل Chrome في الخلفية داخل جلسة Remote Desktop (DISPLAY يأتي من CRD)
  nohup google-chrome \
    --user-data-dir="$HOME/chrome-remote-profile" \
    --no-first-run \
    --no-default-browser-check \
    --disable-dev-shm-usage \
    --remote-debugging-port=9222 \
    --remote-debugging-address=127.0.0.1 \
    --window-size=1920,1080 \
    > "$HOME/chrome-remote.log" 2>&1 &
  echo "  Chrome بر PID $! (سجل: ~/chrome-remote.log)"
  sleep 3
  # التحقق من CDP
  if curl -s http://127.0.0.1:9222/json/version >/dev/null 2>&1; then
    echo "✓ CDP مفعّل على http://127.0.0.1:9222"
    echo "  الوكيل يمكنه الاتصال بـ cdpUrl: http://127.0.0.1:9222"
  else
    echo "⚠️  CDP لم يرد بعد. تأكد أن Chrome شغّل، أو انتظر لحظات ثم شغّل: bash vps/remote-desktop.sh status"
  fi
}

case "$ACTION" in
  start)
    echo "═══════════════════════════════════════════════"
    echo "  تشغيل Chrome Remote Desktop + Chrome (CDP)"
    echo "═══════════════════════════════════════════════"
    # التأكد أن Chrome Remote Desktop service يشتغل
    if systemctl is-active --quiet "chrome-remote-desktop@$(whoami)"; then
      echo "✓ Chrome Remote Desktop يشتغل."
    else
      echo "⚠️  Chrome Remote Desktop غير مفعّل. فعّله أولاً:"
      echo "    افتح https://remotedesktop.google.com/headless في متصفحك،"
      echo "    اضغط Begin -> Authorize، وانسخ command Debian إلى الـ VPS."
      echo "    ثم أعد تشغيل: sudo systemctl restart chrome-remote-desktop@$(whoami)"
    fi
    # تشغيل Chrome مع CDP
    start_chrome
    ;;
  status)
    echo "═══════════════════════════════════════════════"
    echo "  حالة Chrome Remote Desktop + Chrome (CDP)"
    echo "═══════════════════════════════════════════════"
    echo "Chrome Remote Desktop:"
    systemctl is-active "chrome-remote-desktop@$(whoami)" 2>/dev/null \
      && echo "  ✓ يعمل" || echo "  ✗ غير مفعّل (فعّله عبر remotedesktop.google.com/headless)"
    echo "Chrome (CDP):"
    if curl -s http://127.0.0.1:9222/json/version >/dev/null 2>&1; then
      echo "  ✓ CDP مفعّل على http://127.0.0.1:9222"
    else
      echo "  ✗ CDP غير متاح (شغّل: bash vps/remote-desktop.sh start)"
    fi
    echo "النماذج (Ollama):"
    curl -s http://127.0.0.1:11434/api/tags 2>/dev/null \
      | python3 -c "import sys,json; d=json.load(sys.stdin); print('  ', [m['name'] for m in d.get('models',[])])" 2>/dev/null || echo "  (Ollama لا يرد)"
    ;;
  stop)
    echo "→ إيقاف Chrome (CDP)..."
    pkill -f "remote-debugging-port=9222" 2>/dev/null || true
    echo "→ إيقاف Chrome Remote Desktop..."
    sudo systemctl stop "chrome-remote-desktop@$(whoami)" 2>/dev/null || true
    echo "✓ تم الإيقاف."
    ;;
  *)
    echo "الاستخدام: bash vps/remote-desktop.sh {start|status|stop}"
    exit 1
    ;;
esac
