# tutaarena · Browser-Use Gateway

نظام متجاهر (multi-agent) لتشغيل **متصفح آلي يفكّر ويفهم** عبر نموذج محلي
**`qwen3-vl:4b`**، مع بوابة **Vercel** تمرّر الطلبات إلى الـ VPS.

## الهيكل

```
العميل ──▶ Vercel (Next.js API) ──▶ Tunnel (ngrok/Cloudflare/Tailscale) ──▶ VPS
                                                                               ├── Ollama + qwen3-vl:4b
                                                                               └── FastAPI + browser-use
```

- **Vercel** (`app/api/run`): بوابة تتلقى المهمة، تتحقق من مفتاح API (اختياري)، وتمرّرها للـ VPS.
- **الـ VPS** (`vps/`): يخدم `/run` عبر FastAPI، ويشغل `browser-use` مع النموذج المحلي عبر Ollama.
- **الـ tunnel**: يربط Vercel بالـ VPS (لأن Vercel لا يرى `localhost` الـ VPS).

## متطلبات الـ VPS

- **CPU فقط** (لا GPU) — النموذج يُشغّل على CPU.
- **RAM 8GB**، 4 أنوية+، **20GB تخزين**.
- صلاحيات `sudo`.
- اتصال بـ `ollama.com` و`huggingface.co` لتحميل النموذج.

> ⚠️ **الواقع على CPU**: مهمة المتصفح قد تستغرق **دقائق**. ابدأ بـ `maxSteps` صغير (5–10)
> وتبسيط المهمة. المهام الطويلة أو المتعددة قد تتجاوز مدة Vercel (89s على الخطة المجانية).

## 1. إعداد الـ VPS

> **إذا واجهت خطأ بخصوص `zstd`**: حزمة `zstd` غير مثبّتة، وتستخدمها `tar`/`apt`
> لفك ضغط الملفات. السكربت `install.sh` يثبتها تلقائياً أولاً. إذا أردت تثبيتها
> يدوياً: `sudo apt-get update && sudo apt-get install -y zstd`

```bash
# التثبيت (Ollama + النموذج + browser-use + Chromium + Chrome Remote Desktop)
sudo bash vps/install.sh

# التشغيل (FastAPI على 0.0.0.0:8080)
bash vps/start.sh

# الـ tunnel (ليصل Vercel بـ VPS)
bash vps/tunnel.sh
```

التحقق من أن الخدمة تعمل:
```bash
curl http://127.0.0.1:8080/health
# يعيد: {"ollama":"ok","model":"qwen3-vl:4b","model_loaded":true, ...}
```

## 1.5 تفعيل Google Remote Desktop (لتسجيل دخول قوقل)

`headless` لا يدعم تسجيل دخول قوقل (يُظهر CAPTCHA أو "not secure").
الحل: **Google Remote Desktop** يفتح Chrome حقيقي في جلسة سطح مكتب افتراضية،
وتسجل الدخول من متصفحك. الوكيل يتصل بهذا Chrome عبر **CDP** (منفذ 9222)
ويستخدم نفس الـ session.

**الخطوات:**

1. **فعّل Remote Desktop من متصفحك** (مرة واحدة):
   - افتح `https://remotedesktop.google.com/headless` وسَجّل دخول Google.
   - اضغط **Begin** → **Authorize**.
   - سيظهر لك command Debian Linux (يحتوي code صالح لدقيقتين).
   - انسخها وأشغّلها على الـ VPS:
     ```bash
     DISPLAY= /opt/google/chrome-remote-desktop/start-host \
       --code="4/xxxxxxxxxxxxxxxxxxxxxxxx" \
       --redirect-url="https://remotedesktop.google.com/_/oauthredirect" \
       --name=$(hostname)
     ```
   - ضع PIN (6 أرقام).

2. **افتح Chrome مع CDP على الـ VPS** (اللوكيل يصل إليه):
   ```bash
   bash vps/remote-desktop.sh start
   ```
   هذا يفتح Chrome حقيقي بوضع headed مع منفذ CDP `9222`.

3. **سجّل الدخول في الـ Remote Desktop**: افتح `https://remotedesktop.google.com/access`
   من متصفحك، اختر جهازك، وأدخل الـ PIN. سجّل دخول قوقل داخل Chrome المفتوح.

4. **تحقق من حالة الخدمات**:
   ```bash
   bash vps/remote-desktop.sh status
   ```

5. **استخدم الـ CDP في طلبات الـ API** (الوكيل يستخدم Chrome المتعرّف):
   ```bash
   curl -X POST http://VPS:8080/run -H "Content-Type: application/json" \
     -d '{"task":"افتح gmail واعرض الرسائل","maxSteps":10,"cdpUrl":"http://127.0.0.1:9222"}'
   ```

> **الوضعان الآخران**:
> - `headless` (افتراضي): أسرع، لا يدعم تسجيل دخول قوقل.
> - `headed: true`: browser-use ينشئ Chrome ملحوظ تحت Xvfb (بديل لـ Remote Desktop).

## 2. إعداد Vercel

1. ارفع هذا الـ repo إلى GitHub واربطه بـ Vercel.
2. في Vercel → Settings → Environment Variables أضف:
   - `VPS_SERVICE_URL` = رابط الـ tunnel (مثلاً `https://xxxxx.ngrok-free.app`)
   - `VPS_API_KEY` = (اختياري) مفتاح لحجب الوصول العشوائي.
3. عيّن `maxDuration` للـ function إلى 300 (متطلب Vercel Pro لأكثر من 89s).
4. انشر (Deploy).

## 3. الاستخدام

**نقطة التحقق:**
```bash
curl https://<your-app>.vercel.app/api/run
```

**إرسال مهمة متصفح:**
```bash
curl -X POST https://<your-app>.vercel.app/api/run \
  -H "Content-Type: application/json" \
  -H "x-api-key: <مفتاحك إن عُيّن>" \
  -d '{
    "task": "افتح google.com وابحث عن كلمة openai",
    "maxSteps": 10,
    "useVision": true
  }'
```

**الـ payload:**
| field | المطلوب | الشرح |
|---|---|---|
| `task` | نعم | وصف المهمة بالنص |
| `maxSteps` | لا (15) | أقصى عدد خطوات (قلل على CPU) |
| `url` | لا | رابط ابتدائي اختياري |
| `useVision` | لا (true) | استخدام الرؤية (أبطأ على CPU) أو الـ DOM فقط |

## الملفات

```
app/
  api/run/route.ts     # بوابة Vercel
  page.tsx             # صفحة اختبار
  layout.tsx
vps/
  service/
    agent.py             # FastAPI service (browser-use)
    requirements.txt
  install.sh           # تثبيت Ollama + النموذج + browser-use + Chrome Remote Desktop
  start.sh             # تشغيل الخدمة
  remote-desktop.sh    # تشغيل Chrome Remote Desktop + Chrome (CDP 9222)
  tunnel.sh           # ngrok/Cloudflare/Tailscale
vercel.json           # إعدادات Vercel (maxDuration)
.env.example          # variables نموذجية
```

## ملاحظات هامة

- **النموذج**: `qwen3-vl:4b` (Apache 2.0، رؤية، ~3.3GB) — الأنسب لـ CPU.
- **الأمان**: browser-use يتحكم بمتصفح حقيقي، لذا قد ينقر حيث لا تريد. شغّله في
  متصفح اختبار/sandbox، وحَد من النطاقات. كن حذراً من مهمات الشراء/الحذف/إرسال.
- **السرعة**: على CPU، كل خطوة تأخذ وقتاً. إذا كانت المهمة بطيئة جداً، أوقف
  `useVision` (اعتمد على DOM فقط) أو قلل `maxSteps`.
