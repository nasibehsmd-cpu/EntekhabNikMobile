const F = ["query","name","address","mobile","landline","month","day","time","job","staff","amount","notes","field"];
const TOOLS = [
  ["search_customer","جست‌وجوی مشتری"],["get_customer_orders","نمایش سفارش‌های مشتری"],
  ["create_customer","ثبت مشتری جدید"],
  ["create_order","ثبت سفارش برای مشتری موجود با یک یا چند تاریخ؛ query فقط نام (و هر بخش آدرس) مشتری"],
  ["register_dates","ثبت سفارش‌ها برای تاریخ‌های مشخص (مثلاً «ولی زاده رو ۵ و ۱۲ دی ثبت کن»)؛ query فقط نام مشتری؛ آدرس و پرسنل را خود برنامه از سوابق پیدا می‌کند"],
  ["update_order","ویرایش سفارش؛ query مشتری و فقط فیلدهای تازه"],["delete_order","حذف دائمی سفارش؛ فقط وقتی صریحاً گفته شود حذف کن. کنسل و لغو حذف نیست"],
  ["cancel_order","کنسل یا لغو سفارش ثبت‌شده؛ query نام و آدرس یا شمارهٔ مشتری"],
  ["request_call","درخواست تماس با یک شماره یا مشتری"],
  ["call_history","پرسش اینکه آیا با کسی تماس گرفته شده"],
  ["customer_report","گزارش و تاریخچهٔ یک مشتری: چند بار خدمات خواسته، در کدام ماه‌ها، پرسنل و مبلغ؛ query فقط نام و آدرس مشتری"],
  ["customer_info","یک اطلاعات مشخص از مشتری: شماره تماس، آدرس کامل، مبلغ، آخرین توضیحات، پرسنل یا آخرین خدمت؛ field یکی از phone|address|amount|notes|staff|last|all؛ query فقط نام/آدرس مشتری"],
  ["who_staff","پرسش اینکه پرسنل یا نیروی کار یک مشتری چه کسی است؛ query فقط نام و آدرس مشتری"],
  ["top_customers","مشتریان یک پرسنل با بیشترین کار؛ staff نام پرسنل، month نام ماه اختیاری"],
  ["staff_report","گزارش عملکرد یک پرسنل (تعداد کار، مبلغ، ماه‌ها، مشتریان)؛ staff نام پرسنل"],
  ["month_report","گزارش یک ماه: تعداد کار، درآمد، مشتریان، پرسنل، مقایسه با ماه قبل؛ month نام ماه اختیاری"],
  ["account_balance","مانده و جزئیات حساب یک پرسنل یا شریک یا حساب مشتریان یا حساب کل؛ staff نام او"],
  ["set_name","کاربر برای تو اسم تازه انتخاب می‌کند؛ name اسم جدید"],
  ["remember_note","کاربر می‌خواهد چیزی را به خاطر بسپاری؛ notes متن یادداشت"]
].map(([name, description]) => ({ type: "function", function: { name, description,
  parameters: { type: "object", properties: Object.fromEntries(F.map(f => [f, { type: "string" }])) } } }));

const KNOW = `دانش نظافتی که می‌توانی کوتاه و کاربردی بگویی: خدمات شرکت شامل نظافت راه‌پله، منزل و آپارتمان، ادارات و کارخانه‌ها، پس از ساخت و بازسازی، شیشه و نما است. تجهیزات رایج: جاروبرقی صنعتی، اسکرابر و پولیشر، بخارشو، فرش‌شوی و مبل‌شوی، دستگاه شیشه‌شور. نکات: سفیدکننده را هرگز با آمونیاک یا جرم‌گیر اسیدی مخلوط نکن؛ روی سنگ مرمر و تراورتن شوینده اسیدی نزن؛ برای کف چوب و لمینت کمترین آب؛ همیشه دستکش و تهویه. اگر دربارهٔ روش یا مادهٔ خاصی مطمئن نیستی بگو مطمئن نیستی.`;

const RULES = `قواعد انتخاب ابزار (فقط یکی): «گزارش دربارهٔ مشتری/چند بار/کدام ماه‌ها» customer_report؛ «شماره/آدرس/مبلغ/آخرین توضیحات/پرسنل فلان مشتری» customer_info با field مناسب؛ «پرسنل این کار کیه» who_staff؛ «مشتریان فلان پرسنل/بیشترین آمار» top_customers؛ «گزارش فلان پرسنل» staff_report؛ «گزارش ماه/درآمد ماه» month_report؛ «حساب فلانی چقدره» account_balance؛ «ثبت کن برای تاریخ‌ها» register_dates؛ کنسل و لغو همیشه cancel_order؛ «با این اسم صدات می‌کنم» set_name؛ «یادداشت کن/یادت باشه» remember_note. query فقط نام و بخشی از آدرس مشتری است (بدون فعل و کلمهٔ اضافه). اگر کاربر فقط گپ می‌زند یا دربارهٔ نظافت می‌پرسد ابزار نزن و کوتاه و محترمانه پاسخ بده. فارسی محاوره‌ای را بفهم. چیزی را که کاربر نگفته نساز. [PHONE_n] یا [PHONE] را عیناً برگردان.`;

const json = (o, status = 200) => Response.json(o, { status });

// حافظهٔ کوتاه دستیار (نام‌ها و یادداشت‌ها) که اپ همراه هر پرسش می‌فرستد
function persona(m) {
  if (!m || typeof m !== "object") return "";
  const str = (v, n) => String(v ?? "").slice(0, n);
  const aliases = Array.isArray(m.aliases) ? m.aliases.slice(-5).map(x => str(x, 30)).join("، ") : "";
  const notes = Array.isArray(m.notes) ? m.notes.slice(-8).map(x => str(x, 120)).join(" | ") : "";
  return (`اسم فعلی تو «${str(m.name, 30) || "دستیار"}» است` + (aliases ? ` (اسم‌های قبلی: ${aliases})` : "") + ". " +
    (notes ? `یادداشت‌های کاربر: ${notes}. ` : "") + (m.last ? `آخرین مشتری گفتگو: ${str(m.last, 60)}. ` : "")).slice(0, 900);
}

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
      const { text, today, memory } = await req.json();
      if (!text || text.length > 600) return json({ error: "متن خالی یا بیش از حد بلند است" }, 400);
      const r = await env.AI.run("@cf/zai-org/glm-4.7-flash", {
        messages: [
          { role: "system", content: `تو دستیار هوشمند شرکت خدمات نظافتی «انتخاب نیک» هستی. امروز ${today} (شمسی). month مثل «آذر 1405»، day عدد، amount ریال. ${persona(memory)} ${RULES} ${KNOW}` },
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
