package ir.entekhabnik.mobile

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

const val DEF_A = "{نام} عزیز، وقت بخیر. موعد نظافت {کار} شما رسیده است. فردا یا چه روزی برایتان مناسب است؟\nشرکت خدماتی انتخاب نیک"
const val DEF_B = "{نام} عزیز، مدتی است از خدمات ما استفاده نکرده‌اید. اگر از شرکت یا نظافتچی ما رضایت نداشتید، بفرمایید تا جبران کنیم و نیروی بهتری برایتان بفرستیم؛ یا اگر به خدمات دیگری نیاز دارید، در خدمتتان هستیم.\nشرکت خدماتی انتخاب نیک"

class Settings(ctx: Context) {
    private val sp = ctx.getSharedPreferences("enik", Context.MODE_PRIVATE)
    var tplA by mutableStateOf(sp.getString("a", DEF_A) ?: DEF_A)
    var tplB by mutableStateOf(sp.getString("b", DEF_B) ?: DEF_B)
    var lateMonths by mutableIntStateOf(sp.getInt("late", 3))
    var delaySec by mutableIntStateOf(sp.getInt("delay", 30))
    var city by mutableStateOf(sp.getString("city", "") ?: "")
    var ver by mutableIntStateOf(0)

    fun save() {
        sp.edit().putString("a", tplA).putString("b", tplB).putInt("late", lateMonths)
            .putInt("delay", delaySec).putString("city", city).apply()
    }

    fun interval(job: String): Int = sp.getInt("i_$job", 1)
    fun setInterval(job: String, v: Int) { sp.edit().putInt("i_$job", v.coerceAtLeast(1)).apply(); ver++ }

    fun msg(o: Order, late: Boolean): String =
        (if (late) tplB else tplA).replace("{نام}", o.customer).replace("{کار}", o.job.ifBlank { "خدمات" })
}
