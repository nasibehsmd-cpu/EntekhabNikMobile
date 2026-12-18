package ir.entekhabnik.mobile

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/** هر ساعت؛ پیام‌های یک روز قبل را فقط در صف می‌گذارد. کلید یکتا مانع تکرار است و ردیف سفارش بازنویسی نمی‌شود. */
class DayBeforeWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        Ledger.sync(c)
        val sp = c.getSharedPreferences("enik", Context.MODE_PRIVATE)
        if (!sp.getBoolean("dayOn", false)) return Result.success()
        val tpl = sp.getString("dayTpl", DEF_DAY) ?: DEF_DAY
        val hm = (sp.getString("dayTime", "10:00") ?: "10:00").split(":")
        val today = Jal.today()
        if (System.currentTimeMillis() < Jal.toMillisAt(today, hm.getOrNull(0)?.toIntOrNull() ?: 10, hm.getOrNull(1)?.toIntOrNull() ?: 0)) return Result.success()
        val tomorrow = Jal.addDays(today, 1)
        val sent = sp.getStringSet("daySent", emptySet()) ?: emptySet()
        val dao = AppDb.get(c).dao()
        val staff = dao.staffNow()
        for (o in dao.ordersNow().filter { it.registered && Jal.base(it.month, it.day)?.key == tomorrow.key }) {
            val g = orderGuard(o)
            val mark = "${o.id}|${tomorrow.key}"
            if (smsNumber(o).isNotEmpty() && mark !in sent) dao.addSms(
                Outbox(phone = smsNumber(o), name = o.customer, text = dayMsg(tpl, o), kind = "CUSTOMER",
                    dedupe = "day|${smsNumber(o)}|${tomorrow.key}", orderId = o.id, guard = g, mark = mark)
            )
            if (o.staffSmsSent) continue
            // فقط پرسنل فعالی که تیک یادآوری دارند
            for (s in assignedStaff(o.staff, staff).first.filter { it.active && it.remind && validMobile(it.phone) }) {
                val k = "staff|${o.id}|${tomorrow.key}|${s.name}"
                if (k in sent) continue
                val text = listOf(o.customer, o.address, o.amount.toString(), o.landline, o.mobile, o.job, o.time).joinToString("\t")
                dao.addSms(Outbox(phone = normPhone(s.phone), name = s.name, text = text, kind = "STAFF_DAY", dedupe = k, orderId = o.id, guard = g, mark = k))
            }
        }
        kickOutbox(c)
        return Result.success()
    }
}
