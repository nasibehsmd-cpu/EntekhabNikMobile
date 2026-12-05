package ir.entekhabnik.mobile

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** پیامک‌های دریافتی از مشتریان شناخته‌شده را برای بخش «پاسخ‌ها» ذخیره می‌کند. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(i) ?: return
        val by = msgs.groupBy { it.originatingAddress ?: "" }
        val pr = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = AppDb.get(c).dao()
                val known = dao.ordersNow().map { normPhone(it.mobile) }.filter { it.isNotEmpty() }.toSet()
                for ((addr, list) in by) {
                    val p = normPhone(addr)
                    if (p in known) dao.insertReply(Reply(phone = p, text = list.joinToString("") { it.messageBody ?: "" }, time = System.currentTimeMillis()))
                }
            } finally {
                pr.finish()
            }
        }
    }
}
