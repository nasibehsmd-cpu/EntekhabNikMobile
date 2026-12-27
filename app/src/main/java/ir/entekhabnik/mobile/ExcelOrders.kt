package ir.entekhabnik.mobile

/** ورود همهٔ برگه‌های ماهانهٔ «ثبت‌شده‌ها» (فروردین، اردیبهشت، …) از یک فایل اکسل */
object ExcelOrders {
    class Parsed(val orders: List<Order>, val skipped: Int, val sheets: Int)

    private fun clean(s: String) = s.replace("_x000D_", " ").replace(Regex("[\\u200e\\u200f\\u202a-\\u202e]"), "").replace(Regex("\\s+"), " ").trim()
    private fun XCell?.n(): Long = this?.num?.let { Math.round(it) } ?: 0L
    private fun XCell?.t(): String = when {
        this == null -> ""
        num != null -> if (num == Math.rint(num)) num.toLong().toString() else num.toString()
        else -> clean(text)
    }

    fun parse(bytes: ByteArray, year: Int): Parsed {
        val sheets = XlsxReader.read(bytes)
        val out = mutableListOf<Order>()
        var skipped = 0
        var used = 0
        for (s in sheets) {
            val parts = s.name.trim().split(" ")
            val name = parts[0]
            if (name !in MONTHS) continue
            val sheetYear = parts.getOrNull(1)?.let { fixDigits(it).toIntOrNull() }?.takeIf { it in 1300..1600 } ?: year
            // ستون‌ها از روی عنوان‌ها پیدا می‌شوند؛ برگه‌های قدیمی‌تر ستون‌های کمتری دارند
            val col = HashMap<String, Int>()
            var lastHead = 0
            for (c in 1..s.maxCol) {
                val h = normFa(s.at(1, c).t())   // «معرفی‌شده» و «معرفی شده» یکی حساب می‌شوند
                if (h.isNotEmpty()) { col[h] = c; lastHead = c }
            }
            val cust = col[normFa("مشتری")] ?: continue
            val dayCol = col[normFa("تاریخ")] ?: continue
            used++
            fun get(r: Int, key: String) = col[normFa(key)]?.let { s.at(r, it) }
            for (r in 2..s.maxRow) {
                val customer = s.at(r, cust).t()
                val address = get(r, "آدرس").t()
                val mobile = normPhone(get(r, "موبایل").t())
                if (customer.isEmpty() && address.isEmpty() && mobile.isEmpty()) { skipped++; continue }
                val amount = get(r, "مبلغ").n()
                val notes = if (col.containsKey(normFa("توضیحات"))) get(r, "توضیحات").t()
                else (lastHead + 1..lastHead + 2).map { s.at(r, it).t() }.filter { it.isNotEmpty() }.joinToString(" ")
                out.add(Order(
                    month = "$name $sheetYear", day = fixDigits(s.at(r, dayCol).t()), customer = customer, address = address, amount = amount,
                    landline = normPhone(get(r, "ثابت").t()), mobile = mobile, staff = get(r, "پرسنل معرفی شده").t(), job = get(r, "نوع کار").t(),
                    time = get(r, "تایم").t(), notes = notes, code = get(r, "کد پیگیری").t(), received = get(r, "دریافت شد").t(),
                    account = (if (col.containsKey(normFa("حساب"))) get(r, "حساب").n() else 0L).let { if (it == 0L) amount / 4 else it }, registered = true
                ))
            }
        }
        if (used == 0) throw IllegalArgumentException("برگهٔ ماهانه (با ستون‌های مشتری و تاریخ) در فایل نبود")
        return Parsed(out, skipped, used)
    }

    private fun key(o: Order) = "${o.month}|${fixDigits(o.day)}|${normFa(o.customer)}|${normFa(o.address)}|${normFa(o.staff)}|${o.amount}"

    /** ردیف‌های تازه؛ آنچه عیناً در «ثبت‌شده‌ها» هست رد می‌شود تا ورود دوباره تکراری نسازد */
    fun fresh(parsed: List<Order>, existing: List<Order>): Pair<List<Order>, Int> {
        val have = HashMap<String, Int>()
        existing.filter { it.registered }.forEach { have.merge(key(it), 1, Int::plus) }
        val out = mutableListOf<Order>()
        var dup = 0
        for (o in parsed) {
            val k = key(o)
            val c = have[k] ?: 0
            if (c > 0) { have[k] = c - 1; dup++ } else out.add(o)
        }
        return out to dup
    }
}
