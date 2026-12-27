package ir.entekhabnik.mobile

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

class RegPlan(val orders: List<Order>, val note: String)
class StaffSel(val display: String, val matches: (Order) -> Boolean)

/** حافظهٔ دستیار: نام‌هایی که برایش انتخاب می‌کنید و یادداشت‌ها */
object AiMemory {
    private fun sp(c: Context) = c.getSharedPreferences("enik-ai-mem", 0)
    private fun list(c: Context, k: String): List<String> = try {
        val a = JSONArray(sp(c).getString(k, "[]")); (0 until a.length()).map { a.getString(it) }
    } catch (e: Exception) { emptyList() }
    private fun put(c: Context, k: String, l: List<String>) { sp(c).edit().putString(k, JSONArray(l).toString()).apply() }

    fun name(c: Context): String = sp(c).getString("name", "دستیار") ?: "دستیار"
    fun aliases(c: Context): List<String> = list(c, "aliases")
    fun setName(c: Context, n: String) {
        val a = (aliases(c) + n).distinct().takeLast(12)
        put(c, "aliases", a); sp(c).edit().putString("name", n).apply()
    }
    fun notes(c: Context): List<String> = list(c, "notes")
    fun addNote(c: Context, n: String) { put(c, "notes", (notes(c) + n.trim().take(300)).takeLast(30)) }
    fun clear(c: Context) { sp(c).edit().clear().apply() }

    /** زمینه‌ای که همراه هر پرسش به Worker می‌رود (کوتاه) */
    fun context(c: Context, last: String): JSONObject = JSONObject()
        .put("name", name(c)).put("aliases", JSONArray(aliases(c).takeLast(5)))
        .put("notes", JSONArray(notes(c).takeLast(8).map { it.take(120) })).put("last", last.take(60))
}

/** مغز دستیار: همهٔ پاسخ‌ها از اطلاعات واقعی برنامه ساخته می‌شود؛ مدل فقط نوع پرسش را تشخیص می‌دهد */
object AiBrain {
    private val NOISE: Set<String> = (words(
        "آقای آقا خانم جناب رو را برای ثبت کن کنید کنم کنسل لغو حذف فردا پس امروز روز روزهای روزای ساعت صبح عصر ظهر شب " +
            "جواب همان و یا از به در با هم دیگه نظافت راه پله زنگ زدی گزارش درباره مورد پرسنل نیرو کیه کیست کی چند بار " +
            "خدمات خدمت خواسته خواست ماه ماهها ها های این آن اینو همین همون اون تاریخچه سابقه چه کدام کدوم بیار بیاور برام بده بدی " +
            "نشون نشان بگو بگیر شماره تماس تلفن موبایل مبلغ چنده چقدره چقدر حساب آخرین آخر توضیحات توضیح آدرس کامل کاملشو لطفا مثلا " +
            "بعد قبل فقط یک دو سه مشتری مشتریان بیشترین کمترین آمار دارن داره هست هستن است بود بوده شد شده " +
            "شنبه یکشنبه دوشنبه چهارشنبه پنجشنبه جمعه"
    ) + MONTHS.flatMap { words(it) }).toSet()

    private val PRONOUNS = setOf("اینو", "این", "همین", "همون", "اون", "ایشون", "همونو", "اینم")

    private fun n(v: Long) = NumberFormat.getInstance(Locale.US).format(v)
    private fun compact(s: String) = normFa(s).replace(" ", "")
    private fun dateOf(o: Order): JDate? = Jal.base(o.month, o.day)
    private fun monthName(o: Order) = o.month.trim().split(" ").firstOrNull().orEmpty()
    private fun live(rows: List<Order>) = rows.filter { it.registered && !it.cancelled }
    private fun fmtDate(d: JDate) = "${Jal.weekday(d)} $d"

    fun refersToLast(text: String) = words(text).any { it in PRONOUNS }

    // ---------- پیدا کردن مشتری ----------
    private fun lev(a: String, b: String, limit: Int): Int {
        if (abs(a.length - b.length) > limit) return limit + 1
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1); cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }

    /** نزدیک‌ترین واژهٔ شناخته‌شده؛ در تساوی، واژهٔ پرتکرارتر (واژه‌های نام مشتری سه برابر وزن دارند) */
    private fun nearest(t: String, freq: Map<String, Int>): String? {
        if (t.length < 3) return null
        val lim = if (t.length >= 6) 2 else 1
        var best: String? = null; var bd = lim + 1
        for ((v, f) in freq) {
            if (abs(v.length - t.length) > lim) continue
            val d = lev(t, v, lim)
            if (d < bd || (d == bd && best != null && f > (freq[best] ?: 0))) { bd = d; best = v }
        }
        return best
    }

    private fun groups(rows: List<Order>): List<List<Order>> =
        rows.groupBy { compact(it.customer) }.values.sortedByDescending { g -> g.count { it.registered && !it.cancelled } }

    /**
     * مشتری را از روی شمارهٔ تماس، یا نام (و هر بخش از آدرس) پیدا می‌کند.
     * ترتیب: شماره ← همهٔ واژه‌ها ← نام + نرم‌کردن با آدرس ← اصلاح غلط املایی ← شامل‌بودن متن.
     */
    fun find(query: String, all: List<Order>): List<List<Order>> {
        val phone = findPhone(query)
        if (phone.isNotEmpty()) {
            val hit = all.filter { normPhone(it.mobile) == phone || normPhone(it.landline) == phone }
            if (hit.isNotEmpty()) return groups(hit)
        }
        val tokens = words(query).filter { it !in NOISE && it.length >= 2 && !it.all { ch -> ch.isDigit() } }
        if (tokens.isEmpty()) return emptyList()
        val cw = all.map { words(it.customer).toSet() }
        val aw = all.map { words(it.address).toSet() }
        val vocabC = cw.flatten().toSet()
        val vocabA = aw.flatten().toSet()
        val freq = HashMap<String, Int>()
        cw.forEach { w -> w.forEach { freq[it] = (freq[it] ?: 0) + 3 } }
        aw.forEach { w -> w.forEach { freq[it] = (freq[it] ?: 0) + 1 } }

        fun search(tk: List<String>): List<Int> {
            val nameT = tk.filter { it in vocabC }
            val addrT = tk.filter { it !in vocabC && it in vocabA }
            var cand: List<Int> = if (nameT.isNotEmpty()) all.indices.filter { cw[it].containsAll(nameT) } else emptyList()
            if (cand.isEmpty()) cand = all.indices.filter { i -> val u = cw[i] + aw[i]; tk.all { it in u } && tk.any { it in cw[i] } }
            if (addrT.isNotEmpty() && cand.isNotEmpty()) {
                val narrow = cand.filter { i -> addrT.all { it in aw[i] || it in cw[i] } }
                if (narrow.isNotEmpty()) cand = narrow
            }
            return cand
        }

        // واژهٔ ناشناخته (غلط املایی) اول به نزدیک‌ترین واژهٔ شناخته‌شده اصلاح می‌شود تا بی‌صدا نادیده گرفته نشود
        val fixed = tokens.map { t -> if (t in freq) t else nearest(t, freq) ?: t }
        var hit = search(fixed)
        if (hit.isEmpty() && fixed != tokens) hit = search(tokens)
        if (hit.isEmpty()) {
            val q = normFa(query)
            if (q.length >= 3) hit = all.indices.filter { normFa("${all[it].customer} ${all[it].address}").contains(q) }
        }
        return groups(hit.map { all[it] })
    }

    // ---------- تاریخ‌ها ----------
    /** «۵ و ۱۲ و ۱۹ و ۲۶ دی» → چهار تاریخ؛ سال و ماه از خود برنامه تعیین می‌شود نه مدل */
    fun parseDates(text: String, today: JDate): List<JDate> {
        var t = fixDigits(text)
        t = t.replace(Regex("0?9\\d{9}"), " ").replace(Regex("\\d{1,2}:\\d{2}"), " ")
            .replace(Regex("ساعت\\s*\\d+"), " ").replace(Regex("مبلغ\\s*[\\d,٬]+"), " ")
            .replace(Regex("\\d{1,3}([,٬]\\d{3})+"), " ")
        val yr = Regex("(?<!\\d)(1[34]\\d\\d)(?!\\d)").find(t)?.groupValues?.get(1)?.toInt()
        t = t.replace(Regex("(?<!\\d)1[34]\\d\\d(?!\\d)"), " ")
        val nt = normFa(t)
        val mi = words(nt).firstNotNullOfOrNull { w -> MONTHS.indexOfFirst { normFa(it) == w }.takeIf { it >= 0 } }
        val days = Regex("(?<!\\d)(\\d{1,2})(?!\\d)").findAll(nt).map { it.groupValues[1].toInt() }.filter { it in 1..31 }.distinct().toList()
        if (days.isEmpty()) return parseDay(text, today)?.let { listOf(it) } ?: emptyList()
        var y = yr ?: today.y
        var m = if (mi != null) mi + 1 else 0
        if (m == 0) {
            m = when {
                nt.contains("ماه بعد") -> today.m + 1
                days.all { it >= today.d } -> today.m
                else -> today.m + 1
            }
        } else if (yr == null && m < today.m) y++
        if (m > 12) { m -= 12; y++ }
        return days.filter { it <= Jal.monthLen(y, m) }.map { JDate(y, m, it) }.sortedBy { it.key }
    }

    private fun monthFilter(text: String, today: JDate): String? {
        val ws = words(text)
        ws.forEach { w -> MONTHS.firstOrNull { normFa(it) == w }?.let { return it } }
        val t = normFa(text)
        if (t.contains("این ماه") || t.contains("ماه جاری")) return MONTHS[today.m - 1]
        if (t.contains("ماه قبل") || t.contains("ماه گذشته")) return MONTHS[(today.m + 10) % 12]
        return null
    }

    // ---------- ثبت خودکار با اطلاعات کم ----------
    private fun jobsIn(text: String, all: List<Order>): String {
        val jobs = (all.map { it.job.trim() }.filter { it.isNotEmpty() && it.length <= 25 } + listOf("راه پله", "منزل", "کارخانه")).distinct()
        return jobs.filter { hasPhrase(text, it) }.maxByOrNull { it.length } ?: ""
    }

    /**
     * سفارش‌های تازه برای هر تاریخ را از روی آخرین سفارش همان مشتری می‌سازد (آدرس، پرسنل، نوع کار، ساعت، مبلغ).
     * اگر در پیام پرسنل، ساعت، نوع کار یا مبلغ گفته شده باشد همان جایگزین می‌شود؛ سفارش تکراری ساخته نمی‌شود.
     */
    fun planRegister(group: List<Order>, text: String, dates: List<JDate>, staff: List<Staff>, all: List<Order>): RegPlan {
        val liveRows = live(group)
        val last = liveRows.maxWithOrNull(compareBy<Order>({ dateOf(it)?.key ?: 0 }, { it.id })) ?: group.maxByOrNull { it.id }
            ?: return RegPlan(emptyList(), "مشتری پیدا نشد.")
        val lastKey = dateOf(last)?.key
        val tpl = (if (liveRows.isNotEmpty()) liveRows.filter { dateOf(it)?.key == lastKey && normFa(it.address) == normFa(last.address) } else listOf(last)).ifEmpty { listOf(last) }
        val told = staffInText(text, staff)
        val time = parseTime(text)
        val job = jobsIn(text, all)
        val amount = Regex("مبلغ\\s*([\\d,٬]+)").find(fixDigits(text))?.groupValues?.get(1)?.let { num(it) }?.takeIf { it > 0 }
        val base = if (told.isNotEmpty()) told.map { s -> last.copy(staff = s.name) } else tpl
        val today = Jal.today()
        val made = mutableListOf<Order>()
        val skipped = mutableListOf<String>()
        for (d in dates) {
            val label = "${MONTHS[d.m - 1]} ${d.y}"
            for (r in base) {
                val dup = all.any {
                    it.registered && !it.cancelled && normFa(it.customer) == normFa(r.customer) && normFa(it.address) == normFa(r.address) &&
                        it.month == label && fixDigits(it.day) == d.d.toString() && normFa(it.staff) == normFa(r.staff)
                }
                if (dup) { skipped.add("${d.d} ${MONTHS[d.m - 1]}"); continue }
                val amt = amount ?: r.amount
                made.add(r.copy(id = 0, month = label, day = d.d.toString(), registered = true, cancelled = false, staffSmsSent = false, notes = "",
                    followDate = today.toString(), nextDate = "", status = "باقی بماند", received = "",
                    time = time.ifEmpty { r.time }, job = job.ifEmpty { r.job }, amount = amt, account = if (amount != null || r.account == 0L) amt / 4 else r.account))
            }
        }
        val addrs = group.map { normFa(it.address) }.filter { it.isNotEmpty() }.distinct().size
        val sb = StringBuilder()
        sb.append("مشتری: ${last.customer}\nآدرس: ${last.address.ifBlank { "—" }}\n")
        sb.append("پرسنل: ${base.map { it.staff }.distinct().joinToString("، ").ifBlank { "ثبت نشده" }}")
        sb.append(" | ساعت: ${time.ifEmpty { last.time }.ifBlank { "—" }} | نوع کار: ${job.ifEmpty { last.job }.ifBlank { "—" }}")
        sb.append(" | مبلغ: ${n(amount ?: last.amount)}\n")
        sb.append("تاریخ‌ها: ${made.map { "${it.day} ${it.month.substringBefore(' ')}" }.distinct().joinToString("، ")}")
        if (skipped.isNotEmpty()) sb.append("\nتکراری و رد شد: ${skipped.distinct().joinToString("، ")}")
        if (addrs > 1) sb.append("\n⚠️ این مشتری چند آدرس دارد؛ آدرس آخرین سفارش استفاده شد.")
        if (last.amount == 0L && amount == null) sb.append("\n⚠️ مبلغ ثبت نشد (صفر)؛ اگر لازم است بگو «مبلغ ... ».")
        return RegPlan(made, if (made.isEmpty()) "همهٔ این تاریخ‌ها قبلاً ثبت شده بودند.\n$sb" else sb.toString())
    }

    // ---------- پرسنل ----------
    private val SPLIT = Regex("[،,/+؛;&\\-]|\\s+و\\s+")

    fun resolveStaff(arg: String, text: String, staff: List<Staff>, all: List<Order>): StaffSel? {
        val names = (staff.map { it.name } + all.flatMap { it.staff.split(SPLIT) }.map { it.trim() }.filter { it.isNotEmpty() }).distinctBy { compact(it) }
        val toks = words("$arg $text").filter { it !in NOISE && it.length >= 3 }
        if (toks.isEmpty() || names.isEmpty()) return null
        val joined = toks.joinToString("")
        var best: String? = null; var bestScore = 0
        for (nm in names) {
            val c = compact(nm)
            if (c.length < 3) continue
            var sc = 0
            if (joined.contains(c)) sc = 100 + c.length
            else for (tk in toks) {
                val tc = compact(tk)
                if (c == tc) sc = maxOf(sc, 90)
                else if (tc.length >= 3 && c.contains(tc)) sc = maxOf(sc, 40 + tc.length)
                else if (c.length >= 4 && tc.contains(c)) sc = maxOf(sc, 30 + c.length)
            }
            if (sc > bestScore) { bestScore = sc; best = nm }
        }
        val b = best ?: return null
        val bc = compact(b)
        return StaffSel(b) { o -> o.staff.split(SPLIT).any { val c = compact(it); c == bc || (bc.length >= 4 && c.contains(bc)) } }
    }

    // ---------- آمار ----------
    fun topCustomers(arg: String, text: String, all: List<Order>, staff: List<Staff>, today: JDate): String {
        val sel = resolveStaff(arg, text, staff, all) ?: return "نام پرسنل را متوجه نشدم؛ مثلاً بگو «مشتریان جانی».\n"
        val month = monthFilter(text, today)
        var rows = live(all).filter { sel.matches(it) }
        if (month != null) rows = rows.filter { monthName(it) == month }
        if (rows.isEmpty()) return "برای ${sel.display}${month?.let { " در $it" } ?: ""} سفارش ثبت‌شده‌ای پیدا نشد."
        val by = rows.groupBy { normFa(it.customer) }
        val top = by.entries.sortedByDescending { it.value.size }.take(10)
        return "مشتریان ${sel.display}${month?.let { " در $it" } ?: ""}: ${rows.size} کار برای ${by.size} مشتری\n" +
            top.mapIndexed { i, e -> "${i + 1}) ${e.value.first().customer} — ${e.value.size} بار، جمع ${n(e.value.sumOf { it.amount })} ریال" }.joinToString("\n")
    }

    fun staffReport(arg: String, text: String, all: List<Order>, staff: List<Staff>, today: JDate): String {
        val sel = resolveStaff(arg, text, staff, all) ?: return "نام پرسنل را متوجه نشدم."
        val month = monthFilter(text, today)
        var rows = live(all).filter { sel.matches(it) }
        if (month != null) rows = rows.filter { monthName(it) == month }
        if (rows.isEmpty()) return "برای ${sel.display} سفارش ثبت‌شده‌ای پیدا نشد."
        val byMonth = rows.groupBy { it.month.trim() }.entries.sortedBy { Jal.base(it.key, "1")?.key ?: 0 }
        val top = rows.groupBy { normFa(it.customer) }.entries.sortedByDescending { it.value.size }.take(5)
        return "گزارش ${sel.display}${month?.let { " (${it})" } ?: ""}\n" +
            "تعداد کار: ${rows.size} | مشتری متفاوت: ${rows.map { normFa(it.customer) }.distinct().size}\n" +
            "جمع مبلغ: ${n(rows.sumOf { it.amount })} ریال | جمع حساب: ${n(rows.sumOf { it.account })}\n" +
            "ماهانه: " + byMonth.joinToString("، ") { "${it.key.substringBefore(' ')} ${it.value.size}" } + "\n" +
            "بیشترین مشتریان: " + top.joinToString("، ") { "${it.value.first().customer} (${it.value.size})" }
    }

    fun monthReport(arg: String, text: String, all: List<Order>, staff: List<Staff>, today: JDate): String {
        val name = MONTHS.firstOrNull { hasPhrase(arg, it) } ?: monthFilter(text, today) ?: MONTHS[today.m - 1]
        val prevName = MONTHS[(MONTHS.indexOf(name) + 11) % 12]
        val rows = live(all).filter { monthName(it) == name }
        if (rows.isEmpty()) return "برای $name سفارش ثبت‌شده‌ای پیدا نشد."
        val prev = live(all).filter { monthName(it) == prevName }
        val canc = all.count { it.cancelled && monthName(it) == name }
        val firstSeen = live(all).groupBy { normFa(it.customer) }.mapValues { e -> e.value.minOf { Jal.base(it.month, it.day)?.key ?: Int.MAX_VALUE } }
        val monthKey = rows.mapNotNull { dateOf(it)?.key }.minOrNull()?.div(100)
        val newCustomers = rows.map { normFa(it.customer) }.distinct().count { c -> monthKey != null && (firstSeen[c] ?: 0) / 100 == monthKey }
        val byStaff = rows.flatMap { o -> o.staff.split(SPLIT).map { it.trim() }.filter { it.isNotEmpty() }.map { it to o } }
            .groupBy { compact(it.first) }.entries.sortedByDescending { it.value.size }.take(8)
        val topC = rows.groupBy { normFa(it.customer) }.entries.sortedByDescending { it.value.size }.take(5)
        val days = rows.groupBy { it.day }.entries.sortedByDescending { it.value.size }.take(3)
        val sb = StringBuilder("گزارش $name\n")
        sb.append("تعداد کار: ${rows.size} | مشتری متفاوت: ${rows.map { normFa(it.customer) }.distinct().size} | مشتری جدید: $newCustomers | کنسل: $canc\n")
        sb.append("جمع مبلغ: ${n(rows.sumOf { it.amount })} ریال | جمع حساب: ${n(rows.sumOf { it.account })} | میانگین هر کار: ${n(rows.sumOf { it.amount } / rows.size)}\n")
        sb.append("دریافت‌شده: ${rows.count { it.received.isNotBlank() }} از ${rows.size}\n")
        if (prev.isNotEmpty()) {
            val d = rows.size - prev.size; val a = rows.sumOf { it.amount } - prev.sumOf { it.amount }
            sb.append("نسبت به $prevName: ${if (d >= 0) "+" else ""}$d کار، ${if (a >= 0) "+" else ""}${n(a)} ریال\n")
        }
        sb.append("پرسنل: " + byStaff.joinToString("، ") { "${it.value.first().first} ${it.value.size}" } + "\n")
        sb.append("بیشترین مشتریان: " + topC.joinToString("، ") { "${it.value.first().customer} (${it.value.size})" } + "\n")
        sb.append("شلوغ‌ترین روزها: " + days.joinToString("، ") { "${it.key} (${it.value.size} کار)" })
        val jobs = rows.groupingBy { it.job.ifBlank { "نامشخص" } }.eachCount().entries.sortedByDescending { it.value }.take(5)
        sb.append("\nنوع کار: " + jobs.joinToString("، ") { "${it.key} ${it.value}" })
        return sb.toString()
    }

    // ---------- اطلاعات یک مشتری ----------
    private fun fieldOf(field: String, raw: String): String {
        val f = normFa(field)
        val t = normFa(raw)
        return when {
            f.contains("phone") || f.contains("تلفن") || f.contains("شماره") || f.contains("mobile") -> "phone"
            f.contains("address") || f.contains("آدرس") -> "address"
            f.contains("amount") || f.contains("مبلغ") -> "amount"
            f.contains("note") || f.contains("توضیح") -> "notes"
            f.contains("staff") || f.contains("پرسنل") -> "staff"
            f.contains("last") -> "last"
            f.isNotEmpty() && f != "all" -> "all"
            t.contains("شماره") || t.contains("تلفن") || t.contains("موبایل") || t.contains("تماس") -> "phone"
            t.contains("آدرس") -> "address"
            t.contains("مبلغ") || t.contains("چنده") || t.contains("چقدر") -> "amount"
            t.contains("توضیح") -> "notes"
            t.contains("پرسنل") || t.contains("نیرو") -> "staff"
            else -> "all"
        }
    }

    fun customerInfo(groups: List<List<Order>>, field: String, raw: String, staff: List<Staff>, today: JDate): String {
        val f = fieldOf(field, raw)
        return groups.take(3).joinToString("\n\n") { g ->
            val first = g.first()
            val reg = live(g).mapNotNull { o -> dateOf(o)?.let { it to o } }.sortedBy { it.first.key }
            val ordered = g.sortedWith(compareBy<Order>({ dateOf(it)?.key ?: 0 }, { it.id }))
            val head = "📋 ${first.customer}"
            fun staffOf(o: Order) = assignedStaff(o.staff, staff).let { (a, u) -> (a.map { it.name } + u).joinToString("، ") }.ifBlank { "—" }
            when (f) {
                "phone" -> {
                    val m = g.map { it.mobile }.filter { it.isNotBlank() }.distinct()
                    val l = g.map { it.landline }.filter { it.isNotBlank() }.distinct()
                    "$head\nموبایل: ${m.joinToString("، ").ifEmpty { "ثبت نشده" }}\nثابت: ${l.joinToString("، ").ifEmpty { "ثبت نشده" }}"
                }
                "address" -> {
                    val a = g.map { it.address.trim() }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
                    "$head\n" + if (a.isEmpty()) "آدرسی ثبت نشده." else a.joinToString("\n") { "• ${it.key}" + if (a.size > 1) " (${it.value} بار)" else "" }
                }
                "amount" -> {
                    val am = reg.map { it.second.amount }.filter { it > 0 }
                    if (am.isEmpty()) "$head\nمبلغی ثبت نشده."
                    else {
                        val lastR = reg.last { it.second.amount > 0 }
                        val common = am.groupingBy { it }.eachCount().maxByOrNull { it.value }!!
                        "$head\nآخرین مبلغ: ${n(lastR.second.amount)} ریال (${lastR.first})\nمبلغ رایج: ${n(common.key)} (${common.value} بار)\n" +
                            "بازه: ${n(am.min())} تا ${n(am.max())} | میانگین: ${n(am.sum() / am.size)}\nپنج مبلغ آخر: ${am.takeLast(5).joinToString("، ") { n(it) }}"
                    }
                }
                "notes" -> {
                    val withNotes = ordered.filter { it.notes.isNotBlank() }
                    if (withNotes.isEmpty()) "$head\nتوضیحاتی ثبت نشده."
                    else withNotes.takeLast(3).reversed().joinToString("\n", prefix = "$head\n") { "• «${it.notes}» (${dateOf(it)?.toString() ?: it.month}، ${staffOf(it)})" }
                }
                "staff" -> {
                    val c = reg.flatMap { staffOf(it.second).split("، ") }.filter { it != "—" }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
                    val upcoming = reg.firstOrNull { it.first.key >= today.key }
                    "$head\nپرسنل: ${c.joinToString("، ") { "${it.key} (${it.value} بار)" }.ifEmpty { "ثبت نشده" }}" +
                        (upcoming?.let { "\nکار بعدی: ${fmtDate(it.first)} — ${staffOf(it.second)}" } ?: "") +
                        (reg.lastOrNull { it.first.key < today.key }?.let { "\nآخرین کار: ${fmtDate(it.first)} — ${staffOf(it.second)}" } ?: "")
                }
                "last" -> {
                    val l = reg.lastOrNull { it.first.key <= today.key }
                    "$head\n" + (l?.let { "آخرین خدمت: ${fmtDate(it.first)} — ${staffOf(it.second)} — ${it.second.job} ${it.second.time}" } ?: "خدمتی ثبت نشده.")
                }
                else -> {
                    val sb = StringBuilder(head)
                    sb.append("\nآدرس: ${g.map { it.address.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" | ").ifEmpty { "—" }}")
                    sb.append("\nتلفن: ${g.flatMap { listOf(it.mobile, it.landline) }.filter { it.isNotBlank() }.distinct().joinToString("، ").ifEmpty { "—" }}")
                    sb.append("\nتعداد خدمات: ${reg.size}")
                    reg.lastOrNull { it.first.key <= today.key }?.let { sb.append("\nآخرین خدمت: ${fmtDate(it.first)} — ${staffOf(it.second)} — ${it.second.job} — ${n(it.second.amount)} ریال") }
                    reg.firstOrNull { it.first.key > today.key }?.let { sb.append("\nخدمت بعدی: ${fmtDate(it.first)} — ${staffOf(it.second)}") }
                    ordered.lastOrNull { it.notes.isNotBlank() }?.let { sb.append("\nآخرین توضیح: «${it.notes}»") }
                    sb.toString()
                }
            }
        }
    }

    // ---------- حساب‌ها ----------
    fun accountBalance(arg: String, text: String, rows: List<Entry>, people: List<Account>): String {
        if (people.isEmpty()) return "حساب‌ها هنوز وارد برنامه نشده‌اند (💰 ← ⚙ عملیات)."
        val ms = months(rows)
        val t = normFa("$arg $text")
        val bal = people.associateWith { balanceOf(it, rows, ms) }
        val toks = words("$arg $text").filter { it !in NOISE && it.length >= 3 }
        val wantCust = t.contains("مشتریان")
        val wantAll = t.contains("حساب کل") || (toks.isEmpty() && !wantCust)
        val picked: Account? = when {
            wantCust -> people.firstOrNull { it.kind == "CUSTOMERS" }
            else -> people.filter { it.kind != "CUSTOMERS" }.map { a ->
                val c = compact(a.name)
                val sc = toks.maxOfOrNull { tk -> val tc = compact(tk); if (tc == c) 100 else if (c.contains(tc)) 50 + tc.length else if (tc.contains(c) && c.length >= 3) 40 else 0 } ?: 0
                a to sc
            }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
        }
        if (picked == null) {
            if (!wantAll) return "حسابی با این نام پیدا نشد."
            val partners = people.filter { it.kind == "PARTNER" }
            val others = people.filter { it.kind != "PARTNER" }.sumOf { bal[it] ?: 0L }
            return "حساب کل\n" + partners.joinToString("\n") { "${it.name}: ${n(bal[it] ?: 0L)}" } +
                "\nجمع پرسنل و مشتریان: ${n(others)}\n" + if (partners.sumOf { bal[it] ?: 0L } == others) "✓ حساب‌ها می‌خواند." else "⚠️ اختلاف: ${n(partners.sumOf { bal[it] ?: 0L } - others)}"
        }
        val mine = rows.filter { it.person == picked.name && it.kind != "VOID" }
        val b = bal[picked] ?: 0L
        return when (picked.kind) {
            "STAFF" -> {
                val com = mine.filter { it.kind == "JOB" }.sumOf { it.commission }
                val paid = mine.filter { it.kind == "PAY" }.sumOf { it.amount }
                "حساب ${picked.name}\n" + (if (b > 0) "بدهکار به شرکت: ${n(b)} ریال" else if (b < 0) "شرکت بدهکار است: ${n(-b)} ریال" else "تسویه (صفر)") +
                    "\nجمع کمیسیون: ${n(com)} | جمع پرداختی: ${n(paid)}\n" +
                    "آخرین پرداخت‌ها:\n" + mine.filter { it.kind == "PAY" }.takeLast(4).reversed().joinToString("\n") { "• ${it.date} ${it.customer} — ${n(it.amount)}" }.ifEmpty { "—" }
            }
            "PARTNER" -> "حساب ${picked.name}\n" + (if (b >= 0) "طلب از شرکت: ${n(b)} ریال" else "بدهی به شرکت: ${n(-b)} ریال") +
                "\nجمع پرداخت‌شده: ${n(mine.filter { it.kind == "PAID" }.sumOf { it.amount })}"
            else -> "حساب مشتریان\nجمع بدهی: ${n(b)} ریال\n" + mine.filter { it.kind == "DEBT" }.takeLast(8).joinToString("\n") { "• ${it.customer} ${it.address} — ${n(it.amount)}" }
        }
    }
}
