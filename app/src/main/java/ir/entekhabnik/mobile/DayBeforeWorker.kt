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
        }
        // پرسنل: یک پیام برای هر نفر شامل همهٔ کارهای فردایش (هرچندتا که ثبت شده)
        val allOrders = dao.ordersNow()
        for (g in StaffDigest.build(allOrders, staff, tomorrow, remindOnly = true)) {
            val k = "staffday|${g.staff.name}|${tomorrow.key}"
            if (k in sent) continue
            dao.addSms(Outbox(phone = normPhone(g.staff.phone), name = g.staff.name, text = g.text, kind = "STAFF_DAY", dedupe = k,
                guard = "ids:" + g.orders.joinToString(",") { it.id.toString() }, mark = k))
        }
        kickOutbox(c)
        return Result.success()
    }
}
