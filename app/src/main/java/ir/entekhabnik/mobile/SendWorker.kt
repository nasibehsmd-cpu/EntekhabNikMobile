package ir.entekhabnik.mobile

import android.content.Context
import android.os.Build
import android.telephony.SmsManager
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONArray
import java.util.concurrent.TimeUnit

/** ارسال پیامک‌های زمان‌بندی‌شده؛ صف در SharedPreferences (کلید outbox) نگه داشته می‌شود و حتی اگر برنامه بسته باشد اجرا می‌شود. */
class SendWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        val sp = c.getSharedPreferences("enik", Context.MODE_PRIVATE)
        val arr = try { JSONArray(sp.getString("outbox", "[]") ?: "[]") } catch (e: Exception) { JSONArray() }
        if (arr.length() == 0) return Result.success()
        val gap = sp.getInt("delay", 30).coerceAtLeast(5) * 1000L
        val dao = AppDb.get(c).dao()
        val sm = if (Build.VERSION.SDK_INT >= 31) c.getSystemService(SmsManager::class.java)
        else @Suppress("DEPRECATION") SmsManager.getDefault()
        val start = System.currentTimeMillis()
        var i = 0
        while (i < arr.length() && System.currentTimeMillis() - start < 7 * 60_000L) {
            val j = arr.getJSONObject(i)
            try {
                sm.sendMultipartTextMessage(j.getString("number"), null, sm.divideMessage(j.getString("text")), null, null)
                dao.get(j.getLong("id"))?.let { f -> dao.updateOrder(f.copy(followDate = Jal.today().toString())) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // پیام ناموفق رد می‌شود و بقیه ادامه پیدا می‌کنند
            }
            i++
            val rest = JSONArray()
            for (k in i until arr.length()) rest.put(arr.get(k))
            sp.edit().putString("outbox", rest.toString()).apply()
            if (i < arr.length()) delay(gap)
        }
        if (i < arr.length()) {
            val next = OneTimeWorkRequestBuilder<SendWorker>().setInitialDelay(5, TimeUnit.SECONDS).build()
            WorkManager.getInstance(c).enqueueUniqueWork("enik-send-cont", ExistingWorkPolicy.REPLACE, next)
        }
        return Result.success()
    }
}
