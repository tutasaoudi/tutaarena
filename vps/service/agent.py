# خدمة الـ VPS: FastAPI تشغل browser-use مع النموذج المحلي qwen3-vl:4b عبر Ollama.
# تتلقى الطلبات من بوابة Vercel وتُشغّل الوكيل على المتصفح.
#
# طرائق التشغيل:
#   1. headless (افتراضي): browser-use ينشئ Chrome خاصاً (أسرع، لا يدعم تسجيل دخول قوقل).
#   2. headed: browser-use ينشئ Chrome حقيقي بوضع ملحوظ تحت Xvfb (يدعم تسجيل دخول قوقل).
#   3. CDP: browser-use يتصل بـ Chrome خارجي موجود (يفتحها Google Remote Desktop)
#      عبر http://127.0.0.1:9222. هذا هو الأفضل لتسجيل دخول قوقل، لأنه يستخدم
#      نفس Chrome الذي تتحكم به عبر Remote Desktop — تسجيل الدخول يتم مرة واحدة
#      في الـ Remote Desktop، ويستخدم الوكيل الـ session تلقائياً.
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
    cdpUrl: str | None = Field(
        None,
        description=(
            "الاتصال بـ Chrome خارجي عبر CDP (مثل http://127.0.0.1:9222). "
            "الأفضل لتسجيل دخول قوقل: Chrome مفتوح في Remote Desktop، والوكيل يتصل به."
        ),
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
        "modes": ["headless", "headed", "cdp"],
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


def _build_agent_kwargs(req: RunRequest, llm, Agent, Browser, BrowserProfile, BrowserSession):
    """بناء kwargs لـ Agent حسب الوضع.

    - cdpUrl معيّن: الاتصال بـ Chrome خارجي عبر CDP (BrowserSession.cdp_url).
      لا ينشئ browser-use متصفحاً جديداً — يستخدم Chrome المفتوح (مثلاً في
      Google Remote Desktop). هذا الأفضل لتسجيل دخول قوقل.
    - headed=True: browser-use ينشئ Chrome حقيقي بوضع ملحوظ تحت Xvfb.
    - default (headless): browser-use ينشئ Chrome خاصاً headless.
    """
    # الوضع 1: الاتصال بـ Chrome خارجي عبر CDP (الأفضل لتسجيل دخول قوقل)
    if req.cdpUrl:
        return {
            "task": req.task,
            "llm": llm,
            "browser_session": BrowserSession(cdp_url=req.cdpUrl),
            "use_vision": req.useVision,
        }

    # الوضع 2: headed (ينشئ Chrome ملحوظ تحت Xvfb)
    if req.headed:
        browser = Browser(
            profile=BrowserProfile(
                headless=False,
                channel="chrome",
                user_data_dir="./browser_profile/headed",
                no_viewport=True,
            )
        )
        return {
            "task": req.task,
            "llm": llm,
            "browser": browser,
            "use_vision": req.useVision,
        }

    # الوضع 3 (افتراضي): headless (أسرع، لا يدعم تسجيل دخول قوقل)
    browser = Browser(
        profile=BrowserProfile(
            headless=True,
            user_data_dir="./browser_profile/headless",
        )
    )
    return {
        "task": req.task,
        "llm": llm,
        "browser": browser,
        "use_vision": req.useVision,
    }


@app.post("/run", response_model=RunResponse)
async def run(req: RunRequest) -> RunResponse:
    """تشغيل browser-use لتنفيذ المهمة على المتصفح."""
    try:
        # browser-use 0.5.11: ChatOllama في llm.ollama.chat (ليس llm.ollama.Ollama)
        from browser_use import Agent
        from browser_use.browser.browser import Browser
        from browser_use.browser.profile import BrowserProfile
        from browser_use.browser.session import BrowserSession
        from browser_use.llm.ollama.chat import ChatOllama
    except ImportError as e:
        raise HTTPException(
            status_code=500,
            detail=f"مكتبات browser-use غير مثبّتة. شغّل install.sh: {e}",
        )

    # نموذج Ollama للرؤية (qwen3-vl) — يدعم الصور
    # ضبطات لمعالجة بطء CPU (4 أنوية):
    # - timeout: 120s (الافتراضي 60s قصير جداً لـ qwen3-vl على CPU)
    # - num_ctx و temperature: تُضبط عبر env في start.sh (OLLAMA_NUM_CTX,
    #   OLLAMA_TEMPERATURE) لأن ChatOllama لا يقبلهما كمعلمات مباشرة.
    llm = ChatOllama(
        model=MODEL,
        host=OLLAMA_BASE,
        timeout=120,
    )

    # بناء kwargs لـ Agent حسب الوضع
    agent_kwargs = _build_agent_kwargs(req, llm, Agent, Browser, BrowserProfile, BrowserSession)
    agent = Agent(**agent_kwargs)

    try:
        import logging

        logging.basicConfig(level=logging.INFO)
        logger = logging.getLogger("tutaarena.agent")
        logger.info("بدء المهمة: %s (الخطوات القصوى: %s)", req.task, req.maxSteps)

        result = await agent.run(max_steps=req.maxSteps)
        logger.info("اكتملت agent.run، نوع الناتج: %s", type(result).__name__)

        # browser-use 0.5.11: `result` هو AgentHistoryList.
        # - n_steps: خاصية (int) — لكن أحياناً تكون method، نتعامل مع الحالتين
        # - final_result: METHOD — يجب استدعاؤه: result.final_result()
        def _get_steps(res: Any) -> int:
            n = getattr(res, "n_steps", 0)
            if callable(n):
                n = n()
            return int(n or 0)

        def _get_final(res: Any) -> str:
            final = getattr(res, "final_result", None)
            if callable(final):
                final = final()
            return str(final or "")

        steps = _get_steps(result)
        final_text = _get_final(result)
        logger.info("النتيجة: خطوات=%s، نص=%s", steps, final_text[:200] if final_text else "(فارغ)")

        # إذا كانت الخطوات صفراً والنص فارغاً، المهمة لم تُنفذ فعلياً
        if steps == 0 and not final_text:
            return RunResponse(
                ok=False,
                task=req.task,
                steps=0,
                result=None,
                error="الوكيل أرجع صفر خطوات وبلا نتيجة. تحقق من أن النموذج (qwen3-vl:4b) يعمل، وأن المتصفح/CDP متاح. شغّل curl http://127.0.0.1:8080/health للتحقق.",
            )

        return RunResponse(
            ok=True,
            task=req.task,
            steps=steps,
            result=final_text,
        )
    except Exception as e:
        import traceback

        logger = logging.getLogger("tutaarena.agent")
        logger.error("خطأ أثناء تنفيذ المهمة:\n%s", traceback.format_exc())
        return RunResponse(
            ok=False,
            task=req.task,
            steps=0,
            result=None,
            error=f"خطأ أثناء تنفيذ المهمة: {type(e).__name__}: {e}",
        )


if __name__ == "__main__":
    import uvicorn

    port = int(os.getenv("PORT", "8080"))
    uvicorn.run(app, host="0.0.0.0", port=port)
