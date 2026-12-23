#!/usr/bin/env bash
# إعطاء الـ VPS رابطاً عاماً (https) ليصل إليه بوابة Vercel.
# اختر واحدة من الطرق الثلاث. شغّلها بعد start.sh.

PORT="${PORT:-8080}"

echo "اختر طريقة لإنشاء الـ tunnel:"
echo "  1) ngrok        (أسهل، يعطيك رابط https مؤقت)"
echo "  2) Cloudflare   (مجاني، سريع، رابط ثابت)"
echo "  3) Tailscale    (تشفير، لا يحتاج فتح حواجز جدار الحماية)"
read -rp "الرقم (1/2/3): " choice

case "$choice" in
  1)
    if ! command -v ngrok >/dev/null 2>&1; then
      echo "تثبيت ngrok..."
      # التنصيب من المصدر الرسمي (equinox) — الإصدار الثابت v3 للـ amd64
      if ! curl -fsSL https://bin.equinox.io/c/bUjNxVqrGk/ngrok-v3-stable-linux-amd64.zip -o /tmp/ngrok.zip; then
        echo "  ⚠️ تعذر تحميل ngrok من equinox. جرّب الرابط البديل..."
        curl -fsSL https://bin.equinox.io/c/4Vm5z3LQ5N/ngrok-v3-stable-linux-amd64.zip -o /tmp/ngrok.zip
      fi
      if ! command -v unzip >/dev/null 2>&1; then
        sudo apt-get install --assume-yes unzip
      fi
      unzip -o /tmp/ngrok.zip -d /usr/local/bin >/dev/null
      chmod +x /usr/local/bin/ngrok
      rm -f /tmp/ngrok.zip
      echo "  ✓ ngrok مثبّت."
    fi
    # التحقق من authtoken
    if ! ngrok config get-authtoken >/dev/null 2>&1; then
      echo ""
      echo "  ⚠️ تحتاج authtoken ngrok. للحصول عليه:"
      echo "     1. سجّل دخول https://dashboard.ngrok.com"
      echo "     2. افتح: Setup → Your Authtoken"
      echo "     3. انسخ القيمة وادخلها هنا:"
      tok=$(read -rp "أدخل authtoken ngrok: " tok)
      ngrok config add-authtoken "$tok"
      echo "  ✓ authtoken مُخزّن."
    fi
    echo "→ تشغيل ngrok على المنفذ ${PORT}..."
    echo "  سيُعطيك رابط https مؤقت. احفظه لـ VPS_SERVICE_URL في Vercel."
    exec ngrok http ${PORT} --log=stdout
    ;;
  2)
    if ! command -v cloudflared >/dev/null 2>&1; then
      echo "تثبيت cloudflared..."
      curl -L https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-amd64 \
        -o /usr/local/bin/cloudflared && chmod +x /usr/local/bin/cloudflared
    fi
    echo "→ تشغيل Cloudflare Quick Tunnel..."
    exec cloudflared tunnel --url http://localhost:${PORT}
    ;;
  3)
    if ! command -v tailscale >/dev/null 2>&1; then
      echo "تثبيت Tailscale..."
      curl -fsSL https://tailscale.com/install.sh | sh
      sudo tailscale up
    fi
    IP=$(tailscale ip -4)
    echo "→ الـ VPS متاح عبر: http://${IP}:${PORT}"
    echo "  أضف هذا في Vercel env: VPS_SERVICE_URL=http://${IP}:${PORT}"
    echo "  (إذا أردت https، استخدم cloudflared أو ngrok بدلاً من ذلك)"
    ;;
  *)
    echo "اختيار غير صحيح."
    exit 1
    ;;
esac
