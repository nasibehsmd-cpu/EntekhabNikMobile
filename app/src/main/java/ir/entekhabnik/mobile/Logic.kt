package ir.entekhabnik.mobile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

val CLOSED = setOf("نیاز ندارد", "شماره اشتباه")
val STATUSES = listOf("باقی بماند", "پیگیری شد", "نیاز ندارد", "شماره اشتباه")

/** اطلاعات فرم «ثبت سفارش»؛ نام، آدرس و مبلغ هم موقع ثبت قابل تغییرند */
data class RegData(
    val date: JDate, val amount: Long, val staff: String, val job: String,
    val note: String, val time: String, val customer: String, val address: String, val account: Long = 0
)

/** مشتری کاندید یادآوری یا تماس */
data class Cand(val o: Order, val base: JDate, val due: JDate, val prio: Boolean, val hint: String, val late: Boolean)

class OFlt {
    var showFilters by mutableStateOf(false)
    var month by mutableStateOf("")
    var staff by mutableStateOf("")
    var q by mutableStateOf("")
    /** فیلتر هر ستون مثل «Show filter buttons» اکسل: شمارهٔ ستون ← مقدار انتخاب‌شده */
    val cols = mutableStateMapOf<Int, String>()
    /** مرتب‌سازی: شمارهٔ ستون (-1 = بدون مرتب‌سازی) و جهت */
    var sortCol by mutableIntStateOf(-1)
    var sortAsc by mutableStateOf(true)
}

class Flt {
    var month by mutableStateOf("")
    var job by mutableStateOf("")
    var staff by mutableStateOf("")
    var day by mutableStateOf("")
    var until by mutableStateOf("")
    var cnt by mutableStateOf("")
    var win by mutableIntStateOf(30)
    /** دکمه‌های فیلتر و مرتب‌سازی روی عنوان ستون‌ها (Show filter buttons) */
    var showFilters by mutableStateOf(false)
    val colFilters = mutableStateMapOf<Int, String>()
    var sortCol by mutableIntStateOf(-1)
    var sortAsc by mutableStateOf(true)
}

fun monthsLate(due: JDate): Int {
    val t = Jal.today()
    return (t.y * 12 + t.m) - (due.y * 12 + due.m)
}

fun candidates(orders: List<Order>, set: Settings, strict: Boolean = set.ordersOnly): List<Cand> {
    val today = Jal.today()
    if (strict) {
        // حالت «فقط سفارش‌ها»: هر ردیفِ تبِ «سفارش‌ها» (نه ثبت‌شده‌ها)، یک بار، با همان اطلاعاتی که ثبت شده
        return orders.filter { !it.registered && !it.cancelled && it.status !in CLOSED }.mapNotNull { o ->
            val b = Jal.base(o.month, o.day) ?: today
            val nx = Jal.parse(o.nextDate)
            if (nx != null && nx.key >= today.key) return@mapNotNull null
            val h = noteHint(o.notes, today)
            val st = h.start
            val due = st ?: Jal.addMonths(b, h.months ?: set.interval(o.job))
            Cand(o, b, due, st != null && st.key <= today.key, h.label, monthsLate(due) >= set.lateMonths)
        }.sortedWith(compareByDescending<Cand> { it.prio }.thenBy { it.due.key })
    }
    val latest = orders
        .mapNotNull { o -> Jal.base(o.month, o.day)?.let { o to it } }
        .groupBy { p -> normPhone(p.first.mobile).ifEmpty { fixDigits(p.first.landline) }.ifEmpty { p.first.customer } }
        .map { e -> e.value.maxByOrNull { it.second.key }!! }
    // وضعیت «بسته» از روی آخرین سفارش سنجیده می‌شود تا ردیف قدیمیِ همان مشتری دوباره بالا نیاید
    return latest.filter { it.first.status !in CLOSED }.mapNotNull { p ->
        val o = p.first
        val b = p.second
        if (o.registered && b.key >= today.key) return@mapNotNull null
        val nx = Jal.parse(o.nextDate)
        if (nx != null && nx.key >= today.key) return@mapNotNull null
        val h = noteHint(o.notes, today)
        val st = h.start
        val due = st ?: Jal.addMonths(b, h.months ?: set.interval(o.job))
        val prio = st != null && st.key <= today.key
        Cand(o, b, due, prio, h.label, monthsLate(due) >= set.lateMonths)
    }.sortedWith(compareByDescending<Cand> { it.prio }.thenBy { it.base.key })
}

fun applyFilter(all: List<Cand>, f: Flt, unlimited: Boolean = false): List<Cand> {
    val today = Jal.today()
    val end = Jal.parse(f.until)?.key ?: if (unlimited) Int.MAX_VALUE else Jal.addDays(today, f.win).key
    return all.filter { c ->
        (f.month.isEmpty() || c.o.month == f.month) &&
            (f.job.isEmpty() || c.o.job == f.job) &&
            (f.staff.isEmpty() || c.o.staff == f.staff) &&
            (f.day.isBlank() || fixDigits(c.o.day).trim() == fixDigits(f.day).trim()) &&
            (f.month.isNotEmpty() || c.prio || c.due.key <= end)
    }
}
