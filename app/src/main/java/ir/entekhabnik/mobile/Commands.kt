package ir.entekhabnik.mobile

import android.content.Context
import androidx.room.withTransaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ir.entekhabnik.mobile.ui.askAi
import ir.entekhabnik.mobile.ui.loadAi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class AssistantCfg(c: Context) {
    private val sp = c.getSharedPreferences("enik-cmd", 0)
    var enabled: Boolean get() = sp.getBoolean("on", false); set(v) { sp.edit().putBoolean("on", v).apply() }
    var trial: Boolean get() = sp.getBoolean("trial", true); set(v) { sp.edit().putBoolean("trial", v).apply() }
    var manager: String get() = sp.getString("phone", "") ?: ""; set(v) { sp.edit().putString("phone", normPhone(v)).apply() }
    var pin: String get() = sp.getString("pin", "") ?: ""; set(v) { sp.edit().putString("pin", fixDigits(v).trim()).apply() }
    var introduced: Boolean get() = sp.getBoolean("intro", false); set(v) { sp.edit().putBoolean("intro", v).apply() }
}

object Commands {
    private val HISTORY = Regex("زنگ زدی|تماس گرفتی|زنگ زدین|تماس گرفتید")
    private val CALL = Regex("زنگ|تماس")

    /** پاسخ به همکار؛ بار اول دستیار خودش را معرفی می‌کند */
    suspend fun report(c: Context, text: String) {
        val cfg = AssistantCfg(c)
        if (cfg.manager.isEmpty()) return
        val head = if (cfg.introduced) "دستیار خانم صمدی: " else "سلام آقای روحی.\nمن دستیار شخصی خانم صمدی هستم.\n"
        cfg.introduced = true
        AppDb.get(c).dao().addSms(Outbox(phone = cfg.manager, name = "آقای روحی", text = head + text, kind = "REPORT", dedupe = uniq("report")))
        kickOutbox(c)
    }

    suspend fun receive(c: Context, raw: String, time: Long) {
        val cfg = AssistantCfg(c)
        val dao = AppDb.get(c).dao()
        var text = raw.trim()
        var status = "NEW"
        if (cfg.pin.isNotEmpty()) {
            val t = fixDigits(text)
            if (t.startsWith(cfg.pin)) text = t.removePrefix(cfg.pin).trim() else status = "IGNORED"
        }
        val id = dao.addCommand(Command(dedupe = "${cfg.manager}|$time|${raw.hashCode()}", text = text, time = time, status = status,
            result = if (status == "IGNORED") "رمز درست نبود" else ""))
        if (id <= 0) return
        if (status == "IGNORED") { notifyUser(c, "پیام همکار بدون رمز", "اجرا نشد."); return }
        // تماس فوری به اینترنت و مدل نیاز ندارد
        val phone = findPhone(text)
        if (!cfg.trial && phone.isNotEmpty() && CALL.containsMatchIn(text) && !HISTORY.containsMatchIn(text)) {
            urgent(c, dao.command(id) ?: return, phone)
            return
        }
        process(c)
    }

    /** درخواست تماس فوری: ثبت، اعلان روی گوشی و گزارش به همکار */
    suspend fun urgent(c: Context, cmd: Command, phone: String) {
        val dao = AppDb.get(c).dao()
        val name = dao.ordersNow().lastOrNull { normPhone(it.mobile) == phone || normPhone(it.landline) == phone }?.customer ?: ""
        if (dao.tasksNow().none { it.phone == phone && it.status != "DONE" })
            dao.addTask(CallTask(phone = phone, customer = name, note = cmd.text, urgent = true, created = cmd.time))
        dao.updateCommand(cmd.copy(status = "DONE", intent = "call", data = "", result = "درخواست تماس ثبت شد"))
        notifyUser(c, "📞 تماس فوری", "$name $phone\n${cmd.text}")
        report(c, "درخواست تماس با شماره $phone دریافت و برای خانم صمدی ثبت شد.")
    }

    fun process(c: Context) {
        WorkManager.getInstance(c).enqueueUniqueWork(
            "enik-cmd", ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<CommandWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 1, TimeUnit.MINUTES).build()
        )
    }

    /** پاسخ فقط از روی درخواست‌های تماس ثبت‌شده؛ مدل دخالتی ندارد */
    suspend fun history(c: Context, text: String): String {
        val dao = AppDb.get(c).dao()
        val rows = matchRows(text, dao.ordersNow())
        val phones = rows.flatMap { listOf(normPhone(it.mobile), normPhone(it.landline)) }.plus(findPhone(text)).filter { it.isNotEmpty() }.toSet()
        if (rows.map { normPhone(it.mobile).ifEmpty { it.customer } }.distinct().size > 1) return "چند مشتری با این نام هست؛ نام و آدرس یا شماره را بنویس."
        val t = dao.tasksNow().firstOrNull { it.phone.isNotEmpty() && it.phone in phones } ?: return "تماسی برای این مشتری ثبت نشده است."
        return when {
            t.status == "DONE" -> "بله، ${t.customer}: تماس انجام شده (${Jal.fromMillis(t.doneAt)}). نتیجه: ${t.result}"
            t.status == "FOLLOWUP" -> "تماس گرفته شد ولی پاسخ نداد؛ نیازمند پیگیری است."
            t.calledAt > 0 -> "تماس شروع شده ولی هنوز نتیجه‌ای ثبت نشده است."
            else -> "درخواست ثبت شده ولی تماسی ثبت نشده است."
        }
    }
}

class CommandWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        val db = AppDb.get(c)
        val dao = db.dao()
        val cfg = AssistantCfg(c)
        if (!cfg.enabled) return Result.success()
        var retry = false
        for (cmd in dao.newCommands()) {
            // دستوری که خانم صمدی در برنامه تأیید کرده؛ همان تشخیص قبلی اجرا می‌شود
            if (cmd.data == "approved") { execute(cmd, cmd.intent, JSONObject()); continue }
            val forced = cmd.data == "forced"
            // دستور کهنه خودکار اجرا نمی‌شود
            if (!forced && System.currentTimeMillis() - cmd.time > 12 * 3600_000L) {
                dao.updateCommand(cmd.copy(status = "HELD", result = "دیر پردازش شد؛ منتظر تصمیم شما"))
                notifyUser(c, "دستور معطل‌مانده", cmd.text); continue
            }
            val t = fixDigits(cmd.text).trim()
            val number = t.toIntOrNull()
            if ((t.startsWith("جواب") || number != null) && (!cfg.trial || dao.waiting(cmd.time - 2 * 3600_000L) != null)) { answer(cmd, t.removePrefix("جواب").trim(' ', ':'), number); continue }
            if (!cfg.trial && dao.similar(cmd.text, cmd.time - 10 * 60_000L, cmd.id) > 0) {
                dao.updateCommand(cmd.copy(status = "DONE", result = "تکراری"))
                Commands.report(c, "همین پیام چند دقیقه پیش انجام شده؛ دوباره اجرا نشد."); continue
            }
            val (url, token) = loadAi(c)
            if (url.isEmpty() || token.isEmpty()) {
                notifyUser(c, "دستیار تنظیم نشده", "آدرس Worker و توکن را وارد کنید."); return Result.success()
            }
            // شماره‌ها به مدل فرستاده نمی‌شوند
            val safe = Regex("(\\+98|0)?\\d([ -]?\\d){7,11}").replace(t, "[PHONE]")
            val r = withContext(Dispatchers.IO) { askAi(url, token, safe, Jal.fromMillis(cmd.time).toString()) }
            val code = r.optInt("code")
            if (code == 0 || code == 429 || code >= 500) { retry = true; continue }
            if (code != 200) {
                dao.updateCommand(cmd.copy(status = "FAILED", result = r.optString("error", "خطا $code")))
                notifyUser(c, "خطای دستیار (کد $code)", "توکن و آدرس Worker را بررسی کنید."); continue
            }
            execute(cmd, r.optString("tool"), r)
        }
        return if (retry) Result.retry() else Result.success()
    }

    private suspend fun execute(cmd: Command, tool: String, r: JSONObject) {
        val c = applicationContext
        val db = AppDb.get(c)
        val dao = db.dao()
        if (tool == "request_call" && cmd.data == "approved") {
            val phone = findPhone(cmd.text)
            if (phone.isEmpty()) dao.updateCommand(cmd.copy(status = "FAILED", result = "شماره‌ای در پیام نبود"))
            else Commands.urgent(c, cmd, phone)
            return
        }
        if (AssistantCfg(c).trial && cmd.data != "approved") {
            dao.updateCommand(cmd.copy(status = "TRIAL", intent = tool, result = "حالت آزمایشی؛ تشخیص: ${tool.ifEmpty { "نامشخص" }} — چیزی اجرا نشد"))
            return
        }
        if (tool in setOf("customer_report", "who_staff", "customer_info", "top_customers", "staff_report", "month_report", "generate_report", "account_balance")) {
            val all = dao.ordersNow(); val st = dao.staffNow(); val today = Jal.fromMillis(cmd.time)
            val args = r.optJSONObject("args")
            val query = args?.optString("query").orEmpty().ifEmpty { cmd.text }
            val staffArg = args?.optString("staff").orEmpty()
            val text = when (tool) {
                "who_staff" -> Analytics.whoStaff(query, all, st, today)
                "customer_info" -> AiBrain.customerInfo(AiBrain.find(query, all).ifEmpty { AiBrain.find(cmd.text, all) }, args?.optString("field").orEmpty(), cmd.text, st, today)
                "top_customers" -> AiBrain.topCustomers(staffArg, cmd.text, all, st, today)
                "staff_report" -> AiBrain.staffReport(staffArg, cmd.text, all, st, today)
                "month_report", "generate_report" -> AiBrain.monthReport(args?.optString("month").orEmpty(), cmd.text, all, st, today)
                "account_balance" -> {
                    val l = AppDb.get(c).ledger()
                    AiBrain.accountBalance(staffArg.ifEmpty { query }, cmd.text, l.rowsNow(), l.peopleNow())
                }
                else -> Analytics.report(query, all, st, today)
            }
            dao.updateCommand(cmd.copy(status = "DONE", intent = tool, data = "", result = text.take(300)))
            Commands.report(c, text.take(450))
            return
        }
        val base = Jal.fromMillis(cmd.time)
        // سقف اجرای خودکار: بیش از ۵ تغییر در ۱۰ دقیقه یعنی چیزی درست نیست
        if (cmd.data != "approved" && (tool == "cancel_order" || tool == "create_order") &&
            dao.recentChanges(System.currentTimeMillis() - 10 * 60_000L) >= 5) {
            dao.updateCommand(cmd.copy(status = "HELD", intent = tool, result = "تعداد دستورهای پشت‌سرهم زیاد بود؛ منتظر تصمیم شما"))
            notifyUser(c, "دستورها متوقف شد", "بیش از ۵ تغییر در ۱۰ دقیقه. در 📥 بررسی کنید.")
            return
        }
        val intent = when (tool) { "cancel_order" -> "cancel"; "create_order" -> "register"; else -> tool }
        // تغییر داده و وضعیت دستور در یک تراکنش تا دوباره اجرا نشود
        val out = db.withTransaction {
            val o = when (tool) {
                "call_history" -> Outcome("DONE", Commands.history(c, cmd.text))
                else -> CommandEngine(c).run(intent, cmd.text, "", base, null)
            }
            dao.updateCommand(cmd.copy(status = o.status, intent = intent, data = o.data, result = o.reply))
            o
        }
        kickOutbox(c)
        Commands.report(c, out.reply)
        notifyUser(c, "دستور همکار", "${cmd.text}\n${out.reply}")
    }

    private suspend fun answer(cmd: Command, extra: String, number: Int?) {
        val c = applicationContext
        val db = AppDb.get(c)
        val dao = db.dao()
        val prev = dao.waiting(cmd.time - 2 * 3600_000L)
        if (prev == null) {
            dao.updateCommand(cmd.copy(status = "FAILED", result = "سؤال بازی نبود"))
            Commands.report(c, "سؤال بازی ندارم؛ درخواست را کامل بفرست."); return
        }
        val data = if (prev.data.startsWith("{")) JSONObject(prev.data) else JSONObject()
        val choices = data.optJSONArray("choices")
        var chosen: Long? = if (data.has("chosen")) data.getLong("chosen") else null
        var more = data.optString("extra")
        if (choices != null) chosen = number?.let { n -> if (n in 1..choices.length()) choices.getLong(n - 1) else null }
            ?: run { Commands.report(c, "یکی از عددهای فهرست را بفرست."); dao.updateCommand(cmd.copy(status = "DONE")); return }
        else more = "$more $extra".trim()
        val out = db.withTransaction {
            val o = CommandEngine(c).run(prev.intent, prev.text, more, Jal.fromMillis(prev.time), chosen)
            val d = if (o.data.startsWith("{")) JSONObject(o.data) else JSONObject()
            d.put("extra", more)
            if (chosen != null && !d.has("choices")) d.put("chosen", chosen)
            dao.updateCommand(prev.copy(status = o.status, data = d.toString(), result = o.reply))
            dao.updateCommand(cmd.copy(status = "DONE", result = "پاسخ سؤال قبلی"))
            o
        }
        kickOutbox(c)
        Commands.report(c, out.reply)
    }
}
