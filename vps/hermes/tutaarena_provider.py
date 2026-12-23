"""
provider: tutaarena browser-use (عبر بوابة Vercel)
=================================================

وحدة provider تُدمج في هرمس (Hermes) لترسل مهام المتصفح إلى مشروعنا
المنشور على Vercel، والذي يمرّرها إلى VPS يشغل browser-use + qwen3-vl:4b.

البنية:
    Hermes (PC) ──run_task()──► Vercel /api/run ──tunnel(ngrok)──► VPS :8080
                                                                              │
                                                          browser-use + Chrome(CDP) + Ollama

لا تحتاج أي مكتبات خارجية — تستخدم urllib من مكتبة Python القياسية فقط.

الإعداد (في هرمس أو كـ env):
    VERCEL_API_URL  = https://tutaarena-api.vercel.app    (رابط بوابة Vercel)
    VPS_API_KEY     = (اختياري) مفتاح API إذا عُيّن في Vercel

الاستخدام:
    from vps.hermes.tutaarena_provider import TutaarenaProvider

    provider = TutaarenaProvider()
    result = provider.run_task(
        task="افتح example.com وأخبرني عنوان الصفحة",
        max_steps=5,
        cdp_url="http://127.0.0.1:9222",
        use_vision=True,
    )
    print(result)
"""

from __future__ import annotations

import json
import os
from dataclasses import dataclass, field
from typing import Any
from urllib import request as urlreq
from urllib import error as urlerr


# ---------------------------------------------------------------------------
# إعدادات من environment variables (يمكن تغييرها عند إنشاء الـ instance)
# ---------------------------------------------------------------------------

DEFAULT_API_URL = os.getenv("VERCEL_API_URL", "https://tutaarena-api.vercel.app")
DEFAULT_API_KEY = os.getenv("VPS_API_KEY", "")
DEFAULT_TIMEOUT = int(os.getenv("VERCEL_API_TIMEOUT", "290"))  # ثوانٍ، تحت 300


@dataclass
class RunResult:
    """ناتج مهمة المتصفح."""
    ok: bool
    task: str = ""
    steps: int = 0
    result: str | None = None
    error: str | None = None
    raw: dict[str, Any] = field(default_factory=dict)

    def summary(self) -> str:
        """نص مختصر مناسب لعرضه في هرمس."""
        if self.ok:
            lines = [f"✅ تم تنفيذ المهمة ({self.steps} خطوة)"]
            if self.result:
                lines.append(self.result)
            return "\n".join(lines)
        lines = [f"❌ فشل تنفيذ المهمة"]
        if self.error:
            lines.append(self.error)
        return "\n".join(lines)


class TutaarenaProvider:
    """Provider يُرسل مهام المتصفح إلى بوابة Vercel الخاصة بـ tutaarena.

    طرق:
        run_task(...) : تنفيذ مهمة متصفح واحدة وإرجاع RunResult
        health()      : تحقق من أن البوابة والـ VPS متصّلان
        run_task_text(...) : نفس run_task لكن يُرجع نصّاً مباشراً للعرض
    """

    def __init__(
        self,
        api_url: str | None = None,
        api_key: str | None = None,
        timeout: int | None = None,
    ) -> None:
        self.api_url = (api_url or DEFAULT_API_URL).rstrip("/")
        self.api_key = api_key if api_key is not None else DEFAULT_API_KEY
        self.timeout = timeout or DEFAULT_TIMEOUT

    # -- helpers ------------------------------------------------------------

    def _headers(self) -> dict[str, str]:
        headers = {"Content-Type": "application/json", "Accept": "application/json"}
        if self.api_key:
            headers["x-api-key"] = self.api_key
        return headers

    def _post(self, payload: dict[str, Any]) -> dict[str, Any]:
        url = f"{self.api_url}/api/run"
        data = json.dumps(payload).encode("utf-8")
        req = urlreq.Request(url, data=data, headers=self._headers(), method="POST")
        try:
            with urlreq.urlopen(req, timeout=self.timeout) as resp:
                body = resp.read().decode("utf-8")
                return json.loads(body)
        except urlerr.HTTPError as e:
            # خطأ HTTP (مثل 401، 400، 502...) — نُرجع التفاصيل
            detail = ""
            try:
                detail = e.read().decode("utf-8")
            except Exception:
                pass
            return {"ok": False, "error": f"HTTP {e.code}: {detail}", "task": payload.get("task", "")}
        except urlerr.URLError as e:
            return {"ok": False, "error": f"تعذّر الاتصال بالبوابة: {e.reason}", "task": payload.get("task", "")}
        except Exception as e:
            return {"ok": False, "error": f"خطأ غير متوقع: {e}", "task": payload.get("task", "")}

    def _get(self, path: str = "") -> dict[str, Any]:
        url = f"{self.api_url}/api/run{path}"
        req = urlreq.Request(url, headers=self._headers(), method="GET")
        try:
            with urlreq.urlopen(req, timeout=30) as resp:
                body = resp.read().decode("utf-8")
                return json.loads(body)
        except urlerr.HTTPError as e:
            detail = ""
            try:
                detail = e.read().decode("utf-8")
            except Exception:
                pass
            return {"ok": False, "error": f"HTTP {e.code}: {detail}"}
        except urlerr.URLError as e:
            return {"ok": False, "error": f"تعذّر الاتصال بالبوابة: {e.reason}"}

    # -- provider API -------------------------------------------------------

    def run_task(
        self,
        task: str,
        *,
        max_steps: int = 15,
        url: str | None = None,
        use_vision: bool = True,
        headed: bool = False,
        cdp_url: str | None = None,
    ) -> RunResult:
        """تنفيذ مهمة متصفح واحدة.

        المعطيات:
            task        : وصف المهمة بالكلمات (ضروري).
            max_steps   : الحد الأقصى للخطوات (1–40). الافتراضي 15.
            url         : URL ابتدائي اختياري.
            use_vision  : استخدام الرؤية (الصور) أم الـ DOM فقط.
            headed      : وضع headed (يحتاج Xvfb). للتسجيل أو تجاوز الكشف.
            cdp_url     : الاتصال بـ Chrome خارجي عبر CDP
                          (مثل http://127.0.0.1:9222). الأفضل لتسجيل دخول قوقل.
        """
        if not task or not task.strip():
            return RunResult(ok=False, task=task, error="يجب إرسال 'task' كسلسلة نصية غير فارغة")

        payload: dict[str, Any] = {
            "task": task,
            "maxSteps": max_steps,
            "useVision": use_vision,
        }
        if url:
            payload["url"] = url
        if headed:
            payload["headed"] = True
        if cdp_url:
            payload["cdpUrl"] = cdp_url

        data = self._post(payload)
        return RunResult(
            ok=bool(data.get("ok")),
            task=data.get("task", task),
            steps=int(data.get("steps", 0) or 0),
            result=data.get("result"),
            error=data.get("error"),
            raw=data,
        )

    def run_task_text(self, task: str, **kwargs: Any) -> str:
        """نفس run_task لكن يُرجع نصّاً مختصراً مباشراً للعرض في هرمس."""
        return self.run_task(task, **kwargs).summary()

    def health(self) -> dict[str, Any]:
        """تحقق من أن البوابة تعمل وأنها ترى الـ VPS."""
        return self._get()


# ---------------------------------------------------------------------------
# CLI للاختبار المباشر من سطر الأوامر
# ---------------------------------------------------------------------------

def _cli() -> None:
    import argparse

    parser = argparse.ArgumentParser(description="tutaarena browser-use provider (اختبار)")
    parser.add_argument("--url", default=DEFAULT_API_URL, help="رابط بوابة Vercel")
    parser.add_argument("--key", default=DEFAULT_API_KEY, help="مفتاح API (اختياري)")
    sub = parser.add_subparsers(dest="cmd")

    p_health = sub.add_parser("health", help="تحقق من البوابة والـ VPS")
    p_run = sub.add_parser("run", help="تنفيذ مهمة متصفح")
    p_run.add_argument("task", help="وصف المهمة")
    p_run.add_argument("--max-steps", type=int, default=15)
    p_run.add_argument("--url-start", default=None, dest="url_start")
    p_run.add_argument("--no-vision", action="store_true", help="تعطيل useVision")
    p_run.add_argument("--headed", action="store_true")
    p_run.add_argument("--cdp-url", default=None)

    args = parser.parse_args()
    provider = TutaarenaProvider(api_url=args.url, api_key=args.key or None)

    if args.cmd == "health":
        print(json.dumps(provider.health(), ensure_ascii=False, indent=2))
    elif args.cmd == "run":
        res = provider.run_task(
            args.task,
            max_steps=args.max_steps,
            url=args.url_start,
            use_vision=not args.no_vision,
            headed=args.headed,
            cdp_url=args.cdp_url,
        )
        print(res.summary())
        if res.raw:
            print("\n--- JSON ---")
            print(json.dumps(res.raw, ensure_ascii=False, indent=2))
    else:
        parser.print_help()


if __name__ == "__main__":
    _cli()
