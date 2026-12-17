package ir.entekhabnik.mobile

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** پیامک همکار مجاز به صف دستور می‌رود؛ بقیه مثل قبل پاسخ مشتری‌اند. */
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
                    val text = list.joinToString("") { it.messageBody ?: "" }.trim()
                    if (text.isEmpty()) continue
                    val cfg = AssistantCfg(c)
                    if (cfg.enabled && p == cfg.manager) {
                        Commands.receive(c, text, list.first().timestampMillis)
                        continue
                    }
                    val target = all.filter { normPhone(it.mobile) == p }
                        .maxWithOrNull(compareBy<Order>({ Jal.base(it.month, it.day)?.key ?: 0 }, { it.id })) ?: continue
                    dao.insertReply(Reply(phone = p, text = text, time = System.currentTimeMillis()))
                    dao.setReply(target.id, text, Jal.today().toString())
                }
            } finally {
                pr.finish()
            }
        }
    }
}
