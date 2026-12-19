package ir.entekhabnik.mobile.ui

import ir.entekhabnik.mobile.*
import java.text.Collator
import java.util.Locale

/** هر ستونِ جدول به یکی از این فیلدها برمی‌گردد (ستون‌های «سفارش‌ها» و «ثبت‌شده‌ها» فرق دارند) */
enum class F { CODE, WEEKDAY, DAY, MONTH, CUSTOMER, ADDRESS, AMOUNT, LANDLINE, MOBILE, STAFF, JOB, TIME, NOTES, ACCOUNT, RECEIVED, FOLLOW }

fun fieldOf(registered: Boolean, col: Int): F =
    if (registered) {
        listOf(F.CODE, F.WEEKDAY, F.DAY, F.CUSTOMER, F.ADDRESS, F.AMOUNT, F.LANDLINE, F.MOBILE, F.STAFF, F.JOB, F.TIME, F.NOTES, F.ACCOUNT, F.RECEIVED)[col]
    } else {
        listOf(F.MONTH, F.DAY, F.CUSTOMER, F.ADDRESS, F.AMOUNT, F.LANDLINE, F.MOBILE, F.STAFF, F.JOB, F.NOTES, F.FOLLOW)[col]
    }

enum class ColType { NUM, DATE, TEXT }

fun colType(registered: Boolean, col: Int): ColType = when (fieldOf(registered, col)) {
    F.AMOUNT, F.ACCOUNT -> ColType.NUM
    F.MONTH, F.DAY, F.WEEKDAY, F.FOLLOW -> ColType.DATE
    else -> ColType.TEXT
}

// ---------------- مرتب‌سازی ----------------

private val FA: Collator = Collator.getInstance(Locale("fa", "IR"))

/** مبلغ و حساب عددی مرتب می‌شوند؛ خانهٔ خالی (صفر) همیشه آخر می‌رود */
private fun numKey(o: Order, f: F): Long? {
    val v = if (f == F.ACCOUNT) o.account else o.amount
    return if (v == 0L) null else v
}

/** ستون‌های تاریخ با منطق تاریخ شمسی (سال، ماه، روز) مرتب می‌شوند، نه به‌صورت متن */
private fun dateKey(o: Order, f: F): Int? = when (f) {
    F.MONTH -> Jal.base(o.month, "1")?.key
    F.DAY, F.WEEKDAY -> Jal.base(o.month, o.day)?.key
    else -> Jal.parse(o.followDate)?.key
}

private fun <T : Comparable<T>> sortNullable(list: List<Order>, asc: Boolean, key: (Order) -> T?): List<Order> {
    val parts = list.partition { key(it) != null }
    val sorted = if (asc) parts.first.sortedBy { key(it) } else parts.first.sortedByDescending { key(it) }
    return sorted + parts.second
}

fun sortOrders(list: List<Order>, registered: Boolean, col: Int, asc: Boolean): List<Order> {
    if (col < 0) return list
    val f = fieldOf(registered, col)
    return when (colType(registered, col)) {
        ColType.NUM -> sortNullable(list, asc) { numKey(it, f) }
        ColType.DATE -> sortNullable(list, asc) { dateKey(it, f) }
        ColType.TEXT -> {
            val parts = list.partition { cellText(it, registered, col).isNotBlank() }
            val cmp = Comparator<Order> { a, b -> FA.compare(cellText(a, registered, col), cellText(b, registered, col)) }
            (if (asc) parts.first.sortedWith(cmp) else parts.first.sortedWith(cmp.reversed())) + parts.second
        }
    }
}

// ---------------- جست‌وجو ----------------

fun normSearch(s: String): String =
    fixDigits(s).replace('ي', 'ی').replace('ك', 'ک').replace('\u200c', ' ').lowercase().trim()

/** جست‌وجو در همهٔ ستون‌های جدول؛ مستقل از فیلتر ستون‌ها و مرتب‌سازی */
fun matchesSearch(o: Order, registered: Boolean, nCols: Int, q: String): Boolean {
    val nq = normSearch(q)
    if (nq.isEmpty()) return true
    return (0 until nCols).any { normSearch(cellText(o, registered, it)).contains(nq) }
}

// ---------------- ویرایش یک خانه ----------------

/** متن اولیهٔ کادر ویرایش (مقدار خام، نه متنِ قالب‌بندی‌شده) */
fun editText(o: Order, registered: Boolean, col: Int): String = when (fieldOf(registered, col)) {
    F.CODE -> o.code
    F.WEEKDAY -> ""
    F.DAY -> o.day
    F.MONTH -> if (o.cancelled) monthLabel(o) else o.month
    F.CUSTOMER -> o.customer
    F.ADDRESS -> o.address
    F.AMOUNT -> if (o.amount == 0L) "" else o.amount.toString()
    F.LANDLINE -> o.landline
    F.MOBILE -> o.mobile
    F.STAFF -> o.staff
    F.JOB -> o.job
    F.TIME -> o.time
    F.NOTES -> o.notes
    F.ACCOUNT -> if (o.account == 0L) "" else o.account.toString()
    F.RECEIVED -> o.received
    F.FOLLOW -> o.followDate
}

fun parseAmount(raw: String): Long? {
    val t = fixDigits(raw).replace(Regex("[,٬\\s]"), "")
    if (t.isEmpty()) return 0L
    val v = t.toDoubleOrNull() ?: return null
    return if (v < 0 || v > 9.0e15) null else v.toLong()
}

/**
 * مقدار تازه را فقط روی همان خانه اعمال می‌کند و بقیهٔ فیلدهای سفارش را دست نمی‌زند.
 * خروجی: (سفارش اصلاح‌شده، null) یا (null، پیام خطا)
 */
fun applyCellEdit(o: Order, registered: Boolean, col: Int, raw: String): Pair<Order?, String?> {
    val t = raw.trim()
    fun ok(x: Order) = Pair<Order?, String?>(x, null)
    fun bad(m: String) = Pair<Order?, String?>(null, m)
    return when (fieldOf(registered, col)) {
        F.WEEKDAY -> bad("روز هفته از روی تاریخ خودکار حساب می‌شود؛ ستون «تاریخ» را ویرایش کن.")
        F.CODE -> ok(o.copy(code = t))
        F.CUSTOMER -> if (t.isEmpty()) bad("نام مشتری نباید خالی باشد.") else ok(o.copy(customer = t))
        F.ADDRESS -> ok(o.copy(address = t))
        F.AMOUNT -> parseAmount(t)?.let { ok(o.copy(amount = it, account = if (o.account == 0L || o.account == o.amount / 4) it / 4 else o.account)) } ?: bad("مبلغ باید عدد باشد (مثلاً 8800000).")
        F.ACCOUNT -> parseAmount(t)?.let { ok(o.copy(account = it)) } ?: bad("حساب باید عدد باشد (مثلاً 2200000).")
        F.LANDLINE -> ok(o.copy(landline = normPhone(t)))
        F.MOBILE -> ok(o.copy(mobile = normPhone(t)))
        F.STAFF -> ok(o.copy(staff = t))
        F.JOB -> ok(o.copy(job = t))
        F.TIME -> ok(o.copy(time = t))
        F.NOTES -> ok(o.copy(notes = t))
        F.RECEIVED -> ok(o.copy(received = t))
        F.FOLLOW ->
            if (t.isEmpty()) ok(o.copy(followDate = ""))
            else Jal.parse(t)?.let { ok(o.copy(followDate = it.toString())) } ?: bad("تاریخ شمسی را مثل 1405/09/20 بنویس.")
        F.DAY -> {
            val d = fixDigits(t).toIntOrNull()
            val b = Jal.base(o.month, "1")
            val max = if (b != null) Jal.monthLen(b.y, b.m) else 31
            if (d == null || d < 1 || d > max) bad("روز باید عددی بین 1 و $max باشد.") else ok(o.copy(day = d.toString()))
        }
        F.MONTH -> {
            if (t.isEmpty()) bad("ماه را بنویس، مثلاً «آذر 1405» یا «آذر کنسل».")
            else if (t.contains("کنسل")) {
                val name = MONTHS.firstOrNull { it == monthName(t) }
                if (name == null) bad("نام ماه را درست بنویس، مثلاً «آذر کنسل».")
                else {
                    val year = Regex("\\d{4}").find(fixDigits(o.month + " " + t))?.value ?: Jal.today().y.toString()
                    ok(o.copy(month = "$name $year", cancelled = true))
                }
            } else if (Jal.base(t, "1") == null) bad("ماه و سال را مثل «آذر 1405» بنویس.")
            else ok(o.copy(month = t, cancelled = false))
        }
    }
}

/** ترتیب پیش‌فرض «ثبت‌شده‌ها»: بر اساس تاریخ (سال، ماه، روز) پشت‌سرهم؛ ردیف‌های هم‌تاریخ به همان ترتیب قبلی می‌مانند و هر ردیف با آدرس خودش یک‌تکه جابه‌جا می‌شود */
fun byDate(list: List<Order>): List<Order> {
    val parts = list.partition { Jal.base(it.month, it.day) != null }
    return parts.first.sortedBy { Jal.base(it.month, it.day)?.key ?: 0 } + parts.second
}

/** فیلتر ستون‌ها و مرتب‌سازی برای جدول‌های «تماس» و «یادآور» (مثل جدول سفارش‌ها) */
fun <T> applyColTools(rows: List<T>, f: Flt, text: (T, Int) -> String, dateKey: (T, Int) -> Int?): List<T> {
    val filtered = if (f.colFilters.isEmpty()) rows else rows.filter { r -> f.colFilters.all { e -> text(r, e.key) == e.value } }
    val col = f.sortCol
    if (col < 0) return filtered
    val dated = filtered.any { dateKey(it, col) != null }
    if (dated) {
        val p = filtered.partition { dateKey(it, col) != null }
        val sorted = if (f.sortAsc) p.first.sortedBy { dateKey(it, col) } else p.first.sortedByDescending { dateKey(it, col) }
        return sorted + p.second
    }
    val p = filtered.partition { text(it, col).isNotBlank() }
    val cmp = Comparator<T> { a, b -> FA.compare(text(a, col), text(b, col)) }
    return (if (f.sortAsc) p.first.sortedWith(cmp) else p.first.sortedWith(cmp.reversed())) + p.second
}
