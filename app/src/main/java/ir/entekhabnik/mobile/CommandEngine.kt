package ir.entekhabnik.mobile

import android.content.Context
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject

class Outcome(val status: String, val reply: String, val data: String = "")

class CommandEngine(private val c: Context) {
    private val db = AppDb.get(c)
    private val dao = db.dao()

    private fun ask(msg: String, data: JSONObject = JSONObject()) = Outcome("WAIT", msg, data.toString())
    private fun line(o: Order) = "${o.customer}، ${o.address}، ${o.day} ${monthName(o.month)}"

    private fun choose(rows: List<Order>, data: JSONObject): Outcome {
        val some = rows.take(5)
        data.put("choices", JSONArray(some.map { it.id }))
        return ask("چند مورد مشابه پیدا شد؛ فقط عدد را بفرست:\n" +
            some.mapIndexed { i, o -> "${i + 1}) ${line(o)}" }.joinToString("\n"), data)
    }

    private fun day(text: String, base: JDate): JDate? {
        val t = normFa(text)
        // روز بیشتر از طول ماه گرد نشود
        Regex("(\\d{1,2}) ?(${MONTHS.joinToString("|")})").find(t)?.let {
            val d = it.groupValues[1].toInt()
            val m = MONTHS.indexOf(it.groupValues[2]) + 1
            if (d !in 1..Jal.monthLen(if (m < base.m) base.y + 1 else base.y, m)) return null
        }
        return parseDay(text, base)
    }

    /** intent: cancel یا register. base تاریخ دریافت پیام است تا «فردا» درست بماند. */
    suspend fun run(intent: String, first: String, extra: String, base: JDate, chosen: Long?): Outcome = when (intent) {
        "cancel" -> cancel(first, extra, base, chosen)
        "register" -> register(first, extra, base, chosen)
        else -> Outcome("FAILED", "متوجه درخواست نشدم. لطفاً کامل‌تر بنویس.")
    }

    private suspend fun cancel(first: String, extra: String, base: JDate, chosen: Long?): Outcome {
        val t = normFa(first)
        if (!Regex("کنسل|لغو").containsMatchIn(t) || Regex("(کنسل|لغو) ?(نکن|نشد|نیست)|نشه").containsMatchIn(t))
            return Outcome("FAILED", "برای لغو، نام مشتری و کلمهٔ «کنسل» را روشن بنویس. چیزی تغییر نکرد.")
        val all = dao.ordersNow()
        val reg = all.filter { it.registered }
        val date = day("$first $extra", base)
        var rows = if (chosen != null) reg.filter { it.id == chosen } else matchRows(first, reg)
        if (chosen == null) rows = rows.filter { o ->
            val k = Jal.base(o.month, o.day)?.key ?: return@filter false
            if (date != null) k == date.key else k >= base.key
        }
        if (rows.isEmpty()) return Outcome("FAILED", "سفارش ثبت‌شده‌ای با این نام، آدرس و تاریخ پیدا نشد. چیزی تغییر نکرد.")
        fun jobKey(o: Order) = "${normFa(o.customer)}|${normFa(o.address)}|${Jal.base(o.month, o.day)?.key}"
        // اگر با عدد انتخاب شده، ردیف‌های هم‌کارِ همان کار هم لغو شوند
        if (chosen != null && rows.size == 1) rows = reg.filter { jobKey(it) == jobKey(rows[0]) }
        if (rows.map { jobKey(it) }.distinct().size > 1) return choose(rows.distinctBy { jobKey(it) }, JSONObject())
        val infos = rows.mapNotNull { Orders.cancel(c, it.id) }
        if (infos.isEmpty()) return Outcome("DONE", "این سفارش قبلاً لغو شده است.")
        return Outcome("DONE", "سفارش ${line(rows[0])} لغو شد.\n${infos.joinToString("\n")}")
    }

    private suspend fun register(first: String, extra: String, base: JDate, chosen: Long?): Outcome {
        val full = "$first $extra"
        if (!Regex("ثبت|بذار|بگذار").containsMatchIn(normFa(first)))
            return Outcome("FAILED", "برای ثبت، کلمهٔ «ثبت» و نام مشتری و تاریخ را بنویس.")
        val all = dao.ordersNow()
        val rows = if (chosen != null) all.filter { it.id == chosen } else matchRows(first, all)
        if (rows.isEmpty()) return Outcome("FAILED", "مشتری پیدا نشد. اگر جدید است خانم صمدی باید اول او را ثبت کند.")
        val groups = mutableListOf<MutableList<Order>>()
        rows.forEach { o ->
            groups.firstOrNull { sameCustomer(it[0], o) && normFa(it[0].address) == normFa(o.address) }?.add(o) ?: groups.add(mutableListOf(o))
        }
        if (groups.size > 1) return choose(groups.map { g -> g.maxBy { it.id } }, JSONObject())
        val last = groups[0].maxWith(compareBy<Order>({ Jal.base(it.month, it.day)?.key ?: 0 }, { it.id }))
        val keep = JSONObject().apply { if (chosen != null) put("chosen", chosen) }
        val d = day(full, base) ?: return ask("تاریخ کار چیست؟ مثلاً: جواب ۲۷ آذر", keep)
        if (d.key < base.key) return ask("این تاریخ گذشته است. تاریخ درست را با «جواب» بفرست.", keep)

        val same = Regex("همان").containsMatchIn(extra)
        val time = parseTime(full).ifEmpty { if (hasPhrase(full, "صبح")) "صبح" else if (hasPhrase(full, "عصر")) "عصر" else if (same) last.time else "" }
        val jobs = (all.map { it.job }.filter { it.isNotBlank() } + listOf("راه پله", "منزل")).distinct()
        val job = jobs.filter { hasPhrase(full, it) }.maxByOrNull { it.length } ?: if (same) last.job else ""
        val found = staffInText(extra.ifBlank { first }, dao.staffNow()) .ifEmpty { staffInText(first, dao.staffNow()) }
        val staff = found.joinToString("، ") { it.name }.ifEmpty { if (same) last.staff else "" }
        val missing = listOfNotNull("ساعت".takeIf { time.isBlank() }, "نوع کار".takeIf { job.isBlank() }, "پرسنل".takeIf { staff.isBlank() })
        if (missing.isNotEmpty()) return ask(
            "برای ثبت ${last.customer} این‌ها لازم است: ${missing.joinToString("، ")}.\nمثلاً: جواب صبح ۹ راه پله [نام پرسنل]" +
                if (last.staff.isNotBlank()) "\nدفعهٔ قبل: ${last.time} ${last.job} ${last.staff} (برای همان‌ها: جواب همان)" else "", keep)

        return db.withTransaction {
            val now = dao.ordersNow()
            val names = found.map { it.name }.ifEmpty { listOf(staff) }
            val booked = now.filter { it.registered && Jal.base(it.month, it.day)?.key == d.key && sameCustomer(it, last) }
            val fresh = names.filter { n -> booked.none { normFa(it.staff) == normFa(n) } }
            if (fresh.isEmpty()) return@withTransaction Outcome("DONE", "برای ${last.customer} در $d با همین نیرو قبلاً ثبت شده؛ دوباره ثبت نشد.")
            var lead = now.firstOrNull { !it.registered && sameCustomer(it, last) && normFa(it.address) == normFa(last.address) }
            for (n in fresh) {
                val o = (lead ?: Order(customer = last.customer, address = last.address, landline = last.landline, mobile = last.mobile)).copy(
                    registered = true, cancelled = false, staffSmsSent = false, month = "${MONTHS[d.m - 1]} ${d.y}", day = d.d.toString(),
                    staff = n, job = job, time = time, followDate = Jal.today().toString(), nextDate = "", status = "باقی بماند"
                )
                if (lead != null) dao.updateOrder(o) else dao.insertOrders(listOf(o))
                lead = null
            }
            Outcome("DONE", "ثبت شد: ${last.customer}، ${last.address}، ${Jal.weekday(d)} $d، $time، $job، ${fresh.joinToString("، ")}. مبلغ هنوز وارد نشده.")
        }
    }
}

object Orders {
    /** لغو + پیامک به پرسنل همان سفارش + آماده‌کردن یادآورها برای تأیید. اگر قبلاً لغو شده باشد null */
    suspend fun cancel(c: Context, orderId: Long): String? {
        val db = AppDb.get(c)
        val dao = db.dao()
        val set = Settings(c)
        val info = db.withTransaction {
            val o = dao.get(orderId) ?: return@withTransaction null
            val today = Jal.today()
            if (dao.cancelRegistered(o.id, today.toString()) == 0) return@withTransaction null
            val staff = dao.staffNow()
            val (assigned, unknown) = assignedStaff(o.staff, staff)
            val ok = assigned.filter { validMobile(it.phone) }
            // مستقل از تیک یادآوری و وضعیت فعال بودن
            ok.forEach { s ->
                dao.addSms(Outbox(phone = normPhone(s.phone), name = s.name, kind = "STAFF_CANCEL", dedupe = uniq("cancel|${o.id}"), orderId = 0,
                    text = "آقای/خانم ${s.lastName.ifBlank { s.name }}، ${o.customer} ${o.address} کنسل کرد. (${o.day} ${monthName(o.month)} ${o.time})"))
            }
            var n = 0
            val names = assigned.map { it.name }.toSet()
            val due = candidates(dao.ordersNow(), set, strict = false).filter { k ->
                k.due.key <= today.key && !sameCustomer(k.o, o) && smsNumber(k.o).isNotEmpty() &&
                    assignedStaff(k.o.staff, staff).first.any { it.name in names }
            }
            for (k in due) {
                val p = period(k.o.time)
                val text = "سلام. موعد نظافت ${k.o.job.ifBlank { "خدمات" }} شما رسیده است. آیا برای فردا تمایل دارید نظافتچی ${if (p.isEmpty()) "" else "$p "}خدمتتان برسد؟\nشرکت انتخاب نیک"
                if (dao.addSms(Outbox(phone = smsNumber(k.o), name = k.o.customer, text = text, kind = "CUSTOMER", status = "APPROVAL",
                        dedupe = "remind|${smsNumber(k.o)}|${today.key}", orderId = k.o.id, guard = orderGuard(k.o))) > 0) n++
            }
            val noPhone = assigned.filter { !validMobile(it.phone) }.map { it.name } + unknown
            "پیامک لغو در صف ارسال: ${ok.joinToString("، ") { it.name }.ifEmpty { "هیچ‌کس" }}" +
                (if (noPhone.isNotEmpty()) "\n⚠️ بدون شماره یا ناشناس: ${noPhone.joinToString("، ")}" else if (o.staff.isBlank()) "\n⚠️ پرسنلی معرفی نشده بود" else "") +
                (if (n > 0) "\n$n یادآوری منتظر تأیید خانم صمدی است." else "")
        }
        if (info != null) kickOutbox(c)
        return info
    }
}
