package ir.entekhabnik.mobile

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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

    fun deleteMany(ids: List<Long>) = viewModelScope.launch { ids.forEach { dao.deleteOrder(it) } }
    fun saveStaff(name: String, phone: String, oldName: String? = null) = viewModelScope.launch {
        val n = name.trim(); val p = normPhone(phone)
        if (n.isNotBlank() && p.matches(Regex("^09\\d{9}$"))) {
            if (oldName != null && oldName != n) dao.deleteStaff(oldName)
            dao.saveStaff(Staff(n, p))
        }
    }
    fun deleteStaff(name: String) = viewModelScope.launch { dao.deleteStaff(name) }
    fun clearRegistered() = viewModelScope.launch { dao.clearRegisteredOrders() }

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
        val changed = dao.cancelRegistered(o.id, Jal.today().toString())
        if (changed > 0 && removeTwinId != null && removeTwinId != o.id) dao.deleteOrder(removeTwinId)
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

    // ---------- ارسال پیامک خودکار ----------
    val sendLog = mutableStateListOf<String>()
    var sendRunning by mutableStateOf(false)
    var sendTotal by mutableIntStateOf(0)
    var sendIdx by mutableIntStateOf(0)
    private var queue = listOf<SendItem>()
    private var sendJob: Job? = null

    fun startSend(items: List<SendItem>) {
        queue = items; sendIdx = 0; sendTotal = items.size; sendLog.clear(); runSend()
    }

    fun resumeSend() { if (!sendRunning && sendIdx < queue.size) runSend() }
    fun stopSend() { sendJob?.cancel(); sendRunning = false }

    private fun runSend() {
        sendRunning = true
        sendJob = viewModelScope.launch {
            val sm = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java)
            else @Suppress("DEPRECATION") SmsManager.getDefault()
            while (sendIdx < queue.size) {
                val s = queue[sendIdx]
                try {
                    sm.sendMultipartTextMessage(s.number, null, sm.divideMessage(s.text), null, null)
                    dao.get(s.id)?.let { f ->
                        dao.updateOrder(f.copy(followDate = Jal.today().toString()))
                    }
                    if (s.mark.isNotEmpty()) set.markSent(s.mark)
                    sendLog.add("✓ ${s.name}")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    sendLog.add("✗ ${s.name}: ${e.message}")
                }
                sendIdx++
                if (sendIdx < queue.size) delay(set.delaySec.coerceAtLeast(5) * 1000L)
            }
            sendRunning = false
        }
    }

    // ---------- زمان‌بندی ارسال (WorkManager؛ حتی با برنامهٔ بسته اجرا می‌شود) ----------
    private val prefs get() = ctx.getSharedPreferences("enik", Context.MODE_PRIVATE)
    var schedCount by mutableIntStateOf(0)
    var schedAt by mutableLongStateOf(0L)

    fun refreshSched() {
        val n = try { JSONArray(prefs.getString("outbox", "[]") ?: "[]").length() } catch (e: Exception) { 0 }
        schedCount = n
        schedAt = if (n > 0) prefs.getLong("outboxAt", 0L) else 0L
    }

    fun scheduleSend(items: List<SendItem>, at: Long) {
        val arr = JSONArray()
        items.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("number", it.number).put("text", it.text)) }
        prefs.edit().putString("outbox", arr.toString()).putLong("outboxAt", at).apply()
        val req = OneTimeWorkRequestBuilder<SendWorker>()
            .setInitialDelay((at - System.currentTimeMillis()).coerceAtLeast(0L), TimeUnit.MILLISECONDS).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("enik-send", ExistingWorkPolicy.REPLACE, req)
        refreshSched()
    }

    fun cancelSched() {
        WorkManager.getInstance(ctx).cancelUniqueWork("enik-send")
        WorkManager.getInstance(ctx).cancelUniqueWork("enik-send-cont")
        prefs.edit().remove("outbox").remove("outboxAt").apply()
        refreshSched()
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
    fun exportXlsx(uri: Uri, msg: (String) -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        val text = try {
            val all = dao.ordersNow()
            val head = listOf<Any>("روز", "تاریخ", "مشتری", "آدرس", "مبلغ (ریال)", "ثابت", "موبایل", "پرسنل معرفی‌شده", "نوع کار", "توضیحات", "تاریخ")
            fun rows(reg: Boolean): List<List<Any>> =
                if (reg) listOf<List<Any>>(REG_HEAD) + all.filter { it.registered }.map { o ->
                    regRow(o).mapIndexed { i, v -> if ((i == 5 || i == 12) && v.isNotEmpty()) v.toLong() else v }
                }
                else listOf(head) + all.filter { !it.registered }.map { o ->
                    listOf<Any>(monthLabel(o), o.day, o.customer, o.address, o.amount, o.landline, o.mobile, o.staff, o.job, o.notes, o.followDate)
                }
            val sheets = listOf("سفارش‌ها" to rows(false), "ثبت‌شده‌ها" to rows(true))
            val hdr = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            ZipOutputStream(ctx.contentResolver.openOutputStream(uri)!!).use { z ->
                fun put(name: String, body: String) { z.putNextEntry(ZipEntry(name)); z.write(body.toByteArray(Charsets.UTF_8)); z.closeEntry() }
                put("[Content_Types].xml", hdr + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
                    sheets.indices.joinToString("") { "<Override PartName=\"/xl/worksheets/sheet${it + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" } + "</Types>")
                put("_rels/.rels", hdr + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>")
                put("xl/workbook.xml", hdr + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>" +
                    sheets.mapIndexed { i, s -> "<sheet name=\"${xml(s.first)}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") + "</sheets></workbook>")
                put("xl/_rels/workbook.xml.rels", hdr + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                    sheets.indices.joinToString("") { "<Relationship Id=\"rId${it + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet${it + 1}.xml\"/>" } + "</Relationships>")
                sheets.forEachIndexed { i, s -> put("xl/worksheets/sheet${i + 1}.xml", sheetXml(s.second)) }
            }
            "فایل Excel ذخیره شد"
        } catch (e: Exception) { "خطا: ${e.message}" }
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
            ctx.contentResolver.openOutputStream(uri)!!.bufferedWriter().use { it.write(JSONObject().put("orders", arr).toString()) }
            "پشتیبان ذخیره شد"
        } catch (e: Exception) { "خطا: ${e.message}" }
        withContext(Dispatchers.Main) { msg(text) }
    }

    fun restore(uri: Uri, msg: (String) -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        val text = try {
            val s = ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val arr = JSONObject(s).getJSONArray("orders")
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
            dao.clearOrders(); dao.insertOrders(list)
            "${list.size} سفارش بازیابی شد"
        } catch (e: Exception) { "خطا: ${e.message}" }
        withContext(Dispatchers.Main) { msg(text) }
    }

    fun clearAll() = viewModelScope.launch { dao.clearOrders() }
}
