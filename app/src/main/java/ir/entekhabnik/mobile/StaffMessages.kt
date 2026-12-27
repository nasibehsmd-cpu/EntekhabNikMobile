package ir.entekhabnik.mobile

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class Digest(val staff: Staff, val text: String, val orders: List<Order>)

/** یک پیام برای هر پرسنل شامل همهٔ کارهای او در یک روز (نه یک پیام یا یک کار) */
object StaffDigest {
    private fun dateOf(o: Order) = Jal.base(o.month, o.day)

    fun build(all: List<Order>, staff: List<Staff>, date: JDate, remindOnly: Boolean, only: Collection<Long>? = null): List<Digest> {
        val jobs = all.filter { it.registered && !it.cancelled && dateOf(it)?.key == date.key && (only == null || it.id in only) }
        val by = LinkedHashMap<String, Pair<Staff, MutableList<Order>>>()
        for (o in jobs) for (s in assignedStaff(o.staff, staff).first) {
            if (!s.active || !validMobile(s.phone)) continue
            if (remindOnly && !s.remind) continue
            by.getOrPut(s.name) { s to mutableListOf() }.second.add(o)
        }
        return by.values.map { (s, l) ->
            val sorted = l.sortedWith(compareBy({ timeKey(it.time) }, { it.id }))
            // هر کار یک خط با همان ترتیب قبلی: مشتری، آدرس، مبلغ، ثابت، موبایل، نوع کار، ساعت
            val lines = sorted.map { o -> listOf(o.customer, o.address, o.amount.toString(), o.landline, o.mobile, o.job, o.time).joinToString("\t") }
            Digest(s, (listOf("${sorted.size} کار ${Jal.weekday(date)} $date:") + lines).joinToString("\n"), sorted)
        }
    }
}

/** پیام حساب پرسنل در همان روز: ساعت و متن را خودتان تعیین می‌کنید و فقط برای پرسنل انتخاب‌شده می‌رود */
object AcctMsg {
    private fun sp(c: Context) = c.getSharedPreferences("enik", 0)
    fun time(c: Context): String = sp(c).getString("acctTime", "18:00") ?: "18:00"
    fun template(c: Context): String = sp(c).getString("acctTpl", "") ?: ""
    fun workOnly(c: Context): Boolean = sp(c).getBoolean("acctWork", true)
    fun save(c: Context, time: String, tpl: String, work: Boolean) {
        sp(c).edit().putString("acctTime", time).putString("acctTpl", tpl).putBoolean("acctWork", work).apply()
        scheduleNext(c)
    }

    /** [مبلغ] یا [] ← مانده (بدون علامت، با جداکنندهٔ هزارگان)؛ [وضعیت] ← بدهکار/طلبکار؛ [نام] ← نام پرسنل */
    fun render(tpl: String, s: Staff, balance: Long): String {
        val amount = NumberFormat.getInstance(Locale.US).format(abs(balance))
        val state = when { balance > 0 -> "بدهکار به شرکت"; balance < 0 -> "طلبکار از شرکت"; else -> "تسویه" }
        return tpl.replace("[مبلغ]", amount).replace("[]", amount).replace("[وضعیت]", state).replace("[نام]", s.name)
    }

    suspend fun balanceFor(c: Context, s: Staff): Long? {
        val l = AppDb.get(c).ledger()
        val rows = l.rowsNow()
        val key = normFa(s.name).replace(" ", "")
        val acc = l.peopleNow().firstOrNull { it.kind == "STAFF" && normFa(it.name).replace(" ", "") == key } ?: return null
        return balanceOf(acc, rows, months(rows))
    }

    /** پیام‌ها را در صف می‌گذارد؛ manual = دکمهٔ «همین حالا» (بدون شرط روز کار و بدون جلوگیری از تکرار) */
    suspend fun queue(c: Context, only: Collection<String>? = null, manual: Boolean = false): Int {
        val tpl = template(c).trim()
        if (tpl.isEmpty()) return 0
        val dao = AppDb.get(c).dao()
        Ledger.sync(c)
        val today = Jal.today()
        val orders = dao.ordersNow()
        var n = 0
        for (s in dao.staffNow().filter { it.acctMsg && it.active && validMobile(it.phone) && (only == null || it.name in only) }) {
            if (!manual && workOnly(c) && orders.none { o ->
                    o.registered && !o.cancelled && Jal.base(o.month, o.day)?.key == today.key && assignedStaff(o.staff, listOf(s)).first.isNotEmpty()
                }) continue
            val bal = balanceFor(c, s) ?: continue
            val key = if (manual) uniq("acct|${s.name}") else "acct|${s.name}|${today.key}"
            if (dao.addSms(Outbox(phone = normPhone(s.phone), name = s.name, text = render(tpl, s, bal), kind = "STAFF_ACCT", dedupe = key)) > 0) n++
        }
        if (n > 0) kickOutbox(c)
        return n
    }

    fun scheduleNext(c: Context) {
        val hm = time(c).split(":")
        val h = hm.getOrNull(0)?.toIntOrNull() ?: 18; val m = hm.getOrNull(1)?.toIntOrNull() ?: 0
        val today = Jal.today()
        var at = Jal.toMillisAt(today, h, m)
        if (at <= System.currentTimeMillis() + 30_000) at = Jal.toMillisAt(Jal.addDays(today, 1), h, m)
        WorkManager.getInstance(c).enqueueUniqueWork("enik-acct-at", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<AcctWorker>().setInitialDelay(at - System.currentTimeMillis(), TimeUnit.MILLISECONDS).build())
    }
}

class AcctWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result { AcctMsg.queue(applicationContext); AcctMsg.scheduleNext(applicationContext); return Result.success() }
}

/** کد پیگیریِ هر پرسنل خودکار در ستون «کد پیگیری» ثبت‌شده‌هایی که نامش در آن‌ها هست می‌آید (فقط جای خالی پر می‌شود) */
object StaffCodes {
    suspend fun fill(c: Context) {
        val dao = AppDb.get(c).dao()
        val coded = dao.staffNow().filter { it.trackCode.isNotBlank() }
        if (coded.isEmpty()) return
        for (o in dao.ordersNow()) {
            if (!o.registered || o.code.isNotBlank() || o.staff.isBlank()) continue
            val codes = assignedStaff(o.staff, coded).first.map { it.trackCode }.distinct()
            if (codes.size == 1) dao.setCode(o.id, codes[0])
        }
    }
}
