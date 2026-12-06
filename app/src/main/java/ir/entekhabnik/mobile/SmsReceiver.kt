package ir.entekhabnik.mobile

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** پاسخ پیامک مشتری‌های شناخته‌شده در تب «پاسخ‌ها» (برای ثبت سفارش) می‌آید و هم‌زمان در ستون «توضیحات» همان سفارش می‌نشیند و ستون «تاریخ» تاریخ شمسی امروز می‌شود. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(i) ?: return
        val by = msgs.groupBy { it.originatingAddress ?: "" }
        val pr = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = AppDb.get(c).dao()
                val all = dao.ordersNow()
                for ((addr, list) in by) {
                    val p = normPhone(addr)
                    if (p.isEmpty()) continue
                    val mine = all.filter { normPhone(it.mobile) == p }
                    if (mine.isEmpty()) continue
                    val target = mine.maxWithOrNull(compareBy<Order>({ Jal.base(it.month, it.day)?.key ?: 0 }, { it.id })) ?: continue
                    val text = list.joinToString("") { it.messageBody ?: "" }.trim()
                    if (text.isNotEmpty()) {
                        dao.insertReply(Reply(phone = p, text = text, time = System.currentTimeMillis()))
                        dao.updateOrder(target.copy(notes = text, followDate = Jal.today().toString()))
                    }
                }
            } finally {
                pr.finish()
            }
        }
    }
}
