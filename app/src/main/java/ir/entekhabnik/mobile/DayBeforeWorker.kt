package ir.entekhabnik.mobile

import android.content.Context
import android.os.Build
import android.telephony.SmsManager
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * هر ساعت اجرا می‌شود؛ بعد از ساعت تعیین‌شده، برای سفارش‌های «ثبت‌شده»ٔ فردا پیام یادآوری می‌فرستد.
 * هر سفارش (با تاریخ فعلی‌اش) فقط یک بار پیام می‌گیرد.
 */
class DayBeforeWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        val sp = c.getSharedPreferences("enik", Context.MODE_PRIVATE)
        if (!sp.getBoolean("dayOn", false)) return Result.success()
        val tpl = sp.getString("dayTpl", DEF_DAY) ?: DEF_DAY
        val hm = (sp.getString("dayTime", "10:00") ?: "10:00").split(":")
        val h = hm.getOrNull(0)?.toIntOrNull() ?: 10
        val mi = hm.getOrNull(1)?.toIntOrNull() ?: 0
        val today = Jal.today()
        if (System.currentTimeMillis() < Jal.toMillisAt(today, h, mi)) return Result.success()
        val tomorrow = Jal.addDays(today, 1)
        val sent = HashSet(sp.getStringSet("daySent", emptySet()) ?: emptySet())
        val dao = AppDb.get(c).dao()
        val todo = dao.ordersNow().filter {
            it.registered && Jal.base(it.month, it.day)?.key == tomorrow.key &&
                smsNumber(it).isNotEmpty() && "${it.id}|${tomorrow.key}" !in sent
        }
        if (todo.isEmpty()) return Result.success()
        val gap = sp.getInt("delay", 30).coerceAtLeast(5) * 1000L
        val sm = if (Build.VERSION.SDK_INT >= 31) c.getSystemService(SmsManager::class.java)
        else @Suppress("DEPRECATION") SmsManager.getDefault()
        val start = System.currentTimeMillis()
        for ((i, o) in todo.withIndex()) {
            if (System.currentTimeMillis() - start > 7 * 60_000L) break
            try {
                sm.sendMultipartTextMessage(smsNumber(o), null, sm.divideMessage(dayMsg(tpl, o)), null, null)
                sent.add("${o.id}|${tomorrow.key}")
                sp.edit().putStringSet("daySent", HashSet(sent)).apply()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // در اجرای بعدی (یک ساعت بعد) دوباره تلاش می‌شود
            }
            if (i < todo.size - 1) delay(gap)
        }
        return Result.success()
    }
}
