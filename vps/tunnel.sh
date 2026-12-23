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
      curl -fsSL https://bin.equinox.io/c/bUjNxVqrGk/ngrok-v3-stable-linux-amd64.zip -o /tmp/ngrok.zip
      unzip -o /tmp/ngrok.zip -d /usr/local/bin >/dev/null
      ngrok authtoken $(read -rp "أدخل authtoken ngrok: " tok)
    fi
    echo "→ تشغيل ngrok على المنفذ ${PORT}..."
    exec ngrok http ${PORT}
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
