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
    var arashOn by remember { mutableStateOf(prefs.getBoolean("arash", true)) }   // صدای آرش؛ خاموش = صدای گوشی
    val messages = remember {
        mutableStateListOf(ChatMsg(false, "سلام! چه کمکی از من برمی‌آید؟\nمثلاً: «گزارش دربارهٔ ولی زاده کارخانه»، «پرسنل کار ولی زاده کارخانه کیه؟» یا «سفارش‌های احمدی را نشان بده».\nمی‌توانید با 🎤 هم بگویید."))
    }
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

    fun handle(tool: String, a: JSONObject, phones: Map<String, String>) {
        fun s(k: String): String {
            var v = a.optString(k).trim()
            phones.forEach { (p, n) -> v = v.replace(p, n) }
            return v
        }
        fun has(k: String) = s(k).isNotEmpty()
        if (tool == "request_call" || tool == "call_history") { out = "این مورد از صندوق دستیار (📥) انجام می‌شود."; return }
        val all = vm.orders.value
        if (tool == "customer_report" || tool == "who_staff") {
            val query = s("query").ifEmpty { s("name") }
            if (query.isEmpty()) { out = "نام مشتری را هم بگو."; return }
            val st = vm.staffMembers.value
            out = if (tool == "who_staff") Analytics.whoStaff(query, all, st, Jal.today()) else Analytics.report(query, all, st, Jal.today())
            return
        }

        if (tool == "generate_report") {
            val l = all.filter { !has("month") || it.month == fixDigits(s("month")) }
            val reg = l.filter { it.registered }
            out = "ردیف‌ها: ${l.size}\nثبت‌شده: ${reg.size}\nجمع مبلغ ثبت‌شده: ${money(reg.sumOf { it.amount })} ریال\nکنسل: ${l.count { it.cancelled }}\n" +
                reg.groupingBy { it.job.ifBlank { "نامشخص" } }.eachCount().entries.joinToString("\n") { "${it.key}: ${it.value}" }
            return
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

        val q = normSearch(s("query").ifEmpty { s("name") })
        if (q.isEmpty()) { out = "نام مشتری را هم بگو."; return }
        val groups = mutableListOf<MutableList<Order>>()
        all.filter { normSearch("${it.customer} ${it.address} ${it.mobile} ${it.landline}").contains(q) }.forEach { o ->
            groups.firstOrNull { sameCustomer(it[0], o) }?.add(o) ?: groups.add(mutableListOf(o))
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

        fun pick(rows: List<Order>) {
            choices = emptyList()
            when (tool) {
                "create_order" -> orderFor(rows)
                "cancel_order" -> {
                    out = "کدام سفارش لغو شود؟"
                    choices = rows.filter { it.registered }.map { o -> line(o) to {
                        choices = emptyList(); plan = Plan("لغو سفارش؟", line(o), old = o) { vm.cancelOrder(o) }
                    } }
                }
                "update_order", "delete_order" -> {
                    out = "کدام ردیف؟"
                    choices = rows.map { o -> line(o) to { choices = emptyList(); change(o) } }
                }
                else -> out = rows.joinToString("\n\n") { line(it) }
            }
        }

        when (groups.size) {
            0 -> out = "مشتری‌ای پیدا نشد."
            1 -> pick(groups[0])
            else -> { out = "چند مشتری پیدا شد؛ انتخاب کن:"; choices = groups.map { g -> "${g[0].customer}\n${g[0].address}" to { pick(g) } } }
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
        input = ""; busy = true; choices = emptyList(); plan = null; out = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { askAi(url, token, safe, Jal.today().toString()) }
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

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("🤖 دستیار", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { speakOn = !speakOn; prefs.edit().putBoolean("speak", speakOn).apply(); if (!speakOn) stopSpeech() }) { Text(if (speakOn) "🔊" else "🔇") }
            TextButton(onClick = { arashOn = !arashOn; prefs.edit().putBoolean("arash", arashOn).apply(); toast(ctx, if (arashOn) "صدای آرش روشن شد" else "صدای گوشی فعال شد") }) { Text(if (arashOn) "آرش" else "📱") }
            TextButton(onClick = { talkMode = !talkMode; prefs.edit().putBoolean("talk", talkMode).apply(); toast(ctx, if (talkMode) "حالت مکالمه: گفته‌ها خودکار ارسال و پاسخ‌ها خوانده می‌شود" else "حالت مکالمه خاموش شد") }) { Text(if (talkMode) "🎙✓" else "🎙") }
            TextButton(onClick = { stopSpeech(); while (messages.size > 1) messages.removeAt(messages.lastIndex) }) { Text("🧹") }
            TextButton(onClick = { setup = !setup }) { Text("⚙") }
        }
        if (setup) Column(Modifier.padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CField(value = url, onValueChange = { url = it }, label = { Text("آدرس Worker") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = token, onValueChange = { token = it }, label = { Text("توکن برنامه") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            Button(onClick = { saveAi(ctx, url, token); setup = false }) { Text("ذخیره") }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp), state = listState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(messages) { m ->
                if (m.user) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        Text(m.text, Modifier.clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 14.dp, vertical = 10.dp).widthIn(max = 300.dp))
                    }
                } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (m.text.isNotEmpty()) Text(m.text)
                    if (m.live) m.choices.forEach { (label, act) ->
                        OutlinedButton(onClick = { m.live = false; act(); flush() }, modifier = Modifier.fillMaxWidth()) { Text(label) }
                    }
                    m.plan?.let { p ->
                        if (m.live) Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text(p.title, style = MaterialTheme.typography.titleMedium)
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
            if (busy) item { Text("…", style = MaterialTheme.typography.titleLarge) }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(26.dp), maxLines = 4,
                placeholder = { Text("پیام بنویس یا بگو…") })
            FilledTonalIconButton(onClick = { listen() }) { Text("🎤") }
            FilledIconButton(onClick = { send(input) }, enabled = !busy && input.isNotBlank() && orders.size >= 0) { Text("↑") }
        }
    }
    sure?.let { p ->
        AlertDialog(onDismissRequest = { sure = null }, title = { Text("حذف قطعی؟") }, text = { Text("قابل بازگشت نیست.\n${p.info}") },
            confirmButton = { TextButton(onClick = { done(p); flush() }) { Text("بله، حذف شود", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { sure = null }) { Text("انصراف") } })
    }
}
