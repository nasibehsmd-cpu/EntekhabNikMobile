package ir.entekhabnik.mobile

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.TimeUnit

/** نشانهٔ وضعیت سفارش؛ اگر تغییر کند پیامکِ در صف دیگر فرستاده نمی‌شود */
fun orderGuard(o: Order) = "${o.registered}|${o.month}|${o.day}|${o.status}|${o.cancelled}"

fun uniq(prefix: String) = "$prefix|${UUID.randomUUID()}"

fun notifyUser(c: Context, title: String, text: String) {
    val nm = c.getSystemService(NotificationManager::class.java)
    nm.createNotificationChannel(NotificationChannel("enik", "دستیار", NotificationManager.IMPORTANCE_HIGH))
    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
    val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    nm.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), NotificationCompat.Builder(c, "enik")
        .setSmallIcon(android.R.drawable.ic_dialog_email).setContentTitle(title).setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build())
}

fun kickOutbox(c: Context) = WorkManager.getInstance(c).enqueueUniqueWork(
    "enik-outbox", ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<OutboxWorker>().build()
)

private fun later(c: Context, ms: Long) = WorkManager.getInstance(c).enqueueUniqueWork(
    "enik-outbox-later", ExistingWorkPolicy.REPLACE,
    OneTimeWorkRequestBuilder<OutboxWorker>().setInitialDelay(ms.coerceAtLeast(5000), TimeUnit.MILLISECONDS).build()
)

/** تنها مسیر ارسال خودکار پیامک در برنامه */
class OutboxWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        if (ContextCompat.checkSelfPermission(c, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            notifyUser(c, "پیامک‌ها در صف ماندند", "اجازهٔ ارسال پیامک داده نشده است.")
            return Result.success()
        }
        val dao = AppDb.get(c).dao()
        val gap = c.getSharedPreferences("enik", 0).getInt("delay", 30).coerceAtLeast(5) * 1000L
        val sm = if (Build.VERSION.SDK_INT >= 31) c.getSystemService(SmsManager::class.java)
        else @Suppress("DEPRECATION") SmsManager.getDefault()
        val start = System.currentTimeMillis()
        dao.expireSending(start - 10 * 60_000L)
        while (System.currentTimeMillis() - start < 7 * 60_000L) {
            val now = System.currentTimeMillis()
            val s = dao.nextSms(now) ?: break
            if (s.orderId != 0L && s.guard.isNotEmpty() && dao.get(s.orderId)?.let { orderGuard(it) } != s.guard) {
                dao.setSms(s.id, "CANCELLED", "سفارش تغییر کرده", 0, now); continue
            }
            val parts = sm.divideMessage(s.text)
            // اندروید معمولاً بالای ۳۰ بخش در ۳۰ دقیقه تأیید دستی می‌خواهد
            if (dao.partsSince(now - 30 * 60_000L) + parts.size > 28) { later(c, 10 * 60_000L); return Result.success() }
            if (dao.claim(s.id, parts.size, now) == 0) continue
            val attempt = s.attempts + 1
            try {
                val intents = ArrayList(parts.indices.map { k ->
                    val i = Intent(c, SmsStatusReceiver::class.java)
                        .setData(Uri.parse("enik://sms/${s.id}/$attempt/$k"))
                    PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                })
                sm.sendMultipartTextMessage(s.phone, null, parts, intents, null)
            } catch (e: Exception) {
                dao.setSms(s.id, "FAILED", "خطای ارسال", 0, now)
            }
            delay(gap)
        }
        dao.nextAt()?.let { later(c, it - System.currentTimeMillis()) }
        return Result.success()
    }
}

/** نتیجهٔ تحویل پیام به اپراتور (نه تحویل به گیرنده) */
class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val seg = i.data?.pathSegments ?: return
        val id = seg.getOrNull(0)?.toLongOrNull() ?: return
        val attempt = seg.getOrNull(1)?.toIntOrNull() ?: return
        val code = resultCode
        val pr = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = AppDb.get(c).dao()
                val now = System.currentTimeMillis()
                val s = dao.sms(id) ?: return@launch
                if (s.attempts != attempt) return@launch
                if (code == Activity.RESULT_OK) {
                    dao.partOk(id, attempt)
                    if (dao.finishSms(id, now) == 1) onSent(c, s)
                } else if (s.status == "SENDING" || s.status == "UNKNOWN") {
                    // گزارش و پیامک لغو: اگر هیچ بخشی نرفته، تا سه بار دوباره تلاش می‌شود
                    val retry = (s.kind == "REPORT" || s.kind == "STAFF_CANCEL" || s.kind == "STAFF_DAY" || s.kind == "STAFF_ACCT") && s.okParts == 0 && attempt < 3
                    dao.setSms(id, if (retry) "QUEUED" else "FAILED", "کد $code", if (retry) now + 5 * 60_000L else 0, now)
                    if (retry) later(c, 5 * 60_000L) else notifyUser(c, "ارسال پیامک ناموفق", s.name)
                }
                Unit
            } finally {
                pr.finish()
            }
        }
    }

    private suspend fun onSent(c: Context, s: Outbox) {
        val dao = AppDb.get(c).dao()
        if (s.mark.isNotEmpty()) {
            val sp = c.getSharedPreferences("enik", 0)
            sp.edit().putStringSet("daySent", HashSet(sp.getStringSet("daySent", emptySet()) ?: emptySet()).apply { add(s.mark) }).apply()
        }
        if (s.kind == "CUSTOMER" && s.orderId != 0L) dao.touch(s.orderId, Jal.today().toString())
        if (s.kind == "STAFF_DAY" && s.guard.startsWith("ids:")) s.guard.removePrefix("ids:").split(",").mapNotNull { it.toLongOrNull() }.forEach { dao.markStaffSent(it) }
        else if (s.kind == "STAFF_DAY" && dao.staffPending(s.orderId, s.guard) == 0) dao.markStaffSent(s.orderId)
    }
}
