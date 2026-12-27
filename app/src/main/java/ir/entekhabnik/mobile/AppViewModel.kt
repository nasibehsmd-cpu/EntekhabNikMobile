package ir.entekhabnik.mobile

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.compose.ui.graphics.Color
import ir.entekhabnik.mobile.ui.AccountsXlsx
import ir.entekhabnik.mobile.ui.MONTH_TINTS
import ir.entekhabnik.mobile.ui.SRow
import ir.entekhabnik.mobile.ui.SheetData
import ir.entekhabnik.mobile.ui.YELLOW
import ir.entekhabnik.mobile.ui.numc
import ir.entekhabnik.mobile.ui.txt
import androidx.lifecycle.viewModelScope
import androidx.room.InvalidationTracker
import androidx.room.withTransaction
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SendItem(val id: Long, val name: String, val number: String, val text: String, val mark: String = "")

fun smsStatus(s: String) = when (s) {
    "APPROVAL" -> "منتظر تأیید"; "QUEUED" -> "در صف"; "HELD" -> "متوقف"; "SENDING" -> "در حال ارسال"
    "SENT" -> "✓ تحویل به اپراتور"; "FAILED" -> "✗ ناموفق"; "UNKNOWN" -> "؟ نامشخص"; else -> "لغو شد"
}

private var codeJob: Job? = null

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app.applicationContext
    private val dao = AppDb.get(ctx).dao()
    val orders = dao.orders().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val replies = dao.replies().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val staffMembers = dao.staff().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val set = Settings(ctx)

    // پیام‌های «ثبت‌شده‌ها»
    val regSel = mutableStateMapOf<Long, Boolean>()
    var regMonth by mutableStateOf("")

    init { if (set.dayOn) enqueueDay() }

    private fun enqueueDay() {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "enik-daybefore", ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<DayBeforeWorker>(1, TimeUnit.HOURS).build()
        )
    }

    /** ارسال خودکار یک روز قبل از نظافت برای ثبت‌شده‌ها */
    fun setDayBefore(on: Boolean) {
        set.dayOn = on; set.save()
        if (on) enqueueDay() else WorkManager.getInstance(ctx).cancelUniqueWork("enik-daybefore")
    }

    // وضعیت صفحه‌ها: با رفتن از صفحه‌ای به صفحهٔ دیگر پاک نمی‌شود
    val ordFlt = arrayOf(OFlt(), OFlt())
    val callFlt = Flt()
    val smsFlt = Flt()
    val callSel = mutableStateMapOf<Long, Boolean>()
    val smsSel = mutableStateMapOf<Long, Boolean>()
    var callKey by mutableStateOf("")
    var smsKey by mutableStateOf("")
    var remindTab by mutableIntStateOf(0)
    var cStage by mutableIntStateOf(0)
    var cQueue by mutableStateOf(listOf<Long>())
    var cIdx by mutableIntStateOf(0)
    var cSim by mutableIntStateOf(0)
    var cNote by mutableStateOf("")
    var cNext by mutableStateOf("")
    /** پیش‌نویس جوابِ هر مشتری در صف تماس، تا با رفتن به قبلی/بعدی گم نشود */
    val cDrafts = mutableStateMapOf<Long, String>()
    /** جهت آخرین حرکت در صف (۱ = بعدی، -۱ = قبلی) برای رد شدن از مشتری‌های حذف‌شده */
    var cDir by mutableIntStateOf(1)

    /** توضیحات قبلی پاک می‌شود، متن جدید جایگزین می‌شود و ستون «تاریخ» آخر هم تاریخ شمسی امروز می‌شود */
    fun setNotes(id: Long, text: String) = viewModelScope.launch {
        val f = dao.get(id) ?: return@launch
        dao.updateOrder(f.copy(notes = text, followDate = Jal.today().toString()))
    }

    /** تغییر دلخواه یک سفارش (کد پیگیری، حساب، دریافت شد، تایم) */
    fun update(id: Long, f: (Order) -> Order) = viewModelScope.launch {
        val o = dao.get(id) ?: return@launch
        val changed = f(o)
        dao.updateOrder(if (changed.staff != o.staff || changed.month != o.month || changed.day != o.day) changed.copy(staffSmsSent = false) else changed)
    }

    fun setStatus(id: Long, status: String) = viewModelScope.launch {
        val f = dao.get(id) ?: return@launch
        dao.updateOrder(f.copy(status = status))
    }

    fun setNext(id: Long, next: String) = viewModelScope.launch {
        val f = dao.get(id) ?: return@launch
        dao.updateOrder(f.copy(nextDate = next))
    }

    // ---------- سفارش‌ها ----------
    fun importPaste(text: String, done: (Int, Int) -> Unit) {
        viewModelScope.launch {
            val out = mutableListOf<Order>()
            var skip = 0
            for (r in parseTsv(text)) {
                val x = r.map { it.trim() }
                fun c(i: Int) = x.getOrElse(i) { "" }
                if (c(0) == "روز" || c(2) == "مشتری") { skip++; continue }
                if (c(2).isEmpty() && c(3).isEmpty() && c(6).isEmpty()) { skip++; continue }
                val o = Order(
                    month = c(0), day = fixDigits(c(1)), customer = c(2), address = c(3),
                    amount = num(c(4)), landline = normPhone(c(5)), mobile = normPhone(c(6)),
                    staff = c(7), job = c(8), notes = c(9), followDate = fixDigits(c(10)),
                    status = c(11).ifEmpty { "باقی بماند" }
                )
                out.add(o)
            }
            dao.insertOrders(out)
            done(out.size, skip)
        }
    }

    /** چسباندن اکسل «ثبت‌شده‌ها» (۱۴ ستون: کد پیگیری، روز، تاریخ، مشتری، آدرس، مبلغ، ثابت، موبایل، پرسنل، نوع کار، تایم، توضیحات، حساب، دریافت شد) */
    fun importRegistered(text: String, month: String, done: (Int, Int) -> Unit) {
        viewModelScope.launch {
            val out = mutableListOf<Order>()
            var skip = 0
            for (r in parseTsv(text)) {
                val x = r.map { it.trim() }
                fun c(i: Int) = x.getOrElse(i) { "" }
                if (c(0) == "کد پیگیری" || c(3) == "مشتری") { skip++; continue }
                if (c(3).isEmpty() && c(4).isEmpty() && c(7).isEmpty()) { skip++; continue }
                val o = Order(
                    month = month, day = fixDigits(c(2)), customer = c(3), address = c(4), amount = num(c(5)),
                    landline = normPhone(c(6)), mobile = normPhone(c(7)), staff = c(8), job = c(9), time = c(10),
                    notes = c(11), account = num(c(12)), received = c(13), code = c(0), registered = true
                )
                out.add(o)
            }
            dao.insertOrders(out)
            done(out.size, skip)
        }
    }

    fun addOrdersBulk(list: List<Order>) = viewModelScope.launch { dao.insertOrders(list) }
    fun deleteMany(ids: List<Long>) = viewModelScope.launch { ids.forEach { dao.deleteOrder(it) } }
    fun saveStaff(s: Staff, oldName: String? = null) = viewModelScope.launch {
        val old = oldName?.let { n -> dao.staffNow().firstOrNull { it.name == n } }
        if (oldName != null && oldName != s.name) dao.deleteStaff(oldName)
        dao.saveStaff(s)
        // با عوض‌شدن کد پیگیری، ردیف‌های ثبت‌شده‌ای که کد قبلی را داشتند هم عوض می‌شوند؛ جای خالی‌ها خودکار پر می‌شود
        if (old != null && old.trackCode.isNotBlank() && s.trackCode.isNotBlank() && old.trackCode != s.trackCode) dao.replaceCode(old.trackCode, s.trackCode)
        StaffCodes.fill(ctx)
        AcctMsg.scheduleNext(ctx)
    }
    fun deleteStaff(name: String) = viewModelScope.launch { dao.deleteStaff(name) }
    fun clearRegistered() = viewModelScope.launch { dao.clearRegisteredOrders() }

    /** فقط ثبت‌شده‌های همان ماه (مثلاً «دی 1405») پاک می‌شود؛ ماه‌های دیگر دست‌نخورده می‌مانند */
    fun clearRegisteredMonth(label: String, done: (Int) -> Unit) = viewModelScope.launch {
        val ids = dao.ordersNow().filter { it.registered && monthLabel(it) == label }.map { it.id }
        ids.forEach { dao.deleteOrder(it) }
        done(ids.size)
    }

    /** پیام «همهٔ کارهای فردا» برای هر پرسنل (دستی)؛ هر پرسنل یک پیام */
    fun sendStaffDigest(list: List<Digest>) = viewModelScope.launch {
        list.forEach { g ->
            dao.addSms(Outbox(phone = normPhone(g.staff.phone), name = g.staff.name, text = g.text, kind = "STAFF_DAY", dedupe = uniq("staffday|${g.staff.name}"),
                guard = "ids:" + g.orders.joinToString(",") { it.id.toString() }))
        }
        kickOutbox(ctx)
    }

    /** اگر متنی داده شود جایگزین توضیحات قبلی می‌شود؛ ستون «تاریخ» آخر هم تاریخ شمسی امروز می‌شود */
    fun addNote(o: Order, text: String, status: String? = null, next: String? = null) = viewModelScope.launch {
        val f = dao.get(o.id) ?: return@launch
        dao.updateOrder(
            f.copy(
                notes = if (text.isBlank()) f.notes else text, followDate = Jal.today().toString(),
                status = status ?: f.status, nextDate = next ?: f.nextDate
            )
        )
    }

    /** سفارش از بخش «سفارش‌ها» به «ثبت‌شده‌ها» می‌رود */
    fun register(o: Order, r: RegData) = viewModelScope.launch {
        val f = dao.get(o.id) ?: return@launch
        dao.updateOrder(
            f.copy(
                registered = true, cancelled = false, staffSmsSent = false, month = "${MONTHS[r.date.m - 1]} ${r.date.y}", day = r.date.d.toString(),
                customer = r.customer.ifBlank { f.customer }, address = r.address,
                amount = r.amount, staff = r.staff, job = r.job, time = r.time, account = if (r.account != 0L) r.account else f.account, followDate = Jal.today().toString(),
                nextDate = "", status = "باقی بماند",
                notes = if (r.note.isBlank()) f.notes else r.note
            )
        )
    }

    /** برگرداندن از «ثبت‌شده‌ها» و حذف ردیف‌های همان کار از حساب پرسنل؛ done تعداد ردیف حذف‌شدهٔ حساب را می‌گیرد */
    fun unregisterWithLedger(o: Order, done: (Int) -> Unit) = viewModelScope.launch {
        val n = Ledger.removeOrderRows(ctx, o)
        val f = dao.get(o.id)
        if (f != null) dao.updateOrder(f.copy(registered = false, cancelled = false))
        done(n)
    }

    fun unregister(o: Order) = viewModelScope.launch {
        val f = dao.get(o.id) ?: return@launch
        dao.updateOrder(f.copy(registered = false, cancelled = false))
    }

    /**
     * لغو سفارش ثبت‌شده: همان ردیف (بدون ساخت ردیف جدید) از «ثبت‌شده‌ها» خارج می‌شود و در «سفارش‌ها» با «آذر کنسل» می‌آید.
     * با یک دستور SQL اتمیک انجام می‌شود؛ اگر کاربر دوباره لغو را بزند هیچ اتفاقی نمی‌افتد.
     * removeTwinId: ردیف قدیمیِ همان مشتری در «سفارش‌ها» که کاربر خودش خواسته حذف شود (هرگز خودکار حذف نمی‌شود).
     */
    fun cancelOrder(o: Order, removeTwinId: Long? = null) = viewModelScope.launch {
        val info = Orders.cancel(ctx, o.id)
        if (info != null && removeTwinId != null && removeTwinId != o.id) dao.deleteOrder(removeTwinId)
    }

    /** ثبت مشتری جدید در «سفارش‌ها» (ردیف تازه؛ چیزی جابه‌جا یا حذف نمی‌شود) */
    fun addCustomer(o: Order) = viewModelScope.launch { dao.insertOrders(listOf(o)) }

    /** ثبت یک ردیف تازه در «ثبت‌شده‌ها» (آدرس جدید)؛ جای نمایشش با تاریخ‌اش تعیین می‌شود نه انتهای فهرست */
    fun addRegistered(o: Order) = viewModelScope.launch { dao.insertOrders(listOf(o)) }

    /**
     * ثبت سفارش برای مشتریِ «سفارش‌ها»: همان ردیف از «سفارش‌ها» خارج و در «ثبت‌شده‌ها» ثبت می‌شود
     * (ردیف جدید در سفارش‌ها ساخته نمی‌شود؛ چیزی حذف نمی‌شود؛ سفارش‌های دیگر همان مشتری دست‌نخورده می‌مانند؛ تکرار آن اثری ندارد).
     */
    fun moveToRegistered(srcId: Long, order: Order) = viewModelScope.launch {
        val f = dao.get(srcId) ?: return@launch
        if (f.registered) return@launch
        dao.updateOrder(
            f.copy(
                registered = true, cancelled = false, staffSmsSent = false, month = order.month, day = order.day,
                customer = order.customer.ifBlank { f.customer }, address = order.address,
                amount = order.amount, staff = order.staff, job = order.job, time = order.time,
                notes = if (order.notes.isBlank()) f.notes else order.notes,
                followDate = Jal.today().toString(), nextDate = "", status = order.status
            )
        )
    }

    fun delete(o: Order) = viewModelScope.launch { dao.deleteOrder(o.id) }
    fun handleReply(r: Reply) = viewModelScope.launch { dao.handleReply(r.id) }

    // ---------- ارسال پیامک (همه از صف Outbox) ----------
    val outbox = dao.outbox().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val commands = dao.commands().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val tasks = dao.tasks().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val sendLog = mutableStateListOf<String>()
    var sendRunning by mutableStateOf(false)
    var sendTotal by mutableIntStateOf(0)
    var sendIdx by mutableIntStateOf(0)
    private var batch = ""
    var schedCount by mutableIntStateOf(0)
    var schedAt by mutableLongStateOf(0L)

    private suspend fun enqueue(items: List<SendItem>, key: String, at: Long) {
        items.forEachIndexed { i, s ->
            val g = dao.get(s.id)?.let { orderGuard(it) } ?: ""
            dao.addSms(Outbox(phone = s.number, name = s.name, text = s.text, kind = "CUSTOMER", dedupe = "$key|$i",
                orderId = s.id, guard = g, mark = s.mark, sendAt = at))
        }
        kickOutbox(ctx)
    }

    private fun watch() = viewModelScope.launch {
        outbox.collect { all ->
            val now = System.currentTimeMillis()
            val later = all.filter { it.status == "QUEUED" && it.sendAt > now && it.dedupe.startsWith("sched") }
            schedCount = later.size; schedAt = later.minOfOrNull { it.sendAt } ?: 0L
            if (batch.isEmpty()) return@collect
            val mine = all.filter { it.dedupe.startsWith("$batch|") }.sortedBy { it.id }
            sendTotal = mine.size
            sendIdx = mine.count { it.status !in setOf("QUEUED", "HELD") }
            sendRunning = mine.any { it.status == "QUEUED" }
            sendLog.clear()
            sendLog.addAll(mine.filter { it.status !in setOf("QUEUED", "HELD") }.map { "${smsStatus(it.status)} ${it.name}" })
        }
    }

    fun startSend(items: List<SendItem>) = viewModelScope.launch { batch = uniq("now"); enqueue(items, batch, 0) }
    fun scheduleSend(items: List<SendItem>, at: Long) = viewModelScope.launch { enqueue(items, uniq("sched"), at) }
    fun stopSend() = viewModelScope.launch { outbox.value.filter { it.dedupe.startsWith("$batch|") }.forEach { dao.move(it.id, "QUEUED", "HELD") } }
    fun resumeSend() = viewModelScope.launch {
        outbox.value.filter { it.dedupe.startsWith("$batch|") }.forEach { dao.move(it.id, "HELD", "QUEUED") }
        kickOutbox(ctx)
    }
    fun refreshSched() {}
    fun cancelSched() = viewModelScope.launch {
        outbox.value.filter { it.dedupe.startsWith("sched") }.forEach { dao.move(it.id, "QUEUED", "CANCELLED") }
    }

    /** تأیید ارسال فقط از داخل برنامه */
    fun approve(ids: List<Long>) = viewModelScope.launch { ids.forEach { dao.move(it, "APPROVAL", "QUEUED") }; kickOutbox(ctx) }
    fun reject(ids: List<Long>) = viewModelScope.launch { ids.forEach { dao.move(it, "APPROVAL", "CANCELLED") } }
    fun retrySms(id: Long) = viewModelScope.launch {
        dao.move(id, "FAILED", "QUEUED"); dao.move(id, "UNKNOWN", "QUEUED"); kickOutbox(ctx)
    }

    init {
        watch(); kickOutbox(ctx)
        UndoManager.start(ctx)
        AcctMsg.scheduleNext(ctx)
        // کد پیگیری پرسنل خودکار در ثبت‌شده‌ها پر می‌شود (بعد از هر تغییر سفارش یا پرسنل)
        AppDb.get(ctx).invalidationTracker.addObserver(object : InvalidationTracker.Observer("orders", "staff") {
            override fun onInvalidated(tables: Set<String>) {
                codeJob?.cancel()
                codeJob = viewModelScope.launch(Dispatchers.IO) { delay(700); StaffCodes.fill(ctx) }
            }
        })
        viewModelScope.launch { Ledger.sync(ctx) }
        Ledger.scheduleNext(ctx)
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("enik-ledger-1h", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<LedgerWorker>(1, TimeUnit.HOURS).build())
    }

    // ---------- دستیار ----------
    fun runHeld(cmd: Command) = viewModelScope.launch {
        dao.updateCommand(cmd.copy(status = "NEW", data = "forced")); Commands.process(ctx)
    }

    fun approveTrial(cmd: Command) = viewModelScope.launch {
        dao.updateCommand(cmd.copy(status = "NEW", data = "approved")); Commands.process(ctx)
    }

    fun callStarted(t: CallTask) = viewModelScope.launch { dao.updateTask(t.copy(calledAt = System.currentTimeMillis())) }

    fun callResult(t: CallTask, result: String, answered: Boolean) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        dao.updateTask(t.copy(status = if (answered) "DONE" else "FOLLOWUP", result = result, calledAt = if (t.calledAt > 0) t.calledAt else now, doneAt = now))
    }

    /** نتیجهٔ تماس‌های صف تماس هم در سابقه ثبت می‌شود */
    fun logCall(o: Order, result: String) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        dao.addTask(CallTask(phone = callNumber(o), customer = o.customer, note = "صف تماس", urgent = false,
            status = if (result == "پاسخ نداد") "FOLLOWUP" else "DONE", result = result, created = now, calledAt = now, doneAt = now))
    }

    /** تبدیل درخواست تماس به سفارش؛ اگر اطلاعات کافی نباشد متن سؤال برمی‌گردد */
    fun orderFromCall(t: CallTask, result: String, done: (String) -> Unit) = viewModelScope.launch {
        val o = dao.ordersNow().filter { normPhone(it.mobile) == t.phone || normPhone(it.landline) == t.phone }.maxByOrNull { it.id }
        if (o == null) { done("این شماره مشتری ثبت‌شده نیست؛ اول مشتری را ثبت کنید."); return@launch }
        val out = CommandEngine(ctx).run("register", "ثبت", result, Jal.today(), o.id)
        if (out.status == "DONE") {
            dao.updateTask(t.copy(status = "DONE", result = result, doneAt = System.currentTimeMillis()))
            Commands.report(ctx, out.reply)
        }
        done(out.reply)
    }

    // ---------- آب‌وهوا (Open-Meteo، بدون کلید) ----------
    var weather by mutableStateOf("")

    fun loadWeather() {
        val city = set.city.trim()
        if (city.isEmpty()) { weather = "نام شهر را در ⚙️ تنظیمات وارد کن."; return }
        viewModelScope.launch {
            weather = "در حال دریافت…"
            weather = withContext(Dispatchers.IO) {
                try {
                    val g = JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?name=" + URLEncoder.encode(city, "UTF-8") + "&count=1&language=fa"))
                    val r = g.optJSONArray("results")
                    if (r == null || r.length() == 0) "شهر پیدا نشد"
                    else {
                        val p = r.getJSONObject(0)
                        val w = JSONObject(get("https://api.open-meteo.com/v1/forecast?latitude=${p.getDouble("latitude")}&longitude=${p.getDouble("longitude")}&current=temperature_2m&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=4"))
                        val d = w.getJSONObject("daily")
                        val t = d.getJSONArray("time"); val mx = d.getJSONArray("temperature_2m_max")
                        val mn = d.getJSONArray("temperature_2m_min"); val pr = d.getJSONArray("precipitation_probability_max")
                        val sb = StringBuilder("$city — الان ${w.getJSONObject("current").getDouble("temperature_2m")}°\n")
                        for (i in 0 until t.length()) sb.append("${t.getString(i)}: ${mn.getDouble(i)}° تا ${mx.getDouble(i)}° | بارش ${pr.optInt(i)}٪\n")
                        sb.toString().trim()
                    }
                } catch (e: Exception) {
                    "دریافت نشد (اینترنت را بررسی کن)"
                }
            }
        }
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    // ---------- خروجی و پشتیبان ----------
    private fun csv(s: String) = "\"" + s.replace("\"", "\"\"") + "\""

    fun exportCsv(uri: Uri, msg: (String) -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        val text = try {
            val all = dao.ordersNow()
            ctx.contentResolver.openOutputStream(uri)!!.bufferedWriter().use { w ->
                w.write("\uFEFF")
                w.write("روز,تاریخ,مشتری,آدرس,مبلغ (ریال),ثابت,موبایل,پرسنل معرفی‌شده,نوع کار,توضیحات,تاریخ,بخش,ساعت,کد پیگیری,حساب,دریافت شد\n")
                for (o in all) w.write(
                    listOf(monthLabel(o), o.day, o.customer, o.address, o.amount.toString(), o.landline, o.mobile, o.staff, o.job, o.notes, o.followDate, if (o.registered) "ثبت‌شده" else if (o.cancelled) "کنسل" else "سفارش", o.time, o.code, o.account.toString(), o.received)
                        .joinToString(",") { csv(it) } + "\n"
                )
            }
            "فایل CSV ذخیره شد"
        } catch (e: Exception) { "خطا: ${e.message}" }
        withContext(Dispatchers.Main) { msg(text) }
    }

    private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun sheetXml(rows: List<List<Any>>): String {
        val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetViews><sheetView rightToLeft=\"1\" workbookViewId=\"0\"/></sheetViews><sheetData>")
        rows.forEachIndexed { r, row ->
            sb.append("<row r=\"${r + 1}\">")
            row.forEachIndexed { c, v ->
                val ref = "${'A' + c}${r + 1}"
                if (v is Long) sb.append("<c r=\"$ref\"><v>$v</v></c>")
                else sb.append("<c r=\"$ref\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${xml(v.toString())}</t></is></c>")
            }
            sb.append("</row>")
        }
        return sb.append("</sheetData></worksheet>").toString()
    }

    /** فایل واقعی Excel (.xlsx) با دو صفحه: سفارش‌ها و ثبت‌شده‌ها */
    /**
     * خروجی اکسل کامل و قابل ویرایش (با سبک و فهرست استاندارد):
     * «ثبت‌شده‌ها» مثل فایل اکسل خودتان یک برگه برای هر ماه با ردیف عنوان زرد و رنگ ماه است و دوباره با
     * «ثبت‌شده‌ها ← 📥 ورود همهٔ ماه‌ها (اکسل)» به برنامه برمی‌گردد؛ برگهٔ «سفارش‌ها» هم هست.
     */
    fun exportXlsx(uri: Uri, msg: (String) -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        val text = try {
            val all = dao.ordersNow()
            val info = RegSheets.load(ctx)
            fun tint(label: String): Color =
                info.firstOrNull { it.label == label }?.color?.takeIf { it != 0 }?.let { Color(it) }
                    ?: MONTH_TINTS[((Jal.base(label, "1")?.m ?: 1) - 1).coerceIn(0, 11)]
            val labels = (all.filter { it.registered }.map { monthLabel(it) } + info.map { it.label }).distinct()
                .sortedBy { Jal.base(it, "1")?.key ?: 0 }
            val widths = listOf(95, 55, 55, 150, 230, 95, 95, 100, 150, 90, 60, 200, 95, 80)
            val sheets = mutableListOf<Pair<String, SheetData>>()
            for (label in labels) {
                val color = tint(label)
                val rows = mutableListOf(SRow(REG_HEAD.map { txt(it, true, YELLOW) }))
                all.filter { it.registered && monthLabel(it) == label }
                    .sortedWith(compareBy({ Jal.base(it.month, it.day)?.key ?: 0 }, { it.id }))
                    .forEach { o ->
                        rows.add(SRow(regRow(o).mapIndexed { i, v -> if ((i == 5 || i == 12) && v.toLongOrNull() != null) numc(v.toLong()) else txt(v) }, color))
                    }
                // اگر دو سال همنام باشند نام برگه با سال می‌آید
                val name = label.substringBefore(' ').takeIf { n -> labels.count { it.startsWith("$n ") } == 1 } ?: label
                sheets.add(name to SheetData(listOf("A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M", "N"), widths, rows, tab = color, freeze = true))
            }
            val head = listOf("ماه", "روز", "مشتری", "آدرس", "مبلغ (ریال)", "ثابت", "موبایل", "پرسنل معرفی‌شده", "نوع کار", "توضیحات", "تاریخ پیگیری")
            val leadRows = mutableListOf(SRow(head.map { txt(it, true, YELLOW) }))
            all.filter { !it.registered }.forEach { o ->
                leadRows.add(SRow(listOf(txt(monthLabel(o)), txt(o.day), txt(o.customer), txt(o.address), numc(o.amount), txt(o.landline), txt(o.mobile),
                    txt(o.staff), txt(o.job), txt(o.notes), txt(o.followDate))))
            }
            sheets.add("سفارش‌ها" to SheetData(listOf("A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K"), listOf(95, 55, 150, 230, 95, 95, 95, 150, 90, 200, 95), leadRows, freeze = true))
            ctx.contentResolver.openOutputStream(uri)!!.use { AccountsXlsx.write(it, sheets) }
            "اکسل ذخیره شد (${labels.size} برگهٔ ماهانه + سفارش‌ها)؛ در اکسل کاملاً قابل ویرایش است"
        } catch (e: Exception) { "خطا در ذخیره: ${e.message}" }
        withContext(Dispatchers.Main) { msg(text) }
    }

    fun backup(uri: Uri, msg: (String) -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        val text = try {
            val arr = JSONArray()
            for (o in dao.ordersNow()) arr.put(
                JSONObject().put("id", o.id).put("month", o.month).put("day", o.day).put("customer", o.customer)
                    .put("address", o.address).put("amount", o.amount).put("landline", o.landline).put("mobile", o.mobile)
                    .put("staff", o.staff).put("job", o.job).put("notes", o.notes).put("followDate", o.followDate)
                    .put("status", o.status).put("nextDate", o.nextDate).put("registered", o.registered).put("time", o.time).put("code", o.code).put("account", o.account).put("received", o.received).put("cancelled", o.cancelled)
            )
            val root = JSONObject().put("orders", arr)
            root.put("staff", JSONArray(dao.staffNow().map { JSONObject().put("name", it.name).put("phone", it.phone).put("first", it.firstName).put("last", it.lastName).put("active", it.active).put("remind", it.remind).put("acct", it.acctMsg).put("code", it.trackCode) }))
            root.put("replies", JSONArray(dao.repliesNow().map { JSONObject().put("phone", it.phone).put("text", it.text).put("time", it.time).put("handled", it.handled) }))
            root.put("tasks", JSONArray(dao.tasksNow().map { JSONObject().put("phone", it.phone).put("customer", it.customer).put("note", it.note).put("urgent", it.urgent).put("status", it.status).put("result", it.result).put("created", it.created).put("calledAt", it.calledAt).put("doneAt", it.doneAt) }))
            val ledger = AppDb.get(ctx).ledger()
            root.put("accounts", JSONArray(ledger.peopleNow().map { JSONObject().put("name", it.name).put("kind", it.kind).put("percent", it.percent) }))
            root.put("entries", JSONArray(ledger.rowsNow().map { JSONObject().put("person", it.person).put("kind", it.kind).put("date", it.date).put("month", it.month).put("customer", it.customer).put("address", it.address).put("amount", it.amount).put("commission", it.commission).put("percent", it.percent).put("mobile", it.mobile).put("landline", it.landline).put("note", it.note).put("link", it.link).put("imported", it.imported).put("color", it.color) }))
            for (file in listOf("enik", "enik-cmd", "enik-ai-mem")) {
                val j = JSONObject()
                ctx.getSharedPreferences(file, 0).all.forEach { (k, v) ->
                    if (k != "outbox" && k != "outboxAt") j.put(k, if (v is Set<*>) JSONArray(v.toList()) else v)
                }
                root.put("prefs:$file", j)
            }
            ctx.contentResolver.openOutputStream(uri)!!.bufferedWriter().use { it.write(root.toString()) }
            "پشتیبان ذخیره شد"
        } catch (e: Exception) { "خطا: ${e.message}" }
        withContext(Dispatchers.Main) { msg(text) }
    }

    fun restore(uri: Uri, msg: (String) -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        val text = try {
            val s = ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val root = JSONObject(s)
            val arr = root.getJSONArray("orders")
            val list = (0 until arr.length()).map { i ->
                val j = arr.getJSONObject(i)
                Order(
                    id = j.getLong("id"), month = j.optString("month"), day = j.optString("day"), customer = j.optString("customer"),
                    address = j.optString("address"), amount = j.optLong("amount"), landline = j.optString("landline"),
                    mobile = j.optString("mobile"), staff = j.optString("staff"), job = j.optString("job"),
                    notes = j.optString("notes"), followDate = j.optString("followDate"), status = j.optString("status", "باقی بماند"),
                    nextDate = j.optString("nextDate"), registered = j.optBoolean("registered"), time = j.optString("time"),
                    code = j.optString("code"), account = j.optLong("account"), received = j.optString("received"), cancelled = j.optBoolean("cancelled")
                )
            }
            fun items(key: String) = root.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            AppDb.get(ctx).withTransaction {
                dao.clearOrders(); dao.insertOrders(list)
                items("staff")?.let { l ->
                    dao.clearStaff()
                    l.forEach { dao.saveStaff(Staff(it.getString("name"), it.optString("phone"), it.optString("first"), it.optString("last"), it.optBoolean("active", true), it.optBoolean("remind"), it.optBoolean("acct"), it.optString("code"))) }
                }
                val ledger = AppDb.get(ctx).ledger()
                items("accounts")?.let { l ->
                    ledger.clearPeople()
                    l.forEach { ledger.addPerson(Account(it.getString("name"), it.getString("kind"), it.optInt("percent", 25))) }
                }
                items("entries")?.let { l ->
                    ledger.clearRows()
                    l.forEach { ledger.add(Entry(person = it.getString("person"), kind = it.getString("kind"), date = it.optString("date"), month = it.optString("month"), customer = it.optString("customer"), address = it.optString("address"), amount = it.optLong("amount"), commission = it.optLong("commission"), percent = it.optInt("percent", 25), mobile = it.optString("mobile"), landline = it.optString("landline"), note = it.optString("note"), link = it.optString("link"), imported = it.optBoolean("imported"), color = it.optInt("color"))) }
                }
                items("replies")?.let { l ->
                    dao.clearReplies()
                    l.forEach { dao.insertReply(Reply(phone = it.getString("phone"), text = it.getString("text"), time = it.getLong("time"), handled = it.optBoolean("handled"))) }
                }
                items("tasks")?.let { l ->
                    dao.clearTasks()
                    l.forEach { dao.addTask(CallTask(phone = it.getString("phone"), customer = it.optString("customer"), note = it.optString("note"), urgent = it.optBoolean("urgent"), status = it.optString("status", "OPEN"), result = it.optString("result"), created = it.optLong("created"), calledAt = it.optLong("calledAt"), doneAt = it.optLong("doneAt"))) }
                }
            }
            for (file in listOf("enik", "enik-cmd", "enik-ai-mem")) root.optJSONObject("prefs:$file")?.let { j ->
                val e = ctx.getSharedPreferences(file, 0).edit()
                for (k in j.keys()) when (val v = j.get(k)) {
                    is Boolean -> e.putBoolean(k, v)
                    is Int -> e.putInt(k, v)
                    is Long -> e.putLong(k, v)
                    is String -> e.putString(k, v)
                    is JSONArray -> e.putStringSet(k, (0 until v.length()).map { v.getString(it) }.toSet())
                }
                e.apply()
            }
            "${list.size} سفارش بازیابی شد؛ برنامه را ببندید و دوباره باز کنید"
        } catch (e: Exception) { "خطا: ${e.message}" }
        withContext(Dispatchers.Main) { msg(text) }
    }

    fun clearAll() = viewModelScope.launch { dao.clearOrders() }
}
