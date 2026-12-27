package ir.entekhabnik.mobile

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

const val DEF_A = "سلام آقای/خانم {نام} عزیز، وقت بخیر. موعد نظافت {کار} شما رسیده است. فردا یا چه روزی برایتان مناسب است؟\nشرکت خدماتی انتخاب نیک"
const val DEF_B = "سلام آقای/خانم {نام} عزیز، مدتی است از خدمات ما استفاده نکرده‌اید. اگر از شرکت یا نظافتچی ما رضایت نداشتید، بفرمایید تا جبران کنیم و نیروی بهتری برایتان بفرستیم؛ یا اگر به خدمات دیگری نیاز دارید، در خدمتتان هستیم.\nشرکت خدماتی انتخاب نیک"

/** پیام یک روز قبل از نظافت برای سفارش‌های ثبت‌شده (قابل ویرایش) */
const val DEF_DAY = "مشتری گرامی، فردا نظافت {نوع کار} ساعت {تایم} انجام می‌شود. لطفاً تلفن همراهتان در دسترس باشد.\n۱. کنسلی در همان روز، شامل هزینه رفت‌وآمد نظافتچی است.\n۲. از پرداخت هرگونه وجه اضافی یا درخواست خارج از توافق به نظافتچی خودداری فرمایید. شرکت مسئولیتی ندارد.\nشرکت انتخاب نیک_صمدی"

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
    var area by mutableStateOf(sp.getString("area", "") ?: "")

    init { DEFAULT_AREA = area }

    var dayTpl by mutableStateOf(sp.getString("dayTpl", DEF_DAY) ?: DEF_DAY)
    var dayOn by mutableStateOf(sp.getBoolean("dayOn", false))
    /** تماس و یادآور: فقط ردیف‌های «سفارش‌ها»، همه‌شان و نه بیشتر */
    var ordersOnly by mutableStateOf(sp.getBoolean("ordersOnly", true))
    var dayTime by mutableStateOf(sp.getString("dayTime", "10:00") ?: "10:00")
    var sentVer by mutableIntStateOf(0)

    fun daySentSet(): Set<String> = sp.getStringSet("daySent", emptySet()) ?: emptySet()
    fun markSent(k: String) {
        val s = HashSet(daySentSet()); s.add(k)
        sp.edit().putStringSet("daySent", s).apply(); sentVer++
    }
    var ver by mutableIntStateOf(0)

    fun save() {
        sp.edit().putString("a", tplA).putString("b", tplB).putInt("late", lateMonths)
            .putInt("delay", delaySec).putString("city", city).putString("cm", customMsg).putString("area", area)
            .putString("dayTpl", dayTpl).putBoolean("dayOn", dayOn).putString("dayTime", dayTime).putBoolean("ordersOnly", ordersOnly).apply()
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
