# ربط tutaarena بـ هرمس (Hermes Provider)

وحدة provider تُدمج في هرمس على جهازك لترسل مهام المتصفح إلى مشروعنا
المنشور على Vercel، والذي يمرّرها عبر ngrok إلى الـ VPS حيث يشتغل
`browser-use` + `qwen3-vl:4b` + Chrome (CDP).

```
هرمس (PC) ──run_task()──► Vercel /api/run ──ngrok──► VPS :8080 ──► browser-use + Chrome(CDP) + Ollama
```

## الإعداد (على جهاز هرمس)

1. **انسخ الوحدة** `tutaarena_provider.py` إلى مشروع هرمس (مثلاً في مجلد `providers/`).
2. **ضَع environment variables** (أو في ملف الإعدادات بهرمس):

   ```bash
   VERCEL_API_URL=https://tutaarena-api.vercel.app
   # اختياري — إذا عيّنت VPS_API_KEY في Vercel:
   VPS_API_KEY=
   ```

   > ⚠️ هذه المتغيرات تخص **جهاز هرمس** (الكمبيوتر)، وليست الـ VPS. الـ VPS_SERVICE_URL موجودة على Vercel.

## التكامل في هرمس

### الطريقة 1: استدعاء مباشر

```python
from providers.tutaarena_provider import TutaarenaProvider

provider = TutaarenaProvider()

# تحقق من الاتصال
print(provider.health())

# تنفيذ مهمة
result = provider.run_task(
    task="افتح example.com وأخبرني عنوان الصفحة الرئيسي",
    max_steps=5,
    cdp_url="http://127.0.0.1:9222",   # لتسجيل دخول قوقل
    use_vision=True,
)
print(result.summary())
```

### الطريقة 2: كمزود أداة (tool) في هرمس

إذا كان هرمس يدعم إضافة "أدوات"، أضف طريقة مرجعية إليه:

```python
def hermes_tool_browser(task: str, max_steps: int = 15, cdp_url: str = None) -> str:
    """أرسل مهمة متصفح إلى VPS عبر Vercel. أرجع نتيجة التنفيذ."""
    provider = TutaarenaProvider()
    return provider.run_task_text(
        task,
        max_steps=max_steps,
        cdp_url=cdp_url,
    )
```

ثم سجّل `hermes_tool_browser` كأداة متاحة للهورمس، بوصفها:
"تنفيذ مهمة على متصفح (browser-use) عبر VPS — يُفتح متصفح وينفذ المهمة".

## الاختبار من سطر الأوامر (بدون هرمس)

```bash
# 1. تحقق من البوابة والـ VPS
python providers/tutaarena_provider.py health

# 2. تنفيذ مهمة
python providers/tutaarena_provider.py run \
  "افتح example.com وأخبرني عنوان الصفحة" \
  --max-steps 5 \
  --cdp-url http://127.0.0.1:9222
```

## إدارة المتغيرات

- **VERCEL_API_URL**: رابط بوابة Vercel (الافتراضي `https://tutaarena-api.vercel.app`).
- **VPS_API_KEY**: اختياري — إذا عيّنت مفتاحاً في Vercel، يُضاف في header `x-api-key`.
- **VERCEL_API_TIMEOUT**: مدة الاستدعاء بالثواني (الافتراضي 290، تحت حد الـ 300s).

## ملاحظات مهمة

- **ngrok الرابط مؤقت** — ينقطع عند إغلاق نافذة ngrok على الـ VPS. إذا ظهر خطأ اتصال، تأكد أن `ngrok http 8080` لا يزال يعمل.
- **cdp_url** مطلوب لتسجيل دخول Google (Chrome مفتوح في Remote Desktop على `127.0.0.1:9222`). بدونها، الوضع headless لا يدعم تسجيل دخول قوقل.
- على CPU، كل مهمة قد تستغرق دقائق. استخدم `max_steps` صغيراً (5–10) للمهام الأولى.
