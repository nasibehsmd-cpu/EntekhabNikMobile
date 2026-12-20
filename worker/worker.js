const F = ["query","name","address","mobile","landline","month","day","time","job","staff","amount","notes"];
const TOOLS = [
  ["search_customer","جست‌وجوی مشتری"],["get_customer_orders","نمایش سفارش‌های مشتری"],
  ["create_customer","ثبت مشتری جدید"],["create_order","ثبت سفارش برای مشتری موجود"],
  ["update_order","ویرایش سفارش؛ query مشتری و فقط فیلدهای تازه"],["delete_order","حذف دائمی سفارش؛ فقط وقتی صریحاً گفته شود حذف کن. کنسل و لغو حذف نیست"],
  ["cancel_order","کنسل یا لغو سفارش ثبت‌شده؛ query نام و آدرس مشتری"],
  ["request_call","درخواست تماس با یک شماره یا مشتری"],
  ["call_history","پرسش اینکه آیا با کسی تماس گرفته شده"],
  ["customer_report","گزارش و تاریخچهٔ یک مشتری: چند بار خدمات خواسته، در کدام ماه‌ها، پرسنل و مبلغ؛ query فقط نام و آدرس مشتری"],
  ["who_staff","پرسش اینکه پرسنل یا نیروی کار یک مشتری چه کسی است؛ query فقط نام و آدرس مشتری"],
  ["generate_report","گزارش کلی ماه؛ month اختیاری"]
].map(([name, description]) => ({ type: "function", function: { name, description,
  parameters: { type: "object", properties: Object.fromEntries(F.map(f => [f, { type: "string" }])) } } }));
const json = (o, status = 200) => Response.json(o, { status });

// صدای «آرش» از Voicefinder؛ کلید فقط در Secret به نام VOICEFINDER_API_KEY است
const VF_BASE = "https://api.voicefinder.io/v1";
const VF_VOICE = "3f8bb251-b4a4-456a-902f-8aa2d71e7643";

async function tts(req, env) {
  if (!env.VOICEFINDER_API_KEY) return json({ error: "کلید Voicefinder تنظیم نشده است" }, 503);
  let text = "";
  try { text = String((await req.json()).text ?? "").trim(); } catch { return json({ error: "درخواست نامعتبر" }, 400); }
  if (!text || text.length > 600) return json({ error: "متن خالی یا بیش از ۶۰۰ نویسه است" }, 400);
  const call = (withLang) => fetch(`${VF_BASE}/text-to-speech/${VF_VOICE}`, {
    method: "POST",
    headers: { "x-api-key": env.VOICEFINDER_API_KEY, "content-type": "application/json" },
    body: JSON.stringify(withLang ? { text, language: "fa", output_format: "mp3" } : { text, output_format: "mp3" })
  });
  let r = await call(true);
  // اگر سرویس کد زبان را نپذیرفت، یک بار بدون آن (تشخیص خودکار زبان) تلاش می‌شود
  if (r.status === 400 || r.status === 422) r = await call(false);
  if (!r.ok) return json({ error: "سرویس صدا پاسخ نداد", code: r.status }, r.status === 429 ? 429 : 502);
  return new Response(r.body, { headers: { "content-type": "audio/mpeg", "cache-control": "no-store" } });
}
export default {
  async fetch(req, env) {
    if (req.method !== "POST" || !env.APP_TOKEN || req.headers.get("Authorization") !== "Bearer " + env.APP_TOKEN) return json({ error: "دسترسی غیرمجاز" }, 401);
    if (new URL(req.url).pathname === "/tts") return tts(req, env);
    try {
      const { text, today } = await req.json();
      if (!text || text.length > 600) return json({ error: "متن خالی یا بیش از حد بلند است" }, 400);
      const r = await env.AI.run("@cf/zai-org/glm-4.7-flash", {
        messages: [
          { role: "system", content: `دستیار برنامه نظافتی هستی. امروز ${today} (شمسی). فقط یک ابزار مناسب را صدا بزن. query نام مشتری است. month مثل «آذر 1405»، day عدد، amount ریال. چیزی را که کاربر نگفته نساز. کنسل و لغو همیشه cancel_order است. «گزارش دربارهٔ فلان مشتری»، «چند بار خدمات خواسته»، «در کدام ماه‌ها» همیشه customer_report است. «پرسنل/نیروی فلان کار کیه» همیشه who_staff است. [PHONE_n] یا [PHONE] را عیناً برگردان.` },
          { role: "user", content: text }
        ],
        tools: TOOLS, max_tokens: 700, temperature: 0.1, chat_template_kwargs: { enable_thinking: false }
      });
      const m = r.choices?.[0]?.message ?? r;
      const c = m.tool_calls?.[0];
      if (!c) return json({ reply: m.content ?? m.response ?? "متوجه نشدم." });
      const f = c.function ?? c;
      return json({ tool: f.name, args: typeof f.arguments === "string" ? JSON.parse(f.arguments) : f.arguments });
    } catch (e) {
      const q = /4006|neuron|allocation/i.test(String(e));
      return json({ error: q ? "سهمیه رایگان امروز تمام شد" : "خطای مدل" }, q ? 429 : 502);
    }
  }
};
