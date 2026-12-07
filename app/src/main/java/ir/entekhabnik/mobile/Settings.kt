package ir.entekhabnik.mobile

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

const val DEF_A = "سلام آقای/خانم {نام} عزیز، وقت بخیر. موعد نظافت {کار} شما رسیده است. فردا یا چه روزی برایتان مناسب است؟\nشرکت خدماتی انتخاب نیک"
const val DEF_B = "سلام آقای/خانم {نام} عزیز، مدتی است از خدمات ما استفاده نکرده‌اید. اگر از شرکت یا نظافتچی ما رضایت نداشتید، بفرمایید تا جبران کنیم و نیروی بهتری برایتان بفرستیم؛ یا اگر به خدمات دیگری نیاز دارید، در خدمتتان هستیم.\nشرکت خدماتی انتخاب نیک"

/** متن‌های قدیمی ذخیره‌شده هم با «سلام آقای/خانم» شروع شوند */
private fun greet(t: String) =
    if (t.trimStart().startsWith("سلام")) t else t.replace("{نام} عزیز", "سلام آقای/خانم {نام} عزیز")

class Settings(ctx: Context) {
    private val sp = ctx.getSharedPreferences("enik", Context.MODE_PRIVATE)
    var tplA by mutableStateOf(greet(sp.getString("a", DEF_A) ?: DEF_A))
    var tplB by mutableStateOf(greet(sp.getString("b", DEF_B) ?: DEF_B))
    var lateMonths by mutableIntStateOf(sp.getInt("late", 3))
    var delaySec by mutableIntStateOf(sp.getInt("delay", 30))
    var city by mutableStateOf(sp.getString("city", "") ?: "")
    var customMsg by mutableStateOf(sp.getString("cm", "") ?: "")
    var useCustom by mutableStateOf(false)
    var ver by mutableIntStateOf(0)

    fun save() {
        sp.edit().putString("a", tplA).putString("b", tplB).putInt("late", lateMonths)
            .putInt("delay", delaySec).putString("city", city).putString("cm", customMsg).apply()
    }

    fun interval(job: String): Int = sp.getInt("i_$job", 1)
    fun setInterval(job: String, v: Int) { sp.edit().putInt("i_$job", v.coerceAtLeast(1)).apply(); ver++ }

    /** پیام نهایی: اگر «پیام دلخواه» روشن باشد همان متن (با جایگزینی {نام} و {کار})، وگرنه پیام خودکار */
    fun out(o: Order, late: Boolean): String =
        if (useCustom && customMsg.isNotBlank()) customMsg.replace("{نام}", o.customer).replace("{کار}", o.job.ifBlank { "خدمات" })
        else msg(o, late)

    fun msg(o: Order, late: Boolean): String {
        val t = (if (late) tplB else tplA).replace("{نام}", o.customer).replace("{کار}", o.job.ifBlank { "خدمات" })
        return if (t.trimStart().startsWith("سلام")) t else "سلام آقای/خانم $t"
    }
}
