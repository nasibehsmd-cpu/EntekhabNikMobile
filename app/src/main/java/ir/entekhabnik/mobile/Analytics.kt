package ir.entekhabnik.mobile

/** گزارش و پاسخ‌های تحلیلی از اطلاعات واقعی پایگاه داده (مدل فقط نوع پرسش را تشخیص می‌دهد، عددها را برنامه می‌شمارد) */
object Analytics {
    private fun dateOf(o: Order): JDate? = Jal.base(o.month, o.day)
    private fun fmtDate(d: JDate) = "${Jal.weekday(d)} $d"
    private fun monthLabelOf(d: JDate) = "${MONTHS.getOrElse(d.m - 1) { "" }} ${d.y}"

    /** نام نمایشی پرسنلِ یک سفارش؛ اگر در فهرست پرسنل باشد همان نام، وگرنه متن خود سفارش */
    private fun staffNames(field: String, staff: List<Staff>): List<String> {
        val (found, unknown) = assignedStaff(field, staff)
        return found.map { it.name } + unknown.filter { it.isNotBlank() }
    }

    private fun counts(items: List<String>) = items.filter { it.isNotBlank() }.groupingBy { it }.eachCount()
        .entries.sortedByDescending { it.value }.joinToString("، ") { "${it.key} (${it.value} بار)" }

    /** مشتریان مطابق متن؛ هر گروه = یک مشتری */
    fun find(query: String, all: List<Order>): List<List<Order>> {
        var rows = matchRows(query, all)
        if (rows.isEmpty()) {
            val q = normFa(query)
            if (q.isNotEmpty()) rows = all.filter { normFa("${it.customer} ${it.address}").contains(q) }
        }
        return rows.groupBy { normFa(it.customer) }.values.toList()
    }

    private fun one(rows: List<Order>, staff: List<Staff>, today: JDate): String {
        val reg = rows.filter { it.registered && !it.cancelled }.mapNotNull { o -> dateOf(o)?.let { it to o } }.sortedBy { it.first.key }
        val cancelled = rows.count { it.cancelled }
        val leads = rows.filter { !it.registered && !it.cancelled }
        val first = rows.first()
        val sb = StringBuilder()
        sb.append("📋 ${first.customer}\n")
        val addr = rows.map { it.address.trim() }.filter { it.isNotEmpty() }.distinct()
        if (addr.isNotEmpty()) sb.append("آدرس: ${addr.joinToString(" | ")}\n")
        val ph = rows.flatMap { listOf(it.mobile, it.landline) }.filter { it.isNotBlank() }.distinct()
        if (ph.isNotEmpty()) sb.append("تلفن: ${ph.joinToString("، ")}\n")
        if (reg.isEmpty()) {
            sb.append("خدماتِ ثبت‌شده‌ای در سابقه نیست.\n")
        } else {
            sb.append("تعداد خدمات: ${reg.size} بار")
            if (cancelled > 0) sb.append(" (کنسل‌شده: $cancelled)")
            sb.append('\n')
            val byMonth = reg.groupBy { monthLabelOf(it.first) }
            sb.append("ماه‌ها: " + byMonth.entries.joinToString("، ") { (m, l) -> if (l.size > 1) "$m (${l.size} بار)" else m } + "\n")
            sb.append("تاریخ‌ها: " + reg.takeLast(15).joinToString("، ") { it.first.toString() } + (if (reg.size > 15) " …" else "") + "\n")
            val total = reg.sumOf { it.second.amount }
            sb.append("جمع مبلغ: ${java.text.NumberFormat.getInstance(java.util.Locale.US).format(total)} ریال\n")
            sb.append("پرسنل: ${counts(reg.flatMap { staffNames(it.second.staff, staff) }).ifEmpty { "ثبت نشده" }}\n")
            val jobs = counts(reg.map { it.second.job })
            if (jobs.isNotEmpty()) sb.append("نوع کار: $jobs\n")
            reg.lastOrNull { it.first.key <= today.key }?.let { last ->
                sb.append("آخرین خدمت: ${fmtDate(last.first)} — ${staffNames(last.second.staff, staff).joinToString("، ").ifEmpty { "بدون پرسنل" }}\n")
            }
            reg.firstOrNull { it.first.key > today.key }?.let { sb.append("خدمت بعدی: ${fmtDate(it.first)} — ${staffNames(it.second.staff, staff).joinToString("، ").ifEmpty { "بدون پرسنل" }}\n") }
        }
        leads.mapNotNull { o -> Jal.parse(o.nextDate)?.let { it to o } }.minByOrNull { it.first.key }?.let { sb.append("پیگیری بعدی: ${it.first}\n") }
        return sb.toString().trimEnd()
    }

    fun report(query: String, all: List<Order>, staff: List<Staff>, today: JDate): String {
        val groups = find(query, all)
        if (groups.isEmpty()) return "مشتری‌ای با این نام و آدرس پیدا نشد."
        val shown = groups.take(3)
        return shown.joinToString("\n\n") { one(it, staff, today) } +
            if (groups.size > 3) "\n\n… و ${groups.size - 3} مشتری مشابه دیگر؛ نام یا آدرس را دقیق‌تر بگو." else ""
    }

    fun whoStaff(query: String, all: List<Order>, staff: List<Staff>, today: JDate): String {
        val groups = find(query, all)
        if (groups.isEmpty()) return "مشتری‌ای با این نام و آدرس پیدا نشد."
        return groups.take(4).joinToString("\n") { rows ->
            val reg = rows.filter { it.registered && !it.cancelled }.mapNotNull { o -> dateOf(o)?.let { it to o } }.sortedBy { it.first.key }
            val name = rows.first().customer
            if (reg.isEmpty()) {
                val st = rows.flatMap { staffNames(it.staff, staff) }.distinct()
                "$name: سفارش ثبت‌شده‌ای نیست" + if (st.isNotEmpty()) "؛ پرسنل در سفارش‌ها: ${st.joinToString("، ")}" else ""
            } else {
                val pick = reg.firstOrNull { it.first.key >= today.key }?.first ?: reg.last().first
                val sameDay = reg.filter { it.first.key == pick.key }
                val names = sameDay.flatMap { staffNames(it.second.staff, staff) }.distinct()
                val kind = if (pick.key >= today.key) "کار بعدی" else "آخرین کار"
                val past = reg.filter { it.first.key != pick.key }.flatMap { staffNames(it.second.staff, staff) }.distinct().filter { it !in names }
                "$name — $kind (${fmtDate(pick)}): ${names.joinToString("، ").ifEmpty { "پرسنلی ثبت نشده" }}" +
                    if (past.isNotEmpty()) "\nقبلاً هم رفته‌اند: ${past.joinToString("، ")}" else ""
            }
        }
    }
}
