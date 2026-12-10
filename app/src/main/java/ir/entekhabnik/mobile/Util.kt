package ir.entekhabnik.mobile

import com.ibm.icu.util.Calendar
import com.ibm.icu.util.PersianCalendar
import java.util.Locale

val MONTHS = listOf("فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند")
val WEEKDAYS = listOf("شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه")

fun fixDigits(s: String): String = buildString {
    for (c in s) append(
        when (c) {
            in '۰'..'۹' -> '0' + (c - '۰')
            in '٠'..'٩' -> '0' + (c - '٠')
            else -> c
        }
    )
}

fun num(s: String): Long =
    fixDigits(s).replace(Regex("[,٬\\s]"), "").toDoubleOrNull()?.toLong() ?: 0L

fun normPhone(s: String): String {
    var d = fixDigits(s).filter { it.isDigit() }
    if (d.startsWith("0098")) d = "0" + d.drop(4)
    else if (d.startsWith("98") && d.length >= 12) d = "0" + d.drop(2)
    if (d.length == 10 && d.startsWith("9")) d = "0$d"
    else if (d.length == 10 && d[0] in '1'..'8') d = "0$d"   // ثابت بدون صفر اول، مثل 4133125864
    return d
}

private val MOBILE = Regex("^09\\d{9}$")
private val LANDLINE = Regex("^0[1-8]\\d{9}$")

/** شمارهٔ موبایل معتبر برای پیامک، یا خالی */
fun smsNumber(o: Order): String = normPhone(o.mobile).takeIf { MOBILE.matches(it) } ?: ""

/** کد شهر پیش‌فرض برای شماره‌های ثابت ۷ یا ۸ رقمی (مثلاً 041)؛ از ⚙️ تنظیم می‌شود */
var DEFAULT_AREA = ""

private fun withArea(p: String): String {
    if (p.length !in 7..8 || DEFAULT_AREA.isBlank()) return p
    val a = fixDigits(DEFAULT_AREA).filter { it.isDigit() }
    return (if (a.startsWith("0")) a else "0$a") + p
}

/** بهترین شمارهٔ معتبر برای تماس: موبایل یا ثابت (با کد شهر)؛ خالی یعنی ناقص. ثابتِ بدون صفر اول و ثابتِ نوشته‌شده در ستون موبایل هم قبول می‌شود. */
fun callNumber(o: Order): String {
    for (raw in listOf(o.mobile, o.landline)) {
        val p = withArea(normPhone(raw))
        if (MOBILE.matches(p) || LANDLINE.matches(p)) return p
    }
    return ""
}

fun parseTsv(t: String): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    var row = mutableListOf<String>()
    val cell = StringBuilder()
    var q = false
    var i = 0
    while (i < t.length) {
        val c = t[i]
        if (q) {
            if (c == '"') {
                if (i + 1 < t.length && t[i + 1] == '"') { cell.append('"'); i++ } else q = false
            } else cell.append(c)
        } else if (c == '"' && cell.isEmpty()) q = true
        else if (c == '\t') { row.add(cell.toString()); cell.clear() }
        else if (c == '\n' || c == '\r') {
            if (c == '\r' && i + 1 < t.length && t[i + 1] == '\n') i++
            row.add(cell.toString()); cell.clear(); rows.add(row); row = mutableListOf()
        } else cell.append(c)
        i++
    }
    if (cell.isNotEmpty() || row.isNotEmpty()) { row.add(cell.toString()); rows.add(row) }
    return rows
}

data class JDate(val y: Int, val m: Int, val d: Int) {
    val key get() = y * 10000 + m * 100 + d
    override fun toString() = "%04d/%02d/%02d".format(Locale.US, y, m, d)
}

object Jal {
    fun fromMillis(ms: Long): JDate {
        val c = PersianCalendar(); c.timeInMillis = ms
        return JDate(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    fun toMillis(j: JDate): Long {
        val c = PersianCalendar(); c.clear()
        c.set(Calendar.YEAR, j.y); c.set(Calendar.MONTH, j.m - 1); c.set(Calendar.DAY_OF_MONTH, j.d)
        c.set(Calendar.HOUR_OF_DAY, 12)
        return c.timeInMillis
    }

    fun today() = fromMillis(System.currentTimeMillis())

    /** زمان دقیق یک روز شمسی در ساعت و دقیقهٔ مشخص (میلی‌ثانیه) */
    fun toMillisAt(j: JDate, h: Int, mi: Int): Long {
        val c = PersianCalendar(); c.clear()
        c.set(Calendar.YEAR, j.y); c.set(Calendar.MONTH, j.m - 1); c.set(Calendar.DAY_OF_MONTH, j.d)
        c.set(Calendar.HOUR_OF_DAY, h); c.set(Calendar.MINUTE, mi)
        return c.timeInMillis
    }

    fun timeStr(ms: Long): String {
        val c = PersianCalendar(); c.timeInMillis = ms
        return "%02d:%02d".format(Locale.US, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    }

    fun monthLen(y: Int, m: Int): Int {
        val c = PersianCalendar(); c.clear()
        c.set(Calendar.YEAR, y); c.set(Calendar.MONTH, m - 1); c.set(Calendar.DAY_OF_MONTH, 1)
        return c.getActualMaximum(Calendar.DAY_OF_MONTH)
    }

    fun addDays(j: JDate, n: Int) = fromMillis(toMillis(j) + n * 86_400_000L)

    fun addMonths(j: JDate, k: Int): JDate {
        val t = j.y * 12 + (j.m - 1) + k
        val y = Math.floorDiv(t, 12)
        val m = Math.floorMod(t, 12) + 1
        return JDate(y, m, minOf(j.d, monthLen(y, m)))
    }

    /** شنبه = 0 ... جمعه = 6 */
    fun weekIdx(j: JDate): Int {
        val c = PersianCalendar(); c.timeInMillis = toMillis(j)
        return c.get(Calendar.DAY_OF_WEEK) % 7
    }

    fun weekday(j: JDate) = WEEKDAYS[weekIdx(j)]

    fun parse(s: String): JDate? {
        val p = fixDigits(s).replace('-', '/').replace('.', '/').trim().split("/")
        if (p.size < 3) return null
        val y0 = p[0].trim().toIntOrNull() ?: return null
        val m = p[1].trim().toIntOrNull() ?: return null
        val d = p[2].trim().toIntOrNull() ?: return null
        val y = if (y0 in 300..999) y0 + 1000 else y0
        if (m !in 1..12 || d !in 1..31) return null
        return JDate(y, m, d)
    }

    /** تاریخ نظافت از ستون «روز» (ماه و سال) و «تاریخ» (روز) */
    fun base(month: String, day: String): JDate? {
        val s = fixDigits(month)
        val y = Regex("\\d{4}").find(s)?.value?.toInt() ?: return null
        val mi = MONTHS.indices.filter { s.contains(MONTHS[it]) }.maxByOrNull { MONTHS[it].length } ?: return null
        val d = fixDigits(day).trim().toIntOrNull() ?: return null
        return JDate(y, mi + 1, d)
    }
}

private fun norm(raw: String) = fixDigits(raw).replace('ي', 'ی').replace('ك', 'ک').replace('\u200c', ' ')

/** تشخیص روز از متن پاسخ مشتری، مثل «فردا»، «شنبه»، «۲۰ آذر» */
fun parseDay(raw: String): JDate? {
    val t = norm(raw)
    val today = Jal.today()
    if (Regex("پس ?فردا").containsMatchIn(t)) return Jal.addDays(today, 2)
    if ("فردا" in t) return Jal.addDays(today, 1)
    if ("امروز" in t) return today
    Regex("(\\d+)\\s*روز\\s*(دیگه|دیگر|بعد)").find(t)?.let { return Jal.addDays(today, it.groupValues[1].toInt()) }
    if (Regex("دو\\s*هفته").containsMatchIn(t)) return Jal.addDays(today, 14)
    if (Regex("هفته\\s*(بعد|دیگه|دیگر)").containsMatchIn(t)) return Jal.addDays(today, 7)
    if (Regex("ماه\\s*(بعد|دیگه|دیگر)").containsMatchIn(t)) return Jal.addDays(today, 30)
    Regex("(\\d{3,4})/(\\d{1,2})/(\\d{1,2})").find(t)?.let {
        return Jal.parse(it.value)
    }
    Regex("(\\d{1,2})\\s*(" + MONTHS.joinToString("|") + ")").find(t)?.let {
        val mi = MONTHS.indexOf(it.groupValues[2]) + 1
        val y = if (mi < today.m) today.y + 1 else today.y
        return JDate(y, mi, it.groupValues[1].toInt().coerceAtMost(Jal.monthLen(y, mi)))
    }
    val w = listOf("یک ?شنبه" to 1, "دو ?شنبه" to 2, "سه ?شنبه" to 3, "چهار ?شنبه" to 4, "پنج ?شنبه" to 5, "جمعه" to 6, "شنبه" to 0)
    for ((rx, idx) in w) if (Regex(rx).containsMatchIn(t)) {
        var dl = (idx - Jal.weekIdx(today) + 7) % 7
        if (dl == 0) dl = 7
        return Jal.addDays(today, dl)
    }
    return null
}

/** برداشت از ستون توضیحات: «اوایل آذر ماه» یا «هر دو ماه یکبار» */
data class Hint(val start: JDate? = null, val end: JDate? = null, val months: Int? = null, val label: String = "")

private fun wordNum(s: String): Int = when (s) {
    "یک", "یه" -> 1; "دو" -> 2; "سه" -> 3; "چهار" -> 4; "پنج" -> 5; "شش" -> 6
    else -> s.toIntOrNull() ?: 1
}

fun noteHint(notes: String, today: JDate): Hint {
    if (notes.isBlank()) return Hint()
    val t = norm(notes)
    var months: Int? = null
    var label = ""
    Regex("هر\\s*(\\d+|یک|یه|دو|سه|چهار|پنج|شش)\\s*ماه").find(t)?.let { months = wordNum(it.groupValues[1]); label = "هر ${months} ماه" }
    if (months == null) Regex("(\\d+|یک|دو|سه|چهار|پنج|شش)\\s*ماه\\s*(ی|یک|یه)?\\s*(بار|یکبار)").find(t)?.let { months = wordNum(it.groupValues[1]); label = "هر ${months} ماه" }
    var start: JDate? = null
    var end: JDate? = null
    Regex("(اوایل|اول|اواسط|وسط|اواخر|آخر)?\\s*(" + MONTHS.joinToString("|") + ")").find(t)?.let {
        val mi = MONTHS.indexOf(it.groupValues[2]) + 1
        val y = if (mi < today.m - 2) today.y + 1 else today.y
        val len = Jal.monthLen(y, mi)
        val (a, b) = when (it.groupValues[1]) {
            "اوایل", "اول" -> 1 to 10
            "اواسط", "وسط" -> 10 to 20
            "اواخر", "آخر" -> 20 to len
            else -> 1 to len
        }
        start = JDate(y, mi, a); end = JDate(y, mi, b)
        label = it.value.trim()
    }
    return Hint(start, end, months, label)
}

private fun tsvField(s: String): String =
    if (s.contains('\t') || s.contains('\n') || s.contains('"')) "\"" + s.replace("\"", "\"\"") + "\"" else s

/** سفارش‌ها: ۱۱ ستون مثل اکسل خودت */
fun ordersTsv(list: List<Order>, header: Boolean): String {
    val sb = StringBuilder()
    if (header) sb.append("روز\tتاریخ\tمشتری\tآدرس\tمبلغ (ریال)\tثابت\tموبایل\tپرسنل معرفی‌شده\tنوع کار\tتوضیحات\tتاریخ\n")
    for (o in list) {
        sb.append(
            listOf(monthLabel(o), o.day, o.customer, o.address, o.amount.toString(), o.landline, o.mobile, o.staff, o.job, o.notes, o.followDate)
                .joinToString("\t") { tsvField(it) }
        ).append('\n')
    }
    return sb.toString()
}

/** ثبت‌شده‌ها: ۱۴ ستون به این ترتیب */
val REG_HEAD = listOf("کد پیگیری", "روز", "تاریخ", "مشتری", "آدرس", "مبلغ", "ثابت", "موبایل", "پرسنل معرفی‌شده", "نوع کار", "تایم", "توضیحات", "حساب", "دریافت شد")

/** «روز» = نام روز هفته (مثلاً یکشنبه) و «تاریخ» = شمارهٔ روز ماه */
fun regRow(o: Order): List<String> = listOf(
    o.code, Jal.base(o.month, o.day)?.let { Jal.weekday(it) } ?: "", o.day, o.customer, o.address,
    if (o.amount == 0L) "" else o.amount.toString(), o.landline, o.mobile, o.staff, o.job, o.time, o.notes,
    if (o.account == 0L) "" else o.account.toString(), o.received
)

fun regTsv(list: List<Order>, header: Boolean): String {
    val sb = StringBuilder()
    if (header) sb.append(REG_HEAD.joinToString("\t")).append('\n')
    for (o in list) sb.append(regRow(o).joinToString("\t") { tsvField(it) }).append('\n')
    return sb.toString()
}

/** «10:30»، «۱۰» یا «10.30» را به 10:30 تبدیل می‌کند؛ خالی = ""؛ نامعتبر = null */
fun normTime(s: String): String? {
    val t = fixDigits(s).trim().replace('.', ':').replace('/', ':')
    if (t.isEmpty()) return ""
    val m = Regex("^(\\d{1,2})(?::(\\d{1,2}))?$").find(t) ?: return null
    val h = m.groupValues[1].toInt()
    val mi = m.groupValues[2].ifEmpty { "0" }.toInt()
    if (h > 23 || mi > 59) return null
    return "%02d:%02d".format(Locale.US, h, mi)
}

private fun faDigits(s: String) = s.map { if (it in '0'..'9') '۰' + (it - '0') else it }.joinToString("")

/** تایم را از متن پاسخ مشتری می‌خواند: «صبح ۹» ← صبح۹ ، «ساعت 10:30» ← 10:30 */
fun parseTime(raw: String): String {
    val t = fixDigits(raw)
    val m = Regex("(صبح|ظهر|عصر|شب)?\\s*ساعت\\s*(\\d{1,2})(?:[:.](\\d{2}))?").find(t)
        ?: Regex("(صبح|ظهر|عصر|شب)\\s*(\\d{1,2})(?:[:.](\\d{2}))?").find(t)
        ?: return ""
    val period = m.groupValues[1]
    val hm = m.groupValues[2] + (if (m.groupValues[3].isNotEmpty()) ":" + m.groupValues[3] else "")
    return if (period.isNotEmpty()) period + faDigits(hm) else (normTime(hm) ?: "")
}

/** کلید مرتب‌سازی برای تایم‌های متنی مثل «صبح۹»؛ تایم خالی آخر می‌رود */
fun timeKey(t: String): Int {
    val d = Regex("(\\d{1,2})(?::(\\d{2}))?").find(fixDigits(t)) ?: return 9999
    var h = d.groupValues[1].toInt()
    val mi = d.groupValues[2].ifEmpty { "0" }.toInt()
    if ((t.contains("عصر") || t.contains("شب")) && h < 12) h += 12
    return h * 60 + mi
}

/** پیام یک روز قبل: {نوع کار}، {تایم} و {نام} جایگزین می‌شوند؛ اگر تایم خالی باشد «ساعت {تایم}» حذف می‌شود */
fun dayMsg(tpl: String, o: Order): String {
    val t = if (o.time.isBlank()) tpl.replace(" ساعت {تایم}", "").replace("{تایم}", "") else tpl.replace("{تایم}", o.time)
    val job = o.job.ifBlank { "خدمات" }
    return t.replace("{نوع کار}", job).replace("{کار}", job).replace("{نام}", o.customer)
}

/** فقط نام ماه از «آذر 1405» یا «آذر کنسل» (بدون سال و بدون کلمهٔ «کنسل»، تا هیچ‌وقت دوبار نوشته نشود) */
fun monthName(m: String): String {
    val clean = m.replace(Regex("کنسل(ی)?"), " ").replace(Regex("[\\d۰-۹]+"), " ").replace(Regex("\\s+"), " ").trim()
    return MONTHS.filter { clean.contains(it) }.maxByOrNull { it.length } ?: clean.ifEmpty { m.trim() }
}

/** متن ستون «روز» در سفارش‌ها: «آذر 1405» یا برای لغو‌شده‌ها «آذر کنسل» */
fun monthLabel(o: Order): String = if (o.cancelled) monthName(o.month) + " کنسل" else o.month

/** آیا دو سفارش مال یک مشتری‌اند؟ (موبایل یا ثابت یکسان، یا نام و آدرس یکسان) */
fun sameCustomer(a: Order, b: Order): Boolean {
    val ma = normPhone(a.mobile)
    if (ma.isNotEmpty() && ma == normPhone(b.mobile)) return true
    val la = normPhone(a.landline)
    if (la.isNotEmpty() && la == normPhone(b.landline)) return true
    val na = a.customer.replace(" ", "").trim()
    val aa = a.address.replace(" ", "").trim()
    return na.isNotEmpty() && aa.isNotEmpty() && na == b.customer.replace(" ", "").trim() && aa == b.address.replace(" ", "").trim()
}
