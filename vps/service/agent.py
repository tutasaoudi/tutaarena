# خدمة الـ VPS: FastAPI تشغل browser-use مع النموذج المحلي qwen3-vl:4b عبر Ollama.
# تتلقى الطلبات من بوابة Vercel وتُشغّل الوكيل على المتصفح.
#
# المتطلبات: Ollama مثبّت + النموذج qwen3-vl:4b محمّل.
# التشغيل: انظر start.sh أو القراءة في README.

from __future__ import annotations

import os
from typing import Any

from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

app = FastAPI(title="tutaarena VPS agent", version="0.1.0")

# الـ VPS يخدم الـ Vercel gateway فقط، لكن نسمح بـ CORS للتجربة المحلية
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)

OLLAMA_BASE = os.getenv("OLLAMA_BASE", "http://127.0.0.1:11434")
MODEL = os.getenv("AGENT_MODEL", "qwen3-vl:4b")


class RunRequest(BaseModel):
    task: str = Field(..., description="وصف مهمة المتصفح بالكلمات")
    maxSteps: int = Field(15, ge=1, le=40)
    url: str | None = Field(None, description="URL ابتدائي اختياري")
    useVision: bool = Field(True, description="استخدام الرؤية (الصور) أم الـ DOM فقط")
    headed: bool = Field(
        False,
        description="وضع headed (ملحوظ) لتسجيل الدخول وتجاوز الكشف. يحتاج Xvfb + Chrome.",
    )


class RunResponse(BaseModel):
    ok: bool
    task: str
    steps: int
    result: str | None
    error: str | None = None


@app.get("/")
async def root() -> dict[str, Any]:
    return {
        "service": "tutaarena VPS agent",
        "model": MODEL,
        "ollama": OLLAMA_BASE,
        "endpoints": ["/run", "/health"],
    }


@app.get("/health")
async def health() -> dict[str, Any]:
    """التحقق من أن Ollama والنموذج متصّلان."""
    try:
        import httpx

        async with httpx.AsyncClient(timeout=5.0) as client:
            r = await client.get(f"{OLLAMA_BASE}/api/tags")
            tags = r.json().get("models", [])
            names = [m.get("name", "") for m in tags]
            has_model = any(MODEL in n or n.startswith(MODEL) for n in names)
            return {
                "ollama": "ok",
                "model": MODEL,
                "model_loaded": has_model,
                "available_models": names,
            }
    except Exception as e:
        return {"ollama": "error", "detail": str(e)}


def _build_browser(headed: bool):
    """بناء Browser مناسب حسب الوضع.

    - headed=False (default): headless — أسرع، لكن لا يدعم تسجيل دخول قوقل
      ولا يحوم CAPTCHA. يناسب المهام العامة التي لا تحتاج دخول.
    - headed=True: وضع ملحوظ (headful) عبر Patchright + Xvfb — يدعم تسجيل
      دخول قوقل وتجاوز الكشف، لكن أبطأ. يحتاج Chrome مثبّت + Xvfb (install.sh).
    """
    try:
        from browser_use.browser.browser import Browser, BrowserProfile
    except ImportError as e:
        raise HTTPException(
            status_code=500,
            detail=f"مكتبات browser-use غير مثبّتة. شغّل install.sh: {e}",
        )

    if headed:
        # headed: يستخدم Patchright + Chrome حقيقي + persistent profile
        # (يُدار Xvfb خارجياً بواسطة start.sh عند الحاجة)
        # نستخدم user_data_dir (وليس storage_state) للمحافظة على cookies/session بين التشغيلات
        return Browser(
            profile=BrowserProfile(
                headless=False,
                # استخدام Chrome الحقيقي بدلاً من Chromium الافتراضي
                channel="chrome",
                # الحفاظ على الـ session (cookies) بين التشغيلات
                user_data_dir="./browser_profile/headed",
                no_viewport=True,
            )
        )
    else:
        # headless: أسرع، لا يدعم تسجيل دخول قوقل
        return Browser(
            profile=BrowserProfile(
                headless=True,
                user_data_dir="./browser_profile/headless",
            )
        )


@app.post("/run", response_model=RunResponse)
async def run(req: RunRequest) -> RunResponse:
    """تشغيل browser-use لتنفيذ المهمة على المتصفح."""
    try:
        # browser-use 0.5.11: ChatOllama في llm.ollama.chat (ليس llm.ollama.Ollama)
        from browser_use import Agent
        from browser_use.llm.ollama.chat import ChatOllama
    except ImportError as e:
        raise HTTPException(
            status_code=500,
            detail=f"مكتبات browser-use غير مثبّتة. شغّل install.sh: {e}",
        )

    # نموذج Ollama للرؤية (qwen3-vl) — يدعم الصور
    llm = ChatOllama(model=MODEL, host=OLLAMA_BASE)

    browser = _build_browser(req.headed)

    # ⚠️ ملاحظة مهمة: max_steps يُحدّد في agent.run() وليس في Agent()
    agent = Agent(
        task=req.task,
        llm=llm,
        browser=browser,
        # use_vision: النموذج يرى الصور. على CPU هذا أبطأ، يمكن إيقافه
        use_vision=req.useVision,
    )

    try:
        result = await agent.run(max_steps=req.maxSteps)
        return RunResponse(
            ok=True,
            task=req.task,
            steps=getattr(result, "n_steps", 0) or 0,
            result=str(getattr(result, "final_result", "") or ""),
        )
    except Exception as e:
        return RunResponse(
            ok=False,
            task=req.task,
            steps=0,
            result=None,
            error=f"خطأ أثناء تنفيذ المهمة: {e}",
        )


if __name__ == "__main__":
    import uvicorn

    port = int(os.getenv("PORT", "8080"))
    uvicorn.run(app, host="0.0.0.0", port=port)
