/**
 * صفحة بسيطة لاختبار الـ gateway مباشرة من المتصفح.
 * تُظهر إذا كان الـ VPS متصّلاً، وتتيح إرسال مهمة متصفح.
 */

export const runtime = "nodejs";

export default function Home() {
  return (
    <main style={{ maxWidth: 720, margin: "40px auto", padding: "0 16px", fontFamily: "system-ui, sans-serif" }}>
      <h1>tutaarena · Browser-Use Gateway</h1>
      <p style={{ color: "#555" }}>
        بوابة Vercel تمرّر مهام المتصفح إلى VPS يشغل <code>qwen3-vl:4b</code> عبر Ollama + browser-use.
      </p>

      <h3>ااختبار</h3>
      <p>
        افتح أداة الـ API وأرسل <code>POST /api/run</code> بـ:
      </p>
      <pre style={{ background: "#f4f4f4", padding: 12, borderRadius: 8, overflow: "auto" }}>{`{
  "task": "افتح google.com وابحث عن كلمة openai",
  "maxSteps": 10,
  "useVision": true
}`}</pre>

      <h3>نقطة التحقق</h3>
      <p>استدع <code>GET /api/run</code> للتأكد أن الـ gateway يعمل.</p>

      <h3>ملاحظة</h3>
      <p style={{ color: "#a00" }}>
        على CPU، كل مهمة متصفح قد تستغرق دقائق. استخدم <code>maxSteps</code> صغيراً في البداية (5–10)
        وتبسيط المهمة. المهام الطويلة أو المتعددة قد تتجاوز مدة Vercel (89s على الخطة المجانية).
      </p>
    </main>
  );
}
