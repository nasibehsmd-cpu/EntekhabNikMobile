package ir.entekhabnik.mobile.ui

import android.app.Activity
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import ir.entekhabnik.mobile.ui.theme.Blush
import ir.entekhabnik.mobile.ui.theme.Navy
import ir.entekhabnik.mobile.ui.theme.RoseSoft
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import ir.entekhabnik.mobile.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.resume

private class Plan(val title: String, val info: String, val delete: Boolean = false, val old: Order? = null, val run: () -> Unit)

private fun line(o: Order) = "${o.customer} | ${o.month}، روز ${o.day} ${o.time} | ${o.job} | ${o.staff} | ${money(o.amount)}\n${o.address}" +
    (if (o.registered) " (ثبت‌شده)" else "") + (if (o.notes.isBlank()) "" else "\n${o.notes}")

/** متن را برای صدا آماده و در مرز جمله به تکه‌های کوتاه (حداکثر ~۳۵۰ نویسه) تقسیم می‌کند */
private fun speechChunks(text: String, max: Int = 350): List<String> {
    val clean = text.replace("|", "،").replace("📋", "").replace("✅", "").replace("🔊", "").replace("🤖", "")
        .replace(Regex("(?<=\\d),(?=\\d{3})"), "")      // 15,000,000 ← 15000000
        .replace(Regex("\\d{9,}"), "")                    // شماره تلفن به سرویس بیرونی نمی‌رود
        .replace(Regex("\\s*\\n+\\s*"), ". ").trim()
    val out = mutableListOf<String>()
    var cur = StringBuilder()
    for (s in clean.split(Regex("(?<=[.!?؟؛])\\s+"))) {
        if (cur.isNotEmpty() && cur.length + s.length + 1 > max) { out.add(cur.toString()); cur = StringBuilder() }
        if (s.length > max) s.chunked(max).forEach { out.add(it) }
        else { if (cur.isNotEmpty()) cur.append(' '); cur.append(s) }
    }
    if (cur.isNotBlank()) out.add(cur.toString())
    return out.filter { it.isNotBlank() }
}

/** هر تکهٔ صدا یک بار دریافت و در حافظهٔ پنهان ذخیره می‌شود تا تکرار پاسخ هزینهٔ دوباره نداشته باشد */
private fun speechFile(c: Context, chunk: String): File {
    val dir = File(c.cacheDir, "tts").apply { mkdirs() }
    val name = MessageDigest.getInstance("SHA-256").digest(("arash|$chunk").toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
    return File(dir, "$name.mp3")
}

private fun pruneSpeechCache(c: Context) {
    val files = File(c.cacheDir, "tts").listFiles()?.sortedBy { it.lastModified() } ?: return
    files.take(maxOf(0, files.size - 60)).forEach { it.delete() }
}

/** پخش یک فایل MP3 تا پایان (روی رشتهٔ اصلی صدا زده شود)؛ با لغو کوروتین پخش قطع می‌شود */
private suspend fun playMp3(f: File, hold: (MediaPlayer?) -> Unit) = suspendCancellableCoroutine<Unit> { cont ->
    val p = MediaPlayer()
    hold(p)
    fun finish() { runCatching { p.release() }; hold(null); if (cont.isActive) cont.resume(Unit) }
    try {
        p.setAudioAttributes(AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).setUsage(AudioAttributes.USAGE_MEDIA).build())
        p.setDataSource(f.absolutePath)
        p.setOnCompletionListener { finish() }
        p.setOnErrorListener { _, _, _ -> finish(); true }
        p.setOnPreparedListener { it.start() }
        p.prepareAsync()
    } catch (e: Exception) { finish() }
    cont.invokeOnCancellation { runCatching { p.stop() }; runCatching { p.release() }; hold(null) }
}

/** یک پیام گفتگو؛ گزینه‌ها و کارت تأیید فقط تا وقتی انتخاب نشده‌اند زنده‌اند */
private class ChatMsg(val user: Boolean, val text: String, val choices: List<Pair<String, () -> Unit>> = emptyList(), val plan: Plan? = null) {
    var live by mutableStateOf(true)
}

@Composable
fun AssistantScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    val orders by vm.orders.collectAsState()
    val saved = remember { loadAi(ctx) }
    val prefs = remember { ctx.getSharedPreferences("enik-ai-ui", 0) }
    var url by remember { mutableStateOf(saved.first) }
    var token by remember { mutableStateOf(saved.second) }
    var setup by remember { mutableStateOf(saved.second.isEmpty()) }
    var input by remember { mutableStateOf("") }
    var speakOn by remember { mutableStateOf(prefs.getBoolean("speak", true)) }
    var talkMode by remember { mutableStateOf(prefs.getBoolean("talk", false)) }
    var aiName by remember { mutableStateOf(AiMemory.name(ctx)) }
    var userText by remember { mutableStateOf("") }
    var lastIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var arashOn by remember { mutableStateOf(prefs.getBoolean("arash", true)) }   // صدای آرش؛ خاموش = صدای گوشی
    val messages = remember { mutableStateListOf<ChatMsg>() }
    var out by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var choices by remember { mutableStateOf(listOf<Pair<String, () -> Unit>>()) }
    var plan by remember { mutableStateOf<Plan?>(null) }
    var sure by remember { mutableStateOf<Plan?>(null) }
    val sendRef = remember { arrayOf<(String) -> Unit>({}) }

    // خواندن پاسخ‌ها با صدای سیستم (فارسی)
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    var ttsOk by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(ctx) { st ->
            val e = engine
            if (st == TextToSpeech.SUCCESS && e != null) {
                var r = e.setLanguage(Locale("fa", "IR"))
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) r = e.setLanguage(Locale("fa"))
                ttsOk = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
                if (!ttsOk && !arashOn) toast(ctx, "صدای فارسی روی این گوشی نصب نیست (تنظیمات ← تبدیل متن به گفتار)")
            }
        }
        tts = engine
        onDispose { engine?.stop(); engine?.shutdown() }
    }
    fun speakAndroid(t: String) {
        val e = tts
        if (e == null || !ttsOk) { toast(ctx, "صدای فارسی آماده نیست"); return }
        e.speak(t.replace("|", "،").replace("📋", "").replace("✅", "").take(1500), TextToSpeech.QUEUE_FLUSH, null, "enik")
    }

    val playing = remember { arrayOfNulls<MediaPlayer>(1) }
    val speakJob = remember { arrayOfNulls<Job>(1) }
    fun stopSpeech() {
        speakJob[0]?.cancel(); speakJob[0] = null
        playing[0]?.let { runCatching { it.stop() }; runCatching { it.release() } }; playing[0] = null
        tts?.stop()
    }
    DisposableEffect(Unit) { onDispose { stopSpeech() } }

    /** صدای آرش از Worker؛ اگر در دسترس نبود، ادامهٔ متن با صدای گوشی خوانده می‌شود */
    fun speak(t: String) {
        stopSpeech()
        if (!arashOn || url.isBlank() || token.isBlank()) { speakAndroid(t); return }
        val chunks = speechChunks(t.take(1500))
        if (chunks.isEmpty()) return
        speakJob[0] = scope.launch {
            var failedAt = -1
            for ((i, ch) in chunks.withIndex()) {
                val f = speechFile(ctx, ch)
                if (!f.exists() || f.length() < 500) {
                    val bytes = withContext(Dispatchers.IO) { fetchSpeech(url, token, ch) }
                    if (bytes == null || bytes.size < 500) { failedAt = i; break }
                    withContext(Dispatchers.IO) { f.writeBytes(bytes); pruneSpeechCache(ctx) }
                } else f.setLastModified(System.currentTimeMillis())
                playMp3(f) { playing[0] = it }
            }
            if (failedAt >= 0) {
                toast(ctx, "صدای آرش در دسترس نبود؛ با صدای گوشی خوانده می‌شود")
                speakAndroid(chunks.drop(failedAt).joinToString(" "))
            }
        }
    }

    val mic = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val said = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (said.isNotBlank()) { if (talkMode) sendRef[0](said) else input = if (input.isBlank()) said else "$input $said" }
        }
    }
    fun listen() {
        stopSpeech()
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "بفرمایید")
        try { mic.launch(i) } catch (e: ActivityNotFoundException) { toast(ctx, "تشخیص گفتار روی این گوشی نصب نیست (برنامهٔ Google)") }
    }

    /** خروجی فعلی (متن، گزینه‌ها، کارت تأیید) را به‌صورت یک پیام دستیار به گفتگو اضافه می‌کند */
    fun flush() {
        val txt = out.trim(); val ch = choices; val pl = plan
        out = ""; choices = emptyList(); plan = null
        if (txt.isEmpty() && ch.isEmpty() && pl == null) return
        messages.add(ChatMsg(false, txt, ch, pl))
        if (speakOn && txt.isNotEmpty()) speak(txt) else if (speakOn && pl != null) speak(pl.title)
    }

    fun done(p: Plan) {
        plan = null; sure = null
        if (p.old != null && vm.orders.value.firstOrNull { it.id == p.old.id } != p.old) out = "این ردیف تغییر کرده؛ دوباره درخواست بده."
        else { p.run(); out = "انجام شد ✅" }
    }

    suspend fun handle(tool: String, a: JSONObject, phones: Map<String, String>) {
        fun s(k: String): String {
            var v = a.optString(k).trim()
            phones.forEach { (p, n) -> v = v.replace(p, n) }
            return v
        }
        fun has(k: String) = s(k).isNotEmpty()
        val all = vm.orders.value
        val st = vm.staffMembers.value
        val today = Jal.today()
        val raw = userText   // متن اصلی کاربر با شمارهٔ واقعی؛ تاریخ، شماره و نام‌ها را خود برنامه از آن می‌خواند

        // ---- حافظه: اسم دستیار و یادداشت‌ها ----
        if (tool == "set_name") {
            val nm = s("name").trim(' ', '«', '»', '"', '.', '،')
            if (nm.isBlank() || nm.length > 30) { out = "اسم جدید را بگو؛ مثلاً «از این به بعد اسمت فرید است»."; return }
            AiMemory.setName(ctx, nm); aiName = nm
            out = "باشه؛ از حالا اسم من «$nm» است و یادم می‌ماند."; return
        }
        if (tool == "remember_note") {
            val note = s("notes").ifEmpty { raw }
            if (note.isBlank()) { out = "چه چیزی را یادداشت کنم؟"; return }
            AiMemory.addNote(ctx, note); out = "یادداشت شد ✅"; return
        }
        if (tool == "request_call" || tool == "call_history") { out = "این مورد از صندوق دستیار (📥) انجام می‌شود."; return }

        // ---- تحلیل‌هایی که مشتری مشخص نمی‌خواهند ----
        when (tool) {
            "top_customers" -> { out = AiBrain.topCustomers(s("staff"), raw, all, st, today); return }
            "staff_report" -> { out = AiBrain.staffReport(s("staff"), raw, all, st, today); return }
            "month_report", "generate_report" -> { out = AiBrain.monthReport(s("month"), raw, all, st, today); return }
            "account_balance" -> {
                val l = AppDb.get(ctx).ledger()
                val rows = withContext(Dispatchers.IO) { l.rowsNow() }
                val people = withContext(Dispatchers.IO) { l.peopleNow() }
                out = AiBrain.accountBalance(s("staff").ifEmpty { s("query") }, raw, rows, people); return
            }
        }
        if (tool == "create_customer") {
            val d = Jal.today()
            val m = if (has("month")) s("month") else "${MONTHS[d.m - 1]} ${d.y}"
            val b = Jal.base(m, if (has("day")) s("day") else d.d.toString())
            val am = parseAmount(s("amount"))
            if (!has("name") || b == null || b.d !in 1..Jal.monthLen(b.y, b.m) || am == null) { out = "نام، تاریخ یا مبلغ کامل یا درست نیست."; return }
            val o = Order(month = "${MONTHS[b.m - 1]} ${b.y}", day = b.d.toString(), customer = s("name"), address = s("address"),
                amount = am, landline = normPhone(s("landline")), mobile = normPhone(s("mobile")), staff = s("staff"), job = s("job"),
                notes = s("notes"), followDate = d.toString())
            val dup = o.mobile.isNotEmpty() && all.any { normPhone(it.mobile) == o.mobile }
            plan = Plan("ثبت مشتری جدید؟", line(o) + "\n${o.mobile} ${o.landline}" + if (dup) "\n⚠️ این شماره از قبل هست" else "") { vm.addCustomer(o) }
            return
        }

        // ---- یافتن مشتری: نام، بخشی از آدرس، شماره، یا «اینو» (مشتری قبلی گفتگو) ----
        val query = s("query").ifEmpty { s("name") }
        var groups = AiBrain.find(query, all)
        if (groups.isEmpty()) groups = AiBrain.find(raw, all)
        if (groups.isEmpty() && (query.isEmpty() || AiBrain.refersToLast(raw)) && lastIds.isNotEmpty()) {
            val g = all.filter { it.id in lastIds }
            if (g.isNotEmpty()) groups = listOf(g)
        }
        if (groups.isEmpty()) {
            out = if (query.isEmpty() && lastIds.isEmpty()) "نام مشتری را هم بگو (یا شمارهٔ او را)."
            else "مشتری‌ای با این مشخصات پیدا نشد؛ نام یا بخشی از آدرس یا شماره را بگو."
            return
        }

        fun orderFor(rows: List<Order>) {
            val c = rows.last()
            val b = Jal.base(s("month"), s("day"))
            val am = parseAmount(s("amount"))
            if (b == null || b.d !in 1..Jal.monthLen(b.y, b.m) || am == null) { out = "ماه، سال و روز کار را درست بگو؛ مثلاً ۲۰ دی ۱۴۰۵."; return }
            val o = Order(month = "${MONTHS[b.m - 1]} ${b.y}", day = b.d.toString(), customer = c.customer,
                address = s("address").ifEmpty { c.address }, amount = am, landline = c.landline, mobile = c.mobile,
                staff = s("staff").ifEmpty { c.staff }, job = s("job").ifEmpty { c.job }, notes = s("notes"),
                followDate = Jal.today().toString(), time = s("time"))
            val lead = rows.firstOrNull { !it.registered }
            plan = Plan("ثبت سفارش؟", line(o) + if (lead != null) "\n\nمثل فرم برنامه، این ردیف به «ثبت‌شده‌ها» می‌رود و عوض می‌شود:\n${line(lead)}" else "", old = lead) {
                if (lead != null) vm.moveToRegistered(lead.id, o) else vm.addRegistered(o.copy(registered = true))
            }
        }

        fun change(o: Order) {
            if (tool == "delete_order") { plan = Plan("حذف این ردیف؟", line(o), true, o) { vm.delete(o) }; return }
            val b = if (has("month") || has("day")) Jal.base(s("month").ifEmpty { o.month }, s("day").ifEmpty { o.day }) else null
            val am = if (has("amount")) parseAmount(s("amount")) else o.amount
            if (am == null || ((has("month") || has("day")) && (b == null || b.d !in 1..Jal.monthLen(b.y, b.m)))) { out = "تاریخ یا مبلغ درست نیست."; return }
            val n = o.copy(month = b?.let { "${MONTHS[it.m - 1]} ${it.y}" } ?: o.month, day = b?.d?.toString() ?: o.day,
                amount = am, time = s("time").ifEmpty { o.time }, job = s("job").ifEmpty { o.job }, staff = s("staff").ifEmpty { o.staff },
                address = s("address").ifEmpty { o.address }, notes = s("notes").ifEmpty { o.notes })
            if (n == o) { out = "بگو چه چیزی تغییر کند."; return }
            plan = Plan("ویرایش سفارش؟", "قبل:\n${line(o)}\n\nبعد:\n${line(n)}", old = o) { vm.update(o.id) { n } }
        }

        // ثبت برای چند تاریخ فقط با نام مشتری: آدرس، پرسنل، ساعت و مبلغ از آخرین سفارش همان مشتری می‌آید
        suspend fun registerFlow(g: List<Order>) {
            val dates = AiBrain.parseDates(raw, today)
            if (dates.isEmpty()) { out = "تاریخ‌ها را بگو؛ مثلاً «۵ و ۱۲ و ۱۹ و ۲۶ دی»."; return }
            val p = AiBrain.planRegister(g, raw, dates, st, all)
            if (p.orders.isEmpty()) { out = p.note; return }
            val dao = AppDb.get(ctx).dao()
            val ids = withContext(Dispatchers.IO) {
                val before = dao.ordersNow().map { it.id }.toSet()
                dao.insertOrders(p.orders)
                dao.ordersNow().filter { it.id !in before }.map { it.id }
            }
            out = "✅ ${p.orders.size} سفارش ثبت شد.\n${p.note}"
            choices = listOf("↩ برگردان (حذف همین ${p.orders.size} سفارش)" to { vm.deleteMany(ids); out = "برگردانده شد؛ آن سفارش‌ها حذف شدند." })
        }

        fun cancelFlow(g: List<Order>) {
            val reg = g.filter { it.registered && !it.cancelled }
            val dates = AiBrain.parseDates(raw, today)
            fun key(o: Order) = Jal.base(o.month, o.day)?.key ?: 0
            val cands = (if (dates.isNotEmpty()) reg.filter { o -> dates.any { it.key == key(o) } } else reg.filter { key(it) >= today.key }).sortedBy { key(it) }
            when {
                cands.isEmpty() -> out = "سفارش ثبت‌شدهٔ قابل لغوی پیدا نشد" + if (dates.isNotEmpty()) " در تاریخ‌های گفته‌شده." else " (از امروز به بعد)."
                dates.isEmpty() && cands.map { key(it) }.distinct().size > 1 -> {
                    out = "این مشتری چند سفارش پیش‌رو دارد؛ کدام لغو شود؟"
                    choices = cands.take(8).map { o -> line(o) to { plan = Plan("لغو سفارش؟", line(o), old = o) { vm.cancelOrder(o) } } }
                }
                else -> plan = Plan("لغو ${cands.size} سفارش؟", cands.joinToString("\n\n") { line(it) }) { cands.forEach { vm.cancelOrder(it) } }
            }
        }

        fun pick(rows: List<Order>) {
            choices = emptyList()
            when (tool) {
                "update_order", "delete_order" -> {
                    out = "کدام ردیف؟"
                    choices = rows.map { o -> line(o) to { choices = emptyList(); change(o) } }
                }
                else -> out = rows.takeLast(10).joinToString("\n\n") { line(it) }
            }
        }

        suspend fun runFor(g: List<Order>) {
            lastIds = g.map { it.id }
            choices = emptyList()
            when (tool) {
                "customer_report" -> out = Analytics.reportGroups(listOf(g), st, today)
                "who_staff" -> out = Analytics.whoStaffGroups(listOf(g), st, today)
                "customer_info" -> out = AiBrain.customerInfo(listOf(g), s("field"), raw, st, today)
                "register_dates" -> registerFlow(g)
                "create_order" -> if (AiBrain.parseDates(raw, today).isNotEmpty()) registerFlow(g) else orderFor(g)
                "cancel_order" -> cancelFlow(g)
                else -> pick(g)
            }
        }

        val readOnly = tool in setOf("customer_report", "who_staff", "customer_info", "search_customer", "get_customer_orders")
        when {
            groups.size == 1 -> runFor(groups[0])
            readOnly && groups.size <= 3 -> {
                lastIds = groups[0].map { it.id }
                out = when (tool) {
                    "customer_report" -> Analytics.reportGroups(groups, st, today)
                    "who_staff" -> Analytics.whoStaffGroups(groups, st, today)
                    "customer_info" -> AiBrain.customerInfo(groups, s("field"), raw, st, today)
                    else -> groups.joinToString("\n\n") { g -> g.takeLast(6).joinToString("\n\n") { line(it) } }
                }
            }
            else -> {
                out = "چند مشتری مشابه پیدا شد؛ کدام؟"
                choices = groups.take(8).map { g -> "${g[0].customer} — ${g[0].address}" to { scope.launch { runFor(g); flush() }; Unit } }
            }
        }
    }

    fun send(text: String) {
        val msg = text.trim()
        if (msg.isEmpty() || busy) return
        val phones = mutableMapOf<String, String>()
        val safe = Regex("(\\+98|0)?\\d([ -]?\\d){7,11}").replace(fixDigits(msg)) { m ->
            "[PHONE_${phones.size + 1}]".also { phones[it] = m.value.replace(" ", "").replace("-", "") }
        }
        messages.add(ChatMsg(true, msg))
        userText = msg
        input = ""; busy = true; choices = emptyList(); plan = null; out = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { askAi(url, token, safe, Jal.today().toString(), AiMemory.context(ctx, vm.orders.value.firstOrNull { it.id in lastIds }?.customer ?: "")) }
            busy = false
            if (r.has("tool")) handle(r.getString("tool"), r.optJSONObject("args") ?: JSONObject(), phones)
            else out = r.optString("error").ifEmpty { r.optString("reply") }.ifEmpty { "متوجه نشدم." }
            flush()
        }
    }
    sendRef[0] = { t -> send(t) }

    val listState = rememberLazyListState()
    LaunchedEffect(messages.size, busy) {
        val last = messages.size - 1 + (if (busy) 1 else 0)
        if (last >= 0) listState.animateScrollToItem(last)
    }
    val suggestions = listOf("گزارش آذر", "مشتریان جانی", "حساب پاشایی", "گزارش ولی زاده", "پرسنل کار ولی زاده کیه؟")
    val canSend = !busy && input.isNotBlank()

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // ---------- هدر سرمه‌ای ----------
        Surface(color = Navy, shape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp), shadowElevation = 10.dp) {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) { RobotAvatar(42.dp) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(aiName, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text(if (busy) "در حال فکر کردن…" else "🟢 آنلاین؛ آمادهٔ پاسخ", color = RoseSoft, fontSize = 11.sp)
                }
                TextButton(onClick = { speakOn = !speakOn; prefs.edit().putBoolean("speak", speakOn).apply(); if (!speakOn) stopSpeech() }) { Text(if (speakOn) "🔊" else "🔇", color = Color.White) }
                TextButton(onClick = { arashOn = !arashOn; prefs.edit().putBoolean("arash", arashOn).apply(); toast(ctx, if (arashOn) "صدای آرش روشن شد" else "صدای گوشی فعال شد") }) { Text(if (arashOn) "آرش" else "📱", color = Color.White) }
                TextButton(onClick = { talkMode = !talkMode; prefs.edit().putBoolean("talk", talkMode).apply(); toast(ctx, if (talkMode) "حالت مکالمه: گفته‌ها خودکار ارسال و پاسخ‌ها خوانده می‌شود" else "حالت مکالمه خاموش شد") }) { Text(if (talkMode) "🎙✓" else "🎙", color = Color.White) }
                TextButton(onClick = { stopSpeech(); messages.clear() }) { Text("🧹", color = Color.White) }
                TextButton(onClick = { setup = !setup }) { Text("⚙", color = Color.White) }
            }
        }
        if (setup) Card(Modifier.fillMaxWidth().padding(12.dp), elevation = CardDefaults.cardElevation(6.dp)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CField(value = url, onValueChange = { url = it }, label = { Text("آدرس Worker") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = token, onValueChange = { token = it }, label = { Text("توکن برنامه") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Button(onClick = { saveAi(ctx, url, token); setup = false }) { Text("ذخیره") }
                Text("🧠 حافظه — اسم فعلی: $aiName" + AiMemory.aliases(ctx).filter { it != aiName }.takeLast(5).let { if (it.isEmpty()) "" else " | اسم‌های قبلی: ${it.joinToString("، ")}" } +
                    " | یادداشت‌ها: ${AiMemory.notes(ctx).size}", fontSize = 12.sp)
                OutlinedButton(onClick = { AiMemory.clear(ctx); aiName = AiMemory.name(ctx); toast(ctx, "حافظهٔ دستیار پاک شد") }) { Text("پاک‌کردن حافظه (اسم و یادداشت‌ها)") }
            }
        }
        // ---------- فضای مکالمه ----------
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            if (messages.isEmpty()) item {
                // کادر خوشامدگویی برجسته
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = Color.White, shadowElevation = 14.dp, border = BorderStroke(1.5.dp, RoseSoft)) {
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(104.dp).clip(CircleShape).background(Blush), contentAlignment = Alignment.Center) {
                            RobotAvatar(86.dp, head = Navy, face = Color(0xFF3A4C8F))
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("سلام! من $aiName هستم", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Navy)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "دستیار هوشمند انتخاب نیک. دربارهٔ مشتری‌ها، سفارش‌ها، پرسنل و حساب‌ها هرچه بخواهی بپرس یا بگو ثبتش کنم؛ تایپ کن یا با 🎤 حرف بزن.",
                            fontSize = 13.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            suggestions.forEach { sg ->
                                Surface(shape = RoundedCornerShape(50), color = Blush, modifier = Modifier.clickable { send(sg) }) {
                                    Text(sg, Modifier.padding(horizontal = 14.dp, vertical = 8.dp), color = Navy, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
            items(messages) { m ->
                if (m.user) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        Surface(shape = RoundedCornerShape(22.dp), color = Navy, shadowElevation = 3.dp) {
                            Text(m.text, Modifier.padding(horizontal = 16.dp, vertical = 11.dp).widthIn(max = 290.dp), color = Color.White)
                        }
                    }
                } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(Navy), contentAlignment = Alignment.Center) { RobotAvatar(28.dp) }
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (m.text.isNotEmpty()) Surface(shape = RoundedCornerShape(20.dp), color = Color.White, shadowElevation = 3.dp, border = BorderStroke(1.dp, Color(0xFFF6DCE8))) {
                            Text(m.text, Modifier.padding(14.dp))
                        }
                        if (m.live) m.choices.forEach { (label, act) ->
                            OutlinedButton(onClick = { m.live = false; act(); flush() }, modifier = Modifier.fillMaxWidth()) { Text(label) }
                        }
                        m.plan?.let { p ->
                            if (m.live) Card(Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(4.dp), border = BorderStroke(1.dp, RoseSoft)) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(p.title, style = MaterialTheme.typography.titleMedium, color = Navy)
                                    Text(p.info)
                                    Row {
                                        TextButton(onClick = { m.live = false; if (p.delete) sure = p else { done(p); flush() } }) { Text("تأیید") }
                                        TextButton(onClick = { m.live = false; plan = null; out = "لغو شد؛ چیزی تغییر نکرد."; flush() }) { Text("انصراف") }
                                    }
                                }
                            }
                        }
                        if (m.text.isNotEmpty()) Row {
                            TextButton(onClick = { speak(m.text) }) { Text("🔊") }
                            TextButton(onClick = { clip.setText(AnnotatedString(m.text)); toast(ctx, "کپی شد") }) { Text("📋") }
                        }
                    }
                }
            }
            if (busy) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(Navy), contentAlignment = Alignment.Center) { RobotAvatar(28.dp) }
                    Spacer(Modifier.width(8.dp))
                    Surface(shape = RoundedCornerShape(20.dp), color = Color.White, shadowElevation = 3.dp) { Text("…", Modifier.padding(horizontal = 18.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge) }
                }
            }
        }
        // ---------- کادر تایپ برجسته با میکروفون و ارسال ----------
        Surface(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), shape = RoundedCornerShape(34.dp),
            color = Color.White, shadowElevation = 18.dp, border = BorderStroke(1.5.dp, RoseSoft)
        ) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(Blush).clickable { listen() }, contentAlignment = Alignment.Center) { Text("🎤", fontSize = 21.sp) }
                TextField(
                    value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f), maxLines = 4,
                    placeholder = { Text("پیام بنویس یا بگو…") },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, disabledContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent
                    )
                )
                Box(
                    Modifier.size(46.dp).clip(CircleShape).background(if (canSend) Navy else Color(0xFFB9BDD1)).clickable(enabled = canSend) { send(input) },
                    contentAlignment = Alignment.Center
                ) { Text("↑", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
    sure?.let { p ->
        AlertDialog(onDismissRequest = { sure = null }, title = { Text("حذف قطعی؟") }, text = { Text("قابل بازگشت نیست.\n${p.info}") },
            confirmButton = { TextButton(onClick = { done(p); flush() }) { Text("بله، حذف شود", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { sure = null }) { Text("انصراف") } })
    }
}
