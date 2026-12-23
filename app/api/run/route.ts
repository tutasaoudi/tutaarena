import type { NextRequest } from "next/server";
import { NextResponse } from "next/server";

/**
 * /api/run
 * بوابة Vercel التي تمرّر مهمة متصفح إلى خدمة الـ VPS.
 * الـ VPS يشغل browser-use مع النموذج المحلي qwen3-vl:4b عبر Ollama.
 */

const VPS_SERVICE_URL = process.env.VPS_SERVICE_URL;
const VPS_API_KEY = process.env.VPS_API_KEY;

export const runtime = "nodejs";
export const maxDuration = 300; // 5 دقائق (يتطلب Vercel Pro لأكثر من 89s)

// دعنا نرفض إذا لم يكن الـ URL معرّفاً
if (!VPS_SERVICE_URL) {
  console.error("[/api/run] VPS_SERVICE_URL غير معرّف. اضبطه في Vercel environment variables.");
}

export async function POST(req: NextRequest) {
  // 1. التحقق من مفتاح API (إذا عُيّن)
  if (VPS_API_KEY) {
    const provided = req.headers.get("x-api-key") || req.headers.get("authorization");
    if (provided !== VPS_API_KEY && provided !== `Bearer ${VPS_API_KEY}`) {
      return NextResponse.json({ error: "مفتاح API غير صحيح أو مفقود" }, { status: 401 });
    }
  }

  // 2. تحليل الـ body: { task, maxSteps?, url?, useVision?, headed?, cdpUrl? }
  let body: any;
  try {
    body = await req.json();
  } catch {
    return NextResponse.json({ error: "body يجب أن يكون JSON صالح" }, { status: 400 });
  }

  const task = body?.task;
  if (!task || typeof task !== "string") {
    return NextResponse.json({ error: 'يُرجى إرسال "task" كسلسلة نصية' }, { status: 400 });
  }

  const payload: Record<string, unknown> = {
    task,
    maxSteps: Number.isFinite(body?.maxSteps) ? body?.maxSteps : 15,
    url: typeof body?.url === "string" ? body?.url : undefined,
    useVision: typeof body?.useVision === "boolean" ? body?.useVision : true,
    // تمريرها إلى الـ VPS عند وجودها (يستخدمها الـ agent لتسجيل دخول قوقل عبر CDP
    // أو وضع headed تحت Xvfb)
    headed: typeof body?.headed === "boolean" ? body?.headed : undefined,
    cdpUrl: typeof body?.cdpUrl === "string" ? body?.cdpUrl : undefined,
  };
  // إزالة القيم الفارغة (undefined) قبل الإرسال
  for (const k of Object.keys(payload)) {
    if (payload[k] === undefined) delete payload[k];
  }

  // 3. تمريرها إلى خدمة الـ VPS
  try {
    const upstream = await fetch(`${VPS_SERVICE_URL}/run`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload),
      // browser-use على CPU قد يستغرق وقتاً طويلاً
      signal: AbortSignal.timeout(290_000),
    });

    const data = await upstream.json();
    return NextResponse.json(data, { status: upstream.status });
  } catch (err: any) {
    const msg = err?.name === "TimeoutError"
      ? "انقطع الاتصال بالـ VPS (تجاوز المهمة المدة الزمنية). جرّب تقليل maxSteps أو تبسيط المهمة."
      : `تعذّر الوصول إلى خدمة الـ VPS: ${err?.message || err}`;
    return NextResponse.json({ error: msg }, { status: 502 });
  }
}

// نقطة تحقق سريع: هل الـ gateway يعمل
export async function GET() {
  return NextResponse.json({
    ok: true,
    service: "tutaarena browser-use gateway",
    vpsConfigured: Boolean(VPS_SERVICE_URL),
    hint: 'أرسل POST إلى /api/run بـ { task: "..." }',
  });
}
