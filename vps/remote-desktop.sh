#!/usr/bin/env bash
# تشغيل/إدارة Chromium مع CDP على الـ VPS.
#
# ما يفعله:
#   - يفتح Chromium (أو Chrome إذا توفر) بوضع headed داخل Xvfb افتراضية،
#     مع تفعيل منفذ CDP (9222).
#   - المنفذ 9222 هو الذي يصل إليه browser-use عبر cdpUrl ليستخدم نفس
#     المتصفح — تسجيل الدخول يتم مرة واحدة هنا (عبر الـ VNC أو أدوات
#     التحكم بالمتصفح)، والوكيل يستخدم الـ session.
#
# الاستخدام:
#   bash vps/remote-desktop.sh start     # تشغيل Xvfb + Chromium (CDP)
#   bash vps/remote-desktop.sh status    # التحقق من حالة الخدمات
#   bash vps/remote-desktop.sh stop     # إيقاف Chromium + Xvfb
#
# ملاحظة: لا يحتاج Chrome Remote Desktop. Chromium تحت Xvfb كافٍ لـ CDP.
# إذا أردت تسجيل دخول Google: افتح المتصفح عبر VNC أو استخدم أدوات
# التحكم، وسجّل الدخول مرة واحدة — الـ session يُحفظ في user-data-dir.

set -e

ACTION="${1:-status}"

# تحديد المتصفح: Chromium أولاً، ثم Chrome، ثم Chromium المترجم
find_browser() {
  if command -v chromium >/dev/null 2>&1; then
    echo "chromium"
  elif command -v chromium-browser >/dev/null 2>&1; then
    echo "chromium-browser"
  elif command -v google-chrome >/dev/null 2>&1; then
    echo "google-chrome"
  else
    echo ""
  fi
}

BROWSER="$(find_browser)"
XVFB_DISPLAY=":99"
XVFB_PIDFILE="$HOME/.xvfb-99.pid"
CHROME_PIDFILE="$HOME/.chrome-cdp.pid"
PROFILE_DIR="$HOME/chrome-cdp-profile"
CDP_LOG="$HOME/chrome-cdp.log"

ensure_xvfb() {
  # تشغيل Xvfb في الخلفية إذا لم يكن يعمل
  if [ -f "$XVFB_PIDFILE" ] && kill -0 "$(cat "$XVFB_PIDFILE")" 2>/dev/null; then
    return 0
  fi
  echo "→ تشغيل Xvfb على $XVFB_DISPLAY..."
  Xvfb "$XVFB_DISPLAY" -screen 0 1920x1080x24 > "$HOME/xvfb.log" 2>&1 &
  echo $! > "$XVFB_PIDFILE"
  sleep 1
  if ! kill -0 "$(cat "$XVFB_PIDFILE")" 2>/dev/null; then
    echo "  ⚠️  Xvfb لم يشتغل. تحقق من تثبيته: sudo apt install xvfb"
    return 1
  fi
  echo "  ✓ Xvfb يعمل على $XVFB_DISPLAY"
  return 0
}

start_browser() {
  if [ -z "$BROWSER" ]; then
    echo "  ⚠️  لا يوجد Chromium أو Chrome. ثبّت: sudo apt install chromium"
    return 1
  fi
  echo "→ تشغيل $BROWSER بوضع headed مع CDP على 9222 (عبر $XVFB_DISPLAY)..."
  mkdir -p "$PROFILE_DIR"
  DISPLAY="$XVFB_DISPLAY" nohup "$BROWSER" \
    --user-data-dir="$PROFILE_DIR" \
    --no-first-run \
    --no-default-browser-check \
    --no-sandbox \
    --disable-dev-shm-usage \
    --disable-gpu \
    --disable-setuid-sandbox \
    --disable-software-rasterizer \
    --remote-debugging-port=9222 \
    --remote-debugging-address=127.0.0.1 \
    --window-size=1920,1080 \
    > "$CDP_LOG" 2>&1 &
  echo $! > "$CHROME_PIDFILE"
  echo "  $BROWSER بر PID $! (سجل: $CDP_LOG)"
  # انتظار أطول لـ Chromium ليبدأ (قد يستغرق 5-8 ثوانٍ)
  for i in 1 2 3 4 5 6 7 8; do
    sleep 1
    if curl -s http://127.0.0.1:9222/json/version >/dev/null 2>&1; then
      break
    fi
  done
  # التحقق من CDP
  if curl -s http://127.0.0.1:9222/json/version >/dev/null 2>&1; then
    echo "✓ CDP مفعّل على http://127.0.0.1:9222"
    echo "  الوكيل يمكنه الاتصال بـ cdpUrl: http://127.0.0.1:9222"
  else
    echo "⚠️  CDP لم يرد. تحقق من السجل:"
    echo "  tail -30 $CDP_LOG"
    echo "  إذا كان Chromium ينهار، غالباً بسبب الـ sandbox (تم إضافة --no-sandbox) أو نقص libs."
  fi
}

# دالة مساعدة: إيقاف صامت
stop_quiet() {
  if [ -f "$CHROME_PIDFILE" ]; then
    kill "$(cat "$CHROME_PIDFILE")" 2>/dev/null || true
    rm -f "$CHROME_PIDFILE"
  fi
  pkill -f "remote-debugging-port=9222" 2>/dev/null || true
  if [ -f "$XVFB_PIDFILE" ]; then
    kill "$(cat "$XVFB_PIDFILE")" 2>/dev/null || true
    rm -f "$XVFB_PIDFILE"
  fi
}

case "$ACTION" in
  start)
    echo "═══════════════════════════════════════════════"
    echo "  تشغيل Xvfb + Chromium (CDP على 9222)"
    echo "═══════════════════════════════════════════════"
    # إيقاف أي تشغيل سابق
    stop_quiet
    ensure_xvfb
    start_browser
    echo ""
    echo "  الخطوة التالية: سجّل دخول Google في المتصفح (عبر VNC أو أدوات التحكم)."
    echo "  بعد التسجيل، استخدم cdpUrl: http://127.0.0.1:9222 في مهام الوكيل."
    ;;
  status)
    echo "═══════════════════════════════════════════════"
    echo "  حالة Xvfb + Chromium (CDP)"
    echo "═══════════════════════════════════════════════"
    echo "Xvfb:"
    if [ -f "$XVFB_PIDFILE" ] && kill -0 "$(cat "$XVFB_PIDFILE")" 2>/dev/null; then
      echo "  ✓ يعمل على $XVFB_DISPLAY"
    else
      echo "  ✗ غير مفعّل"
    fi
    echo "المتصفح:"
    if [ -z "$BROWSER" ]; then
      echo "  ✗ لا يوجد Chromium/Chrome (ثبّت: sudo apt install chromium)"
    else
      echo "  المسار: $BROWSER"
    fi
    echo "CDP:"
    if curl -s http://127.0.0.1:9222/json/version >/dev/null 2>&1; then
      echo "  ✓ مفعّل على http://127.0.0.1:9222"
    else
      echo "  ✗ غير متاح (شغّل: bash vps/remote-desktop.sh start)"
    fi
    echo "النماذج (Ollama):"
    curl -s http://127.0.0.1:11434/api/tags 2>/dev/null \
      | python3 -c "import sys,json; d=json.load(sys.stdin); print('  ', [m['name'] for m in d.get('models',[])])" 2>/dev/null || echo "  (Ollama لا يرد)"
    ;;
  stop)
    stop_quiet
    echo "✓ تم الإيقاف."
    ;;
  *)
    echo "الاستخدام: bash vps/remote-desktop.sh {start|status|stop}"
    exit 1
    ;;
esac
