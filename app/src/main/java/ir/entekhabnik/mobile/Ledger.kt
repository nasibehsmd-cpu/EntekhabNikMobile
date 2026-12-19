package ir.entekhabnik.mobile

import android.content.Context
import androidx.room.*
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject
import java.util.UUID

const val CUSTOMERS = "حساب مشتریان"
val PARTNERS = listOf("روحی", "صمدی")

@Entity(tableName = "ledger_people")
data class Account(@PrimaryKey val name: String, val kind: String, val percent: Int = 25) // STAFF, PARTNER, CUSTOMERS

/**
 * kind: JOB کار، PAY پرداخت پرسنل، MARK پایان ماه، OWED طلب شریک، PAID پول رسیده به شریک،
 * BASE کمیسیون ماه از اکسل، EXPENSE هزینه، DEBT بدهی مشتری، VOID حذف‌شده
 */
@Entity(tableName = "ledger_rows")
data class Entry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val person: String, val kind: String,
    val date: String = "", val month: String = "",
    val customer: String = "", val address: String = "",
    val amount: Long = 0, val commission: Long = 0, val percent: Int = 25,
    val mobile: String = "", val landline: String = "", val note: String = "",
    val link: String = "",          // o|سفارش|تاریخ| برای ردیف خودکار، g|... برای ردیف‌های جفت
    val imported: Boolean = false,
    @ColumnInfo(defaultValue = "0") val color: Int = 0   // رنگ ردیف (ARGB)؛ صفر = بدون رنگ
)

@Dao
interface LedgerDao {
    @Query("SELECT * FROM ledger_people ORDER BY rowid") fun people(): Flow<List<Account>>
    @Query("SELECT * FROM ledger_people ORDER BY rowid") suspend fun peopleNow(): List<Account>
    @Query("SELECT * FROM ledger_rows ORDER BY id") fun rows(): Flow<List<Entry>>
    @Query("SELECT * FROM ledger_rows ORDER BY id") suspend fun rowsNow(): List<Entry>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addPerson(a: Account)
    @Insert suspend fun add(e: Entry): Long
    @Update suspend fun update(e: Entry)
    @Query("UPDATE ledger_rows SET kind = 'VOID' WHERE link = :link AND imported = 0") suspend fun voidLink(link: String)
    @Query("DELETE FROM ledger_people") suspend fun clearPeople()
    @Query("DELETE FROM ledger_rows") suspend fun clearRows()
}

class MonthSum(val month: String, val income: Long, val expense: Long) {
    val profit get() = income - expense
    val samadi get() = profit * 2 / 5          // ۴۰٪
    val rouhi get() = profit - samadi          // ۶۰٪
}

fun months(rows: List<Entry>): List<MonthSum> {
    fun counted(e: Entry) = e.kind == "BASE" || e.kind == "EXPENSE" || (e.kind == "JOB" && !e.imported && e.person.isNotEmpty())
    return rows.filter { it.month.isNotEmpty() && counted(it) }.groupBy { it.month }.toSortedMap().map { (m, l) ->
        MonthSum(m, l.filter { it.kind == "BASE" }.sumOf { it.amount } + l.filter { it.kind == "JOB" }.sumOf { it.commission },
            l.filter { it.kind == "EXPENSE" }.sumOf { it.amount })
    }
}

/** پرسنل: مثبت = بدهکار به شرکت. شریک: مثبت = طلبکار از شرکت. */
fun balanceOf(a: Account, rows: List<Entry>, ms: List<MonthSum>): Long {
    val mine = rows.filter { it.person == a.name }
    fun sum(k: String) = mine.filter { it.kind == k }.sumOf { it.amount }
    return when (a.kind) {
        "STAFF" -> mine.filter { it.kind == "JOB" }.sumOf { it.commission } - sum("PAY")
        "CUSTOMERS" -> sum("DEBT")
        else -> sum("OWED") - sum("PAID") + ms.sumOf { if (a.name == "صمدی") it.samadi else it.rouhi }
    }
}

fun parseDate(s: String): JDate? {
    val m = Regex("^(\\d{2,4})[/-](\\d{1,2})[/-](\\d{1,2})$").find(fixDigits(s).trim()) ?: return null
    var y = m.groupValues[1].toInt()
    if (y < 100) y += 1400 else if (y < 1000) y += 1000
    val mo = m.groupValues[2].toInt(); val d = m.groupValues[3].toInt()
    return if (mo in 1..12 && d in 1..31) JDate(y, mo, d) else null
}

fun monthKey(d: JDate) = "%d/%02d".format(java.util.Locale.US, d.y, d.m)
fun shortDate(d: JDate) = "${d.y % 1000}/${d.m}/${d.d}"

object Ledger {
    private fun sp(c: Context) = c.getSharedPreferences("enik", 0)
    /** کارهای از این تاریخ به بعد از «ثبت‌شده‌ها» وارد حساب می‌شوند؛ صفر = هنوز خاموش */
    fun start(c: Context) = sp(c).getInt("ledgerStart", 0)
    fun setStart(c: Context, d: JDate) {
        val e = sp(c).edit().putInt("ledgerStart", d.key)
        val open = sp(c).getInt("ledgerOpen", 0)
        if (open == 0 || d.key / 100 < open) e.putInt("ledgerOpen", d.key / 100)   // ماه باز حساب
        e.apply()
    }
    fun disable(c: Context) { sp(c).edit().putInt("ledgerStart", 0).apply() }

    /** ورود یک‌بارهٔ حساب‌ها از فایل ساخته‌شده از اکسل */
    suspend fun import(c: Context, json: String): String {
        val root = JSONObject(json)
        require(root.optString("format") == "enik-ledger-1")
        val db = AppDb.get(c)
        return db.withTransaction {
            val l = db.ledger()
            if (l.rowsNow().any { it.imported }) return@withTransaction "حساب‌ها قبلاً وارد شده‌اند؛ دوباره وارد نشد."
            val staff = db.dao().staffNow().map { normFa(it.name) }.toSet()
            val people = root.getJSONArray("people")
            for (i in 0 until people.length()) {
                val p = people.getJSONObject(i)
                val name = p.getString("name")
                l.addPerson(Account(name, p.getString("kind")))
                if (p.getString("kind") == "STAFF" && normFa(name) !in staff) db.dao().saveStaff(Staff(name, ""))
            }
            val rows = root.getJSONArray("rows")
            for (i in 0 until rows.length()) {
                val r = rows.getJSONObject(i)
                l.add(Entry(person = r.getString("person"), kind = r.getString("kind"), date = r.optString("date"), month = r.optString("month"),
                    customer = r.optString("customer"), address = r.optString("address"), amount = r.optLong("amount"), commission = r.optLong("commission"),
                    mobile = r.optString("mobile"), landline = r.optString("landline"), note = r.optString("note"), imported = true))
            }
            // از همین امروز کارهای ثبت‌شده خودکار اضافه شوند؛ تاریخ قابل تغییر است
            if (start(c) == 0) setStart(c, Jal.today())
            "${rows.length()} ردیف حساب وارد شد. افزودن خودکار از امروز روشن شد."
        }
    }

    /** پایان ماه: برای هر نیرو ردیف «پایان X ماه» با جمع مبلغ کارهای همان ماه */
    private suspend fun closeMonth(l: LedgerDao, ym: Int, accounts: List<Account>) {
        val month = "%d/%02d".format(java.util.Locale.US, ym / 100, ym % 100)
        val all = l.rowsNow()
        for (a in accounts) {
            val mine = all.filter { it.person == a.name && (it.kind == "JOB" || it.kind == "MARK") }
            val tail = mine.takeLastWhile { it.kind == "JOB" }
            if (tail.isEmpty()) continue
            l.add(Entry(person = a.name, kind = "MARK", month = month, customer = "پایان ${MONTHS.getOrElse(ym % 100 - 1) { "" }} ماه", amount = tail.sumOf { it.amount }))
        }
    }

    /**
     * کارهای «ثبت‌شده‌ها» هم‌ساعت با ارسال یادآورها (ساعت تنظیم‌شده) در همان روز کار به حساب می‌روند؛
     * لغوشده‌ها برمی‌گردند؛ با تمام‌شدن ماه ردیف «پایان … ماه» ساخته می‌شود.
     */
    suspend fun sync(c: Context, includeToday: Boolean = false) {
        val start = start(c)
        if (start == 0) return
        val db = AppDb.get(c)
        db.withTransaction {
            val l = db.ledger()
            val rows = l.rowsNow()
            val accounts = l.peopleNow().filter { it.kind == "STAFF" }
            val staff = db.dao().staffNow()
            val known = staff + accounts.filter { a -> staff.none { normFa(it.name) == normFa(a.name) } }.map { Staff(it.name, "") }
            val today = Jal.today()
            val hm = time(c).split(":")
            val timeReached = System.currentTimeMillis() >= Jal.toMillisAt(today, hm.getOrNull(0)?.toIntOrNull() ?: 10, hm.getOrNull(1)?.toIntOrNull() ?: 0)
            var open = sp(c).getInt("ledgerOpen", 0).let { if (it == 0) start / 100 else it }
            val orders = db.dao().ordersNow().sortedBy { Jal.base(it.month, it.day)?.key ?: 0 }
            for (o in orders) {
                val d = Jal.base(o.month, o.day) ?: continue
                val link = "o|${o.id}|${d.key}|"
                val posted = rows.filter { it.link == link }
                if (o.cancelled) { if (posted.any { it.kind == "JOB" }) l.voidLink(link); continue }
                val done = d.key < today.key || (d.key == today.key && (includeToday || timeReached))
                if (!o.registered || d.key < start || !done || posted.isNotEmpty()) continue
                if (d.key / 100 > open) { closeMonth(l, open, accounts); open = d.key / 100 }
                val (found, unknown) = assignedStaff(o.staff, known)
                val names = found.map { s -> accounts.firstOrNull { normFa(it.name) == normFa(s.name) }?.name ?: s.name }
                val single = names.size + unknown.size == 1
                val base = Entry(person = "", kind = "JOB", date = shortDate(d), month = monthKey(d), customer = o.customer, address = o.address,
                    mobile = o.mobile, landline = o.landline, link = link)
                for (n in names) {
                    val pct = accounts.firstOrNull { it.name == n }?.percent ?: 25
                    if (accounts.none { it.name == n }) l.addPerson(Account(n, "STAFF"))
                    val amount = if (single) o.amount else 0L
                    l.add(base.copy(person = n, amount = amount, percent = pct, commission = amount * pct / 100))
                }
                for (u in unknown) l.add(base.copy(amount = if (single) o.amount else 0L, note = "نام ناشناس: $u"))
                if (names.isEmpty() && unknown.isEmpty()) l.add(base.copy(amount = o.amount, note = "بدون پرسنل"))
            }
            if (today.key / 100 > open) { closeMonth(l, open, accounts); open = today.key / 100 }
            sp(c).edit().putInt("ledgerOpen", open).apply()
        }
    }

    /** چسباندن چند ردیف از اکسل (ستون‌ها با Tab جدا شده‌اند) */
    suspend fun paste(c: Context, kind: String, person: String, text: String, percent: Int): Int {
        val db = AppDb.get(c)
        var n = 0
        db.withTransaction {
            for (line in text.split('\n')) {
                val col = line.trimEnd('\r').split('\t').map { it.trim() }
                if (col.all { it.isEmpty() }) continue
                fun at(i: Int) = col.getOrElse(i) { "" }
                fun money(i: Int): Long? = at(i).takeIf { s -> fixDigits(s).any { it.isDigit() } }?.let { num(it) }
                val t = Jal.today()
                val e: Entry? = when (kind) {
                    "JOBS" -> money(3)?.let { a ->
                        val d = parseDate(at(0))
                        Entry(person = person, kind = "JOB", date = at(0), month = monthKey(d ?: t), customer = at(1), address = at(2), amount = a,
                            percent = percent, commission = money(4) ?: (a * percent / 100), mobile = at(5), landline = at(6), note = at(7))
                    }
                    "PAYS" -> money(3)?.let { Entry(person = person, kind = "PAY", date = at(0), customer = at(1), address = at(2), amount = it) }
                    "PAID" -> money(3)?.let { Entry(person = person, kind = "PAID", date = at(0), customer = at(1), address = at(2), amount = it) }
                    "OWED" -> money(1)?.let { Entry(person = person, kind = "OWED", customer = at(0), amount = it) }
                    "DEBTS" -> money(4)?.let { Entry(person = CUSTOMERS, kind = "DEBT", note = at(0), date = at(1), customer = at(2), address = at(3), amount = it) }
                    else -> null
                }
                if (e != null) { db.ledger().add(e); n++ }
            }
        }
        return n
    }

    /** جابه‌جایی ردیف در فهرست هم‌دسته؛ محتوا بین شناسه‌های همان فهرست جابه‌جا می‌شود */
    suspend fun move(c: Context, sib: List<Entry>, from: Int, to: Int) {
        if (from == to || from !in sib.indices || to !in sib.indices) return
        val db = AppDb.get(c)
        db.withTransaction {
            val ids = sib.map { it.id }
            val order = sib.toMutableList()
            order.add(to, order.removeAt(from))
            order.forEachIndexed { i, e -> if (e.id != ids[i]) db.ledger().update(e.copy(id = ids[i])) }
        }
    }

    /** پشتیبان کامل حساب‌ها (همهٔ ردیف‌ها، رنگ‌ها، ساعت و تاریخ شروع) */
    suspend fun exportJson(c: Context): String {
        val l = AppDb.get(c).ledger()
        val root = JSONObject().put("format", "enik-ledger-1").put("backup", true)
        root.put("people", org.json.JSONArray(l.peopleNow().map { JSONObject().put("name", it.name).put("kind", it.kind).put("percent", it.percent) }))
        root.put("rows", org.json.JSONArray(l.rowsNow().map {
            JSONObject().put("person", it.person).put("kind", it.kind).put("date", it.date).put("month", it.month).put("customer", it.customer)
                .put("address", it.address).put("amount", it.amount).put("commission", it.commission).put("percent", it.percent)
                .put("mobile", it.mobile).put("landline", it.landline).put("note", it.note).put("link", it.link)
                .put("imported", it.imported).put("color", it.color)
        }))
        root.put("settings", JSONObject().put("start", sp(c).getInt("ledgerStart", 0)).put("open", sp(c).getInt("ledgerOpen", 0)).put("time", time(c)))
        return root.toString()
    }

    /** بازیابی: همهٔ حساب‌های فعلی با محتوای فایل جایگزین می‌شود */
    suspend fun restore(c: Context, json: String): String {
        val root = JSONObject(json)
        require(root.optString("format") == "enik-ledger-1")
        val db = AppDb.get(c)
        return db.withTransaction {
            val l = db.ledger()
            l.clearRows(); l.clearPeople()
            val people = root.getJSONArray("people")
            for (i in 0 until people.length()) {
                val p = people.getJSONObject(i)
                l.addPerson(Account(p.getString("name"), p.getString("kind"), p.optInt("percent", 25)))
            }
            val rows = root.getJSONArray("rows")
            for (i in 0 until rows.length()) {
                val r = rows.getJSONObject(i)
                l.add(Entry(person = r.getString("person"), kind = r.getString("kind"), date = r.optString("date"), month = r.optString("month"),
                    customer = r.optString("customer"), address = r.optString("address"), amount = r.optLong("amount"), commission = r.optLong("commission"),
                    percent = r.optInt("percent", 25), mobile = r.optString("mobile"), landline = r.optString("landline"), note = r.optString("note"),
                    link = r.optString("link"), imported = r.optBoolean("imported", true), color = r.optInt("color")))
            }
            root.optJSONObject("settings")?.let { s ->
                sp(c).edit().putInt("ledgerStart", s.optInt("start")).putInt("ledgerOpen", s.optInt("open")).putString("ledgerTime", s.optString("time", "10:00")).apply()
            }
            "${rows.length()} ردیف بازیابی شد."
        }
    }

    /** درج ردیف تازه در جای دلخواه همان فهرست */
    suspend fun insertAt(c: Context, sib: List<Entry>, index: Int, blank: Entry) {
        val db = AppDb.get(c)
        db.withTransaction {
            val l = db.ledger()
            val id = l.add(blank)
            val ids = (sib.map { it.id } + id).sorted()
            val order = sib.toMutableList()
            order.add(index.coerceIn(0, order.size), blank.copy(id = id))
            order.forEachIndexed { i, e -> if (e.id != ids[i]) l.update(e.copy(id = ids[i])) }
        }
    }

    /** کار ثبت‌شده‌ای که از «ثبت‌شده‌ها» حذف می‌شود، از حساب پرسنل هم برمی‌گردد (فقط ردیف‌هایی که خودکار به حساب رفته‌اند) */
    suspend fun removeOrderRows(c: Context, o: Order): Int {
        val d = Jal.base(o.month, o.day) ?: return 0
        val link = "o|${o.id}|${d.key}|"
        val l = AppDb.get(c).ledger()
        val n = l.rowsNow().count { it.link == link && it.kind == "JOB" }
        if (n > 0) l.voidLink(link)
        return n
    }

    /** ساعت انتقال کارهای «ثبت‌شده‌ها» به حساب؛ جدا از ساعت یادآورها */
    fun time(c: Context): String = sp(c).getString("ledgerTime", "10:00") ?: "10:00"
    fun setTime(c: Context, t: String) { sp(c).edit().putString("ledgerTime", t).apply(); scheduleNext(c) }
    fun scheduleNext(c: Context) {
        val hm = time(c).split(":")
        val h = hm.getOrNull(0)?.toIntOrNull() ?: 10; val m = hm.getOrNull(1)?.toIntOrNull() ?: 0
        val today = Jal.today()
        var at = Jal.toMillisAt(today, h, m)
        if (at <= System.currentTimeMillis() + 30_000) at = Jal.toMillisAt(Jal.addDays(today, 1), h, m)
        WorkManager.getInstance(c).enqueueUniqueWork("enik-ledger-at", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<LedgerWorker>().setInitialDelay(at - System.currentTimeMillis(), TimeUnit.MILLISECONDS).build())
    }

    /** ویرایش یک سلول؛ مبلغ ردیف‌های جفت‌شده با هم عوض می‌شود */
    suspend fun edit(c: Context, old: Entry, new: Entry) {
        val db = AppDb.get(c)
        db.withTransaction {
            val l = db.ledger()
            l.update(new)
            if (old.link.startsWith("g|") && old.amount != new.amount) {
                l.rowsNow().filter { it.link == old.link && it.id != old.id && it.kind != "VOID" && it.kind != "JOB" }.forEach { l.update(it.copy(amount = new.amount)) }
            }
            Unit
        }
    }

    suspend fun addPerson(c: Context, name: String, percent: Int) {
        val db = AppDb.get(c)
        db.ledger().addPerson(Account(name, "STAFF", percent))
        if (db.dao().staffNow().none { normFa(it.name) == normFa(name) }) db.dao().saveStaff(Staff(name, ""))
    }

    private fun today() = Jal.today()
    private fun group() = "g|${UUID.randomUUID()}"

    suspend fun payment(c: Context, person: String, amount: Long, desc: String, route: String, partner: String) {
        val db = AppDb.get(c)
        db.withTransaction {
            val g = group(); val d = shortDate(today())
            db.ledger().add(Entry(person = person, kind = "PAY", date = d, customer = desc, address = route, amount = amount, link = g))
            if (partner in PARTNERS) {
                db.ledger().add(Entry(person = partner, kind = "PAID", date = d, customer = desc, address = route, amount = amount, link = g))
            }
            // پول به حساب مشتریان رفته (هنوز دست مشتری یا نزد شرکت نیست): بدهی مشتری ثبت می‌شود
            if (partner == CUSTOMERS) {
                db.ledger().add(Entry(person = CUSTOMERS, kind = "DEBT", note = MONTHS[today().m - 1], date = d, customer = desc, address = route, amount = amount, link = g))
            }
            Unit
        }
    }

    suspend fun expense(c: Context, title: String, amount: Long, partner: String) {
        val db = AppDb.get(c)
        db.withTransaction {
            val g = group(); val t = today()
            db.ledger().add(Entry(person = "", kind = "EXPENSE", date = shortDate(t), month = monthKey(t), customer = title, amount = amount, link = g))
            db.ledger().add(Entry(person = partner, kind = "OWED", date = shortDate(t), customer = title, amount = amount, link = g))
        }
    }

    suspend fun transfer(c: Context, from: String, to: String, amount: Long) {
        val db = AppDb.get(c)
        db.withTransaction {
            val g = group(); val d = shortDate(today())
            db.ledger().add(Entry(person = from, kind = "OWED", date = d, customer = "واریز به $to", amount = amount, link = g))
            db.ledger().add(Entry(person = to, kind = "PAID", date = d, customer = "دریافت از $from", amount = amount, link = g))
        }
    }

    suspend fun debt(c: Context, customer: String, staff: String, amount: Long) {
        val db = AppDb.get(c)
        db.withTransaction {
            val g = group(); val d = shortDate(today())
            db.ledger().add(Entry(person = CUSTOMERS, kind = "DEBT", date = d, customer = "${customer}_$staff", note = MONTHS[today().m - 1], amount = amount, link = g))
            db.ledger().add(Entry(person = staff, kind = "PAY", date = d, customer = "${customer}_$staff", address = "بدهی مشتری", amount = amount, link = g))
        }
    }

    suspend fun settle(c: Context, debt: Entry, partner: String) {
        val db = AppDb.get(c)
        db.withTransaction {
            db.ledger().update(debt.copy(kind = "VOID"))
            db.ledger().add(Entry(person = partner, kind = "PAID", date = shortDate(today()), customer = "وصول ${debt.customer}", amount = debt.amount, link = "settle"))
        }
    }

    suspend fun remove(c: Context, e: Entry) {
        val l = AppDb.get(c).ledger()
        if (e.link.startsWith("g|")) l.voidLink(e.link) else l.update(e.copy(kind = "VOID"))
    }
}

class LedgerWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result { Ledger.sync(applicationContext); Ledger.scheduleNext(applicationContext); return Result.success() }
}
