package ir.entekhabnik.mobile

private val PHONE_RX = Regex("(\\+98|0098|0)?9\\d{2}([ -]?\\d){7}|0[1-8]\\d([ -]?\\d){8}")

fun validMobile(p: String) = Regex("^09\\d{9}$").matches(normPhone(p))

fun findPhone(text: String): String = PHONE_RX.find(fixDigits(text))?.let { normPhone(it.value) } ?: ""

fun normFa(s: String): String = fixDigits(s).replace('ي', 'ی').replace('ك', 'ک').replace('\u200c', ' ')
    .map { if (it.isLetterOrDigit()) it.lowercaseChar() else ' ' }.joinToString("")
    .replace(Regex("\\s+"), " ").trim()

fun words(s: String) = normFa(s).split(" ").filter { it.isNotEmpty() }

fun hasPhrase(text: String, phrase: String) = phrase.isNotBlank() && " ${normFa(text)} ".contains(" ${normFa(phrase)} ")

private val STOP = words(
    "آقای آقا خانم رو را برای کنسل کنسلی شد کرد کرده لغو ثبت کن کنید فردا امروز پس روز ساعت صبح عصر ظهر شب " +
        "جواب همان و از به در با هم دیگه نظافت راه پله زنگ زدی تماس گرفتی " +
        "گزارش درباره مورد پرسنل نیرو کیه کیست کی چند بار خدمات خدمت خواسته خواست ماه ها های این آن تاریخچه سابقه چه کدام کدوم " +
        "شنبه یکشنبه دوشنبه سه چهارشنبه پنجشنبه جمعه " + MONTHS.joinToString(" ")
).toSet()

/**
 * ردیف‌هایی که همهٔ واژه‌های مربوط به مشتری/آدرسِ داخل پیام را دارند.
 * واژه‌ها از خود پیام گرفته می‌شوند (نه از مدل) و دست‌کم یکی باید در نام مشتری باشد.
 */
fun matchRows(message: String, all: List<Order>): List<Order> {
    val vocab = all.flatMap { words("${it.customer} ${it.address}") }.toSet()
    val q = words(message).filter { it in vocab && it !in STOP && !(it.all { ch -> ch.isDigit() }) }.toSet()
    if (q.isEmpty()) return emptyList()
    return all.filter { o ->
        val row = words("${o.customer} ${o.address}").toSet()
        row.containsAll(q) && words(o.customer).any { it in q }
    }
}

/** پرسنل نوشته‌شده در سفارش؛ خروجی دوم نام‌هایی است که با هیچ‌کس یا با چند نفر جور شدند */
fun assignedStaff(field: String, all: List<Staff>): Pair<List<Staff>, List<String>> {
    val found = mutableListOf<Staff>()
    val unknown = mutableListOf<String>()
    for (raw in field.split(Regex("[،,/+؛;&\\-]|\\s+و\\s+"))) {
        val t = words(raw).filter { it != "آقای" && it != "آقا" && it != "خانم" }.joinToString(" ")
        if (t.isEmpty()) continue
        val exact = all.filter { normFa(it.name) == t || normFa(it.name).replace(" ", "") == t.replace(" ", "") }
        val m = exact.ifEmpty { all.filter { normFa(it.lastName) == t || words(it.name).lastOrNull() == t } }
        if (m.size == 1) found.add(m[0]) else unknown.add(raw.trim())
    }
    return found.distinctBy { it.name } to unknown
}

/** پرسنل فعالی که نامشان در پیام آمده */
fun staffInText(text: String, all: List<Staff>): List<Staff> = all.filter { s ->
    s.active && (hasPhrase(text, s.name) ||
        (s.lastName.isNotBlank() && hasPhrase(text, s.lastName) && all.count { normFa(it.lastName) == normFa(s.lastName) } == 1))
}

fun period(time: String): String {
    if (time.isBlank()) return ""
    val k = timeKey(time)
    return if (time.contains("عصر") || time.contains("شب") || (k != 9999 && (k >= 13 * 60 || (k < 7 * 60 && !time.contains("صبح"))))) "عصر" else "صبح"
}
