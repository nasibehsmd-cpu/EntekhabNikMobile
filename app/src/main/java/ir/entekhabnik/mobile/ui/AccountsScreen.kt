package ir.entekhabnik.mobile.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ir.entekhabnik.mobile.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Field(val label: String, val initial: String = "", val options: List<String> = emptyList())
private class Form(val title: String, val fields: List<Field>, val ok: String = "", val save: (List<String>) -> Unit)

@Composable
private fun FormDialog(f: Form, close: () -> Unit) {
    val values = remember(f) { mutableStateListOf<String>().apply { addAll(f.fields.map { it.initial }) } }
    AlertDialog(onDismissRequest = close, title = { Text(f.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                f.fields.forEachIndexed { i, x ->
                    if (x.options.isEmpty()) CField(value = values[i], onValueChange = { values[i] = it }, label = { Text(x.label) })
                    else Dropdown(x.label, values[i], x.options, { values[i] = it })
                }
            }
        },
        confirmButton = { TextButton(onClick = { f.save(values.toList()); close() }) { Text(f.ok.ifEmpty { if (f.fields.isEmpty()) "حذف" else "ثبت" }) } },
        dismissButton = { TextButton(onClick = close) { Text("انصراف") } })
}

private fun monthLabel(key: String): String =
    key.substringAfter('/').toIntOrNull()?.let { MONTHS.getOrNull(it - 1) } ?: key

private fun letters(n: Int) = (0 until n).map { i -> if (i < 26) ('A' + i).toString() else "A" + ('A' + i - 26) }

/** برگهٔ هر نیرو مثل اکسل: کارها از A تا G، جمع‌ها در H تا J، پرداخت‌ها از K تا N */
typealias Ed = (Entry, (Entry) -> Entry) -> Unit

/** رنگ‌های اصلی ردیف */
private val PALETTE = listOf(0xFFFFC7CE, 0xFFF8CBAD, 0xFFFFFF99, 0xFFC6E0B4, 0xFFBDD7EE, 0xFFD9C3F0, 0xFFD9D9D9).map { it.toInt() }

private fun GCell.tint(e: Entry?): GCell = if (e != null && e.color != 0 && bg == null) withBg(Color(e.color)) else this

private fun amountEdit(e: Entry, v: String): Entry {
    val a = num(v)
    val auto = e.commission == e.amount * e.percent / 100
    return e.copy(amount = a, commission = if (auto) a * e.percent / 100 else e.commission)
}

private fun staffSheet(a: Account, all: List<Entry>, ed: Ed, tap: (List<Entry>) -> Unit): SheetData {
    val mine = all.filter { it.person == a.name && it.kind != "VOID" }
    val jobs = mine.filter { it.kind == "JOB" || it.kind == "MARK" }
    val pays = mine.filter { it.kind == "PAY" }
    val com = jobs.filter { it.kind == "JOB" }.sumOf { it.commission }
    val paid = pays.sumOf { it.amount }
    val rows = mutableListOf<SRow>()
    rows.add(SRow(listOf("تاریخ", "مشتری", "آدرس", "مبلغ", "کمسیون", "موبایل", "ثابت", "", "بدهی کارگر(-) بدهی شرکت(+)", "", "تاریخ", "مشتری", "مسیر", "پرداخت یا واریز یا بدهی شرکت").map { txt(it, true, YELLOW) } + GCell() + numc(com - paid, true).asFormula()))
    rows.add(SRow(listOf(GCell(), GCell(), GCell(), GCell(), GCell(), GCell(), GCell(), numc(com), numc(paid - com, true), numc(paid))))
    for (i in 0 until maxOf(jobs.size, pays.size)) {
        val j = jobs.getOrNull(i); val p = pays.getOrNull(i)
        val cells = MutableList(14) { GCell() }
        var bg: Color? = null
        if (j != null) {
            if (j.kind == "MARK") {
                for (k in 0..6) cells[k] = txt("", true, BLUE, Color.White)
                cells[0] = txt("پایان", true, BLUE, Color.White)
                cells[1] = txt(j.customer.removePrefix("پایان ").removeSuffix(" ماه"), true, BLUE, Color.White).edit { v -> ed(j) { it.copy(customer = "پایان $v ماه") } }
                cells[3] = numc(j.amount, true, BLUE, Color.White).edit { v -> ed(j) { it.copy(amount = num(v)) } }
            } else {
                cells[0] = txt(j.date).edit { v -> ed(j) { it.copy(date = v, month = if (it.imported) it.month else (parseDate(v)?.let { d -> monthKey(d) } ?: it.month)) } }
                cells[1] = txt(j.customer).edit { v -> ed(j) { it.copy(customer = v) } }
                cells[2] = txt(j.address).edit { v -> ed(j) { it.copy(address = v) } }
                cells[3] = numc(j.amount).edit { v -> ed(j) { amountEdit(it, v) } }
                cells[4] = numc(j.commission).edit { v -> ed(j) { it.copy(commission = num(v)) } }
                cells[5] = txt(j.mobile).edit { v -> ed(j) { it.copy(mobile = v) } }
                cells[6] = txt(j.landline).edit { v -> ed(j) { it.copy(landline = v) } }
                cells[8] = txt(j.note).edit { v -> ed(j) { it.copy(note = v) } }
                if (j.note.isNotBlank()) bg = ORANGE
            }
        }
        if (p != null) {
            cells[10] = txt(p.date).edit { v -> ed(p) { it.copy(date = v) } }
            cells[11] = txt(p.customer).edit { v -> ed(p) { it.copy(customer = v) } }
            cells[12] = txt(p.address).edit { v -> ed(p) { it.copy(address = v) } }
            cells[13] = numc(p.amount).edit { v -> ed(p) { it.copy(amount = num(v)) } }
        }
        for (k in 0..8) cells[k] = cells[k].tint(j)
        for (k in 10..13) cells[k] = cells[k].tint(p)
        val entries = listOfNotNull(j, p)
        rows.add(SRow(cells, bg, if (entries.isNotEmpty()) ({ tap(entries) }) else null))
    }
    return SheetData(letters(16), listOf(60, 110, 120, 90, 80, 100, 90, 90, 130, 90, 70, 160, 90, 110, 20, 100), rows, freeze = true)
}

private fun partnerSheet(a: Account, all: List<Entry>, ms: List<MonthSum>, ed: Ed, tap: (List<Entry>) -> Unit): SheetData {
    val nick = if (a.name == "روحی") "احمد" else a.name
    val mine = all.filter { it.person == a.name && it.kind != "VOID" }
    fun share(m: MonthSum) = if (a.name == "صمدی") m.samadi else m.rouhi
    val left = mine.filter { it.kind == "PAID" }
    // بدهی شرکت: ردیف‌های ثبت‌شده + سهم هر ماه از تنخواه (به‌روز و محاسبه‌شده)
    class R(val label: String, val amount: Long, val entry: Entry?, val bg: Color?)
    val right = mutableListOf<R>()
    val shown = mutableSetOf<String>()
    mine.filter { it.kind == "OWED" || it.kind == "SHARE" }.forEach { e ->
        if (e.kind == "OWED") right.add(R(e.customer, e.amount, e, null))
        else { shown.add(e.month); right.add(R(e.customer, ms.firstOrNull { it.month == e.month }?.let { share(it) } ?: 0L, null, LIGHT_BLUE)) }
    }
    ms.filter { it.month !in shown }.forEach { right.add(R(monthLabel(it.month), share(it), null, LIGHT_BLUE)) }
    val paid = left.sumOf { it.amount }
    val owed = right.sumOf { it.amount }
    val rows = mutableListOf<SRow>()
    rows.add(SRow(listOf(txt("تاریخ", true, YELLOW), txt("مشتری یا پرسنل", true, YELLOW), txt("مسیر یا ...", true, YELLOW), txt("پرداخت به $nick", true, YELLOW), GCell(),
        txt("از بابت", true, YELLOW), txt("بدهی شرکت به $nick", true, YELLOW), GCell(), txt("جمع سود ماهانه ها", true, YELLOW), GCell(), numc(owed - paid, true, GREEN))))
    val summary = mapOf(1 to numc(owed), 2 to GCell(), 3 to txt("جمع پرداختی و واریزی کارگران و مشتری ها و ...", true), 4 to numc(paid),
        5 to GCell(), 6 to txt("بدهی شرکت به $nick", true), 7 to numc(paid - owed, true))
    for (i in 0 until maxOf(left.size, right.size)) {
        val l = left.getOrNull(i); val r = right.getOrNull(i)
        val cells = MutableList(11) { GCell() }
        if (l != null) {
            cells[0] = txt(l.date).edit { v -> ed(l) { it.copy(date = v) } }
            cells[1] = txt(l.customer).edit { v -> ed(l) { it.copy(customer = v) } }
            cells[2] = txt(l.address).edit { v -> ed(l) { it.copy(address = v) } }
            cells[3] = numc(l.amount).edit { v -> ed(l) { it.copy(amount = num(v)) } }
        }
        if (r != null) {
            val en = r.entry
            cells[5] = txt(r.label, bg = r.bg).let { c -> if (en != null) c.edit { v -> ed(en) { it.copy(customer = v) } } else c }
            cells[6] = numc(r.amount, bg = r.bg).let { c -> if (en != null) c.edit { v -> ed(en) { it.copy(amount = num(v)) } } else c.asFormula() }
        }
        summary[i + 1]?.let { cells[8] = it }
        for (k in 0..3) cells[k] = cells[k].tint(l)
        for (k in 5..6) cells[k] = cells[k].tint(r?.entry)
        val ents = listOfNotNull(l, r?.entry)
        rows.add(SRow(cells, null, if (ents.isNotEmpty()) ({ tap(ents) }) else null))
    }
    return SheetData(letters(11), listOf(80, 150, 110, 110, 20, 130, 130, 20, 190, 20, 110), rows, freeze = true)
}

private fun customersSheet(all: List<Entry>, ed: Ed, tap: (List<Entry>) -> Unit): SheetData {
    val debts = all.filter { it.person == CUSTOMERS && it.kind == "DEBT" }
    val rows = mutableListOf<SRow>()
    rows.add(SRow(listOf("ماه", "تاریخ", "آدرس", "مشتری", "مبلغ", "پرسنل", "موبایل", "پیگیری", "تاریخ").map { txt(it, true, YELLOW) }))
    debts.forEach { e ->
        rows.add(SRow(listOf(
            txt(e.note).edit { v -> ed(e) { it.copy(note = v) } }, txt(e.date).edit { v -> ed(e) { it.copy(date = v) } },
            txt(e.customer).edit { v -> ed(e) { it.copy(customer = v) } }, txt(e.address).edit { v -> ed(e) { it.copy(address = v) } },
            numc(e.amount).edit { v -> ed(e) { it.copy(amount = num(v)) } }).map { it.tint(e) }, null) { tap(listOf(e)) })
    }
    while (rows.size < 7) rows.add(SRow(emptyList()))
    rows.add(SRow(listOf(GCell(), GCell(), GCell(), GCell(), numc(debts.sumOf { it.amount }, true).asFormula())))
    return SheetData(letters(9), listOf(70, 90, 170, 110, 100, 90, 100, 90, 80), rows, freeze = true)
}

private fun personnelSheet(people: List<Account>, all: List<Entry>, ms: List<MonthSum>, bal: Map<String, Long>, setCode: (String, String) -> Unit): SheetData {
    val staff = people.filter { it.kind == "STAFF" }
    val codes = all.filter { it.kind == "CODE" }.associate { it.person to it.customer }
    val monthKeys = (all.filter { it.kind == "MROW" }.map { it.month } + ms.map { it.month }).distinct().sorted()
    val blocks = monthKeys.map { m ->
        val imp = all.filter { it.kind == "MROW" && it.month == m }
        val extra = all.filter { it.kind == "JOB" && !it.imported && it.person.isNotEmpty() && it.month == m }.groupBy { it.person }
        val lines = imp.map { Triple(it.person, it.amount, it.commission) } + extra.map { (p, l) -> Triple(p, l.sumOf { it.amount }, l.sumOf { it.commission }) }
        m to lines
    }
    val head = mutableListOf("تعداد", "کد پیگیری", "پرسنل معرفی شده", "مبلغ", "")
    blocks.forEach { (m, _) -> head.addAll(listOf("تعداد · ${monthLabel(m)}", "پرسنل معرفی شده", "مبلغ", "تقسیم بر چهار", "")) }
    val n = maxOf(staff.size + 1, blocks.maxOfOrNull { it.second.size + 1 } ?: 0)
    val rows = mutableListOf<SRow>(SRow(head.map { txt(it, true, YELLOW) }))
    for (i in 0 until n) {
        val cells = mutableListOf<GCell>()
        if (i < staff.size) { cells += numc(i + 1L); cells += txt(codes[staff[i].name] ?: "").edit { v -> setCode(staff[i].name, v) }; cells += txt(staff[i].name); cells += numc(bal[staff[i].name] ?: 0L) }
        else if (i == staff.size) { cells += GCell(); cells += GCell(); cells += txt("جمع", true, LIGHT_BLUE); cells += numc(staff.sumOf { bal[it.name] ?: 0L }, true, LIGHT_BLUE) }
        else repeat(4) { cells += GCell() }
        cells += GCell()
        blocks.forEach { (_, lines) ->
            when {
                i < lines.size -> { cells += numc(i + 1L); cells += txt(lines[i].first); cells += numc(lines[i].second); cells += numc(lines[i].third) }
                i == lines.size -> { cells += GCell(); cells += txt("جمع", true, LIGHT_BLUE); cells += numc(lines.sumOf { it.second }, true, LIGHT_BLUE); cells += numc(lines.sumOf { it.third }, true, LIGHT_BLUE) }
                else -> repeat(4) { cells += GCell() }
            }
            cells += GCell()
        }
        rows.add(SRow(cells))
    }
    val widths = mutableListOf(50, 90, 140, 110, 20)
    blocks.forEach { widths.addAll(listOf(95, 140, 110, 110, 20)) }
    return SheetData(letters(widths.size), widths, rows)
}

private fun pettySheet(all: List<Entry>, ms: List<MonthSum>, ed: Ed, tap: (List<Entry>) -> Unit): SheetData {
    val rows = mutableListOf<SRow>()
    ms.forEach { m ->
        rows.add(SRow(listOf(txt("مجموع درآمد", true, YELLOW), txt("هزینه", true, YELLOW), txt("سود", true, YELLOW), numc(m.samadi, true, YELLOW).asFormula())))
        rows.add(SRow(listOf(numc(m.income, true).asFormula(), numc(m.expense, true).asFormula(), numc(m.profit, true).asFormula(), numc(m.rouhi, true).asFormula())))
        rows.add(SRow(emptyList()))
        rows.add(SRow(listOf(txt("تعداد", true, LIGHT_BLUE), txt("شرح ${monthLabel(m.month)} ماه", true, LIGHT_BLUE), txt("", true, LIGHT_BLUE), txt("هزینه ها", true, LIGHT_BLUE))))
        val ex = all.filter { it.kind == "EXPENSE" && it.month == m.month }
        for (i in 0 until maxOf(ex.size, 2)) {
            val e = ex.getOrNull(i)
            rows.add(SRow(if (e == null) listOf(numc(i + 1L)) else listOf(numc(i + 1L), txt(e.customer).edit { v -> ed(e) { it.copy(customer = v) } }, GCell(), numc(e.amount).edit { v -> ed(e) { it.copy(amount = num(v)) } }).map { it.tint(e) }, null, e?.let { x -> ({ tap(listOf(x)) }) }))
        }
        rows.add(SRow(listOf(GCell(), GCell(), txt("جمع کل", true, LIGHT_BLUE), numc(m.expense, true, LIGHT_BLUE).asFormula())))
        rows.add(SRow(emptyList()))
    }
    return SheetData(letters(4), listOf(110, 170, 120, 130), rows)
}

private fun totalSheet(partners: Pair<Long, Long>, cust: Long, staff: Long): SheetData {
    val rows = listOf(
        SRow(listOf(GCell(), txt("حساب احمد", true, LIGHT_BLUE), numc(partners.first, true, LIGHT_BLUE))),
        SRow(listOf(GCell(), txt("حساب صمدی", true, LIGHT_BLUE), numc(partners.second, true, LIGHT_BLUE))),
        SRow(listOf(GCell(), txt("جمع حساب", true, MID_BLUE), numc(partners.first + partners.second, true, MID_BLUE))),
        SRow(emptyList()), SRow(emptyList()),
        SRow(listOf(GCell(), txt("هزینه", true, GREEN), txt("هزینه", true, GREEN))),
        SRow(listOf(GCell(), txt("حساب مشتریان", true, GREEN), numc(cust, true, GREEN))),
        SRow(listOf(GCell(), txt("حساب پرسنل", true, GREEN), numc(staff, true, GREEN))),
        SRow(listOf(GCell(), txt("جمع حساب", true, DARK_GREEN), numc(cust + staff, true, DARK_GREEN))),
        SRow(listOf(GCell(), txt("مقایسه", true), numc(partners.first + partners.second - cust - staff, true)))
    )
    return SheetData(letters(3), listOf(40, 170, 150), rows)
}

@Composable
fun AccountsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { AppDb.get(ctx).ledger() }
    val people by remember { dao.people() }.collectAsState(emptyList())
    val rows by remember { dao.rows() }.collectAsState(emptyList())
    var tab by rememberSaveable { mutableStateOf(1) }
    var form by remember { mutableStateOf<Form?>(null) }
    var picked by remember { mutableStateOf<List<Entry>>(emptyList()) }
    var paste by remember { mutableStateOf<Pair<String, String>?>(null) }   // نوع و عنوان
    var pasteText by remember { mutableStateOf("") }
    // ردیف‌ها فقط درون همان ستون/دسته جابه‌جا می‌شوند (کارها، پرداخت‌ها، بدهی‌ها، هزینهٔ همان ماه …)
    fun side(e: Entry) = when (e.kind) { "JOB", "MARK" -> "J"; "PAY" -> "P"; "PAID" -> "L"; "OWED", "SHARE" -> "R"; "DEBT" -> "D"; "EXPENSE" -> "E${e.month}"; else -> e.kind }
    fun moveRow(e: Entry, where: String) {
        val sib = rows.filter { it.person == e.person && it.kind != "VOID" && side(it) == side(e) }
        val i = sib.indexOfFirst { it.id == e.id }
        if (i < 0) return
        val to = when (where) { "top" -> 0; "up" -> i - 1; "down" -> i + 1; else -> sib.lastIndex }.coerceIn(0, sib.lastIndex)
        if (to == i) return
        val newId = sib[to].id
        scope.launch {
            Ledger.move(ctx, sib, i, to)
            picked = picked.map { if (it.id == e.id) it.copy(id = newId) else it }
        }
    }
    fun insertRow(e: Entry, below: Boolean) {
        val sib = rows.filter { it.person == e.person && it.kind != "VOID" && side(it) == side(e) }
        val i = sib.indexOfFirst { it.id == e.id }
        if (i < 0) return
        val kind = when (e.kind) { "MARK" -> "JOB"; "SHARE" -> "OWED"; else -> e.kind }
        val blank = Entry(person = e.person, kind = kind, month = if (kind == "JOB") e.month.ifEmpty { monthKey(Jal.today()) } else e.month, percent = e.percent)
        scope.launch { Ledger.insertAt(ctx, sib, if (below) i + 1 else i, blank); picked = emptyList() }
    }
    val ed: Ed = { e, f -> scope.launch { Ledger.edit(ctx, e, f(e)) } }
    var start by remember { mutableIntStateOf(Ledger.start(ctx)) }
    var ltime by remember { mutableStateOf(Ledger.time(ctx)) }
    LaunchedEffect(Unit) { Ledger.sync(ctx) }
    val ms = remember(rows) { months(rows) }
    val balances = remember(people, rows) { people.associate { it.name to balanceOf(it, rows, ms) } }
    val staffAccounts = people.filter { it.kind == "STAFF" }
    val staffNames = staffAccounts.map { it.name }
    fun run(block: suspend () -> Unit) { scope.launch { block() } }
    fun money(s: String): Long = num(s).also { if (it <= 0) toast(ctx, "مبلغ درست نیست") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) run {
            val msg = try {
                val text = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }
                Ledger.import(ctx, text)
            } catch (e: Exception) { "فایل حساب معتبر نیست." }
            start = Ledger.start(ctx)
            toast(ctx, msg)
        }
    }

    fun payForm(person: String) = Form("پرداخت / دریافت — $person", listOf(Field("مبلغ (ریال)"), Field("شرح", "واریز_$person"), Field("مسیر", "به شرکت"),
        Field("پول به کجا رفت", "روحی", PARTNERS + listOf(CUSTOMERS, "هیچ‌کدام (مستقیم)")))) { v ->
        val a = money(v[0]); if (a > 0) run { Ledger.payment(ctx, person, a, v[1], v[2], v[3]) }
    }
    fun editForm(e: Entry) = Form("ردیف ${e.customer}", listOf(Field("پرسنل", e.person, staffNames), Field("مبلغ (ریال)", e.amount.toString()), Field("درصد", e.percent.toString()))) { v ->
        val a = num(v[1]); val p = num(v[2]).toInt()
        if (v[0].isNotEmpty() && a > 0 && p in 0..100) run { dao.update(e.copy(person = v[0], amount = a, percent = p, commission = a * p / 100, note = "")) }
        else toast(ctx, "پرسنل، مبلغ و درصد را کامل کنید")
    }

    // دانلود اکسل: همهٔ برگه‌ها با همان رنگ‌ها و ترتیب
    fun allSheets(): List<Pair<String, SheetData>> {
        val noEd: Ed = { _, _ -> }
        val noTap: (List<Entry>) -> Unit = { }
        return listOf(
            "حساب کل" to totalSheet(Pair(balances["روحی"] ?: 0L, balances["صمدی"] ?: 0L), balances[CUSTOMERS] ?: 0L, staffAccounts.sumOf { balances[it.name] ?: 0L }),
            "حساب مشتریان" to customersSheet(rows, noEd, noTap),
            "حساب پرسنل و ماهانه" to personnelSheet(people, rows, ms, balances) { _, _ -> },
            "تنخواه" to pettySheet(rows, ms, noEd, noTap)
        ) + people.filter { it.kind == "PARTNER" }.map { it.name to partnerSheet(it, rows, ms, noEd, noTap) } +
            staffAccounts.map { it.name to staffSheet(it, rows, noEd, noTap) }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { uri: Uri? ->
        if (uri != null) run {
            val sheets = allSheets()
            val ok = try {
                withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)!!.use { AccountsXlsx.write(it, sheets) } }
                true
            } catch (e: Exception) { false }
            toast(ctx, if (ok) "فایل اکسل حساب‌ها ذخیره شد" else "ذخیرهٔ فایل ناموفق بود")
        }
    }
    val exportName = "حساب-${Jal.today().toString().replace('/', '-')}.xlsx"
    // تبدیل اکسل حساب‌ها به json (و در صورت تمایل ورود مستقیم)
    var conv by remember { mutableStateOf<ExcelLedger.Converted?>(null) }
    val xlsxIn = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) run {
            val res = try {
                val bytes = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }
                withContext(Dispatchers.Default) { ExcelLedger.convert(bytes, Jal.today().y) }
            } catch (e: Exception) { toast(ctx, "تبدیل ناموفق: ${e.message ?: "فایل اکسل خوانده نشد"}"); null }
            if (res != null) conv = res
        }
    }
    val convOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        val c = conv
        if (uri != null && c != null) run {
            val ok = try { withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)!!.bufferedWriter().use { it.write(c.json) } }; true } catch (e: Exception) { false }
            toast(ctx, if (ok) "فایل json ذخیره شد" else "ذخیره ناموفق بود")
        }
    }
    val jsonOut = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) run {
            val ok = try {
                val text = Ledger.exportJson(ctx)
                withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)!!.bufferedWriter().use { it.write(text) } }
                true
            } catch (e: Exception) { false }
            toast(ctx, if (ok) "پشتیبان json حساب‌ها ذخیره شد" else "ذخیره ناموفق بود")
        }
    }
    val jsonIn = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) run {
            val text = try { withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } } } catch (e: Exception) { "" }
            val valid = try { org.json.JSONObject(text).optString("format") == "enik-ledger-1" } catch (e: Exception) { false }
            if (!valid) toast(ctx, "این فایل پشتیبان حساب‌ها نیست")
            else form = Form("همهٔ حساب‌های فعلی با این فایل جایگزین شود؟", emptyList(), "جایگزین شود") {
                run {
                    toast(ctx, try { Ledger.restore(ctx, text) } catch (e: Exception) { "بازیابی ناموفق بود" })
                    start = Ledger.start(ctx); ltime = Ledger.time(ctx)
                }
            }
        }
    }

    val fixed = listOf("⚙ عملیات", "حساب کل", "حساب مشتریان", "حساب پرسنل و ماهانه", "تنخواه", "روحی", "صمدی")
    val titles = fixed + staffNames
    val sel = tab.coerceIn(0, titles.size - 1)
    val partnerSum = Pair(balances["روحی"] ?: 0L, balances["صمدی"] ?: 0L)
    val custSum = balances[CUSTOMERS] ?: 0L
    val staffSum = staffAccounts.sumOf { balances[it.name] ?: 0L }

    Column(Modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = sel, edgePadding = 4.dp) {
            titles.forEachIndexed { i, t -> Tab(selected = sel == i, onClick = { tab = i }, text = { Text(t) }) }
        }
        when {
            sel == 0 -> {
                LazyColumn(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Button(onClick = { export.launch(exportName) }, modifier = Modifier.fillMaxWidth()) { Text("📥 دانلود اکسل همهٔ حساب‌ها") } }
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp)) {
                                Text(if (partnerSum.first + partnerSum.second == custSum + staffSum) "✓ حساب‌ها می‌خواند" else "⚠️ اختلاف: ${fmt(partnerSum.first + partnerSum.second - custSum - staffSum)}")
                                Tick("افزودن خودکار از «ثبت‌شده‌ها»", start != 0) { on ->
                                    if (on) { val t = Jal.today(); Ledger.setStart(ctx, t); start = t.key; run { Ledger.sync(ctx) } }
                                    else { Ledger.disable(ctx); start = 0 }
                                }
                                Text(if (start == 0) "خاموش؛ کارهای ثبت‌شده به حساب نمی‌روند." else "روشن؛ کارهای از تاریخ ${start / 10000}/${start / 100 % 100}/${start % 100} به بعد، در روز کار و ساعت $ltime، به حساب هر نیرو می‌روند.")
                            }
                        }
                    }
                    item {
                        Column {
                            TextButton(onClick = { xlsxIn.launch(arrayOf("*/*")) }) { Text("📊 تبدیل اکسل به json") }
                            Row {
                                TextButton(onClick = { jsonOut.launch("حساب-پشتیبان-${Jal.today().toString().replace('/', '-')}.json") }) { Text("💾 پشتیبان json حساب‌ها") }
                                TextButton(onClick = { jsonIn.launch(arrayOf("*/*")) }) { Text("♻️ بازیابی از پشتیبان") }
                            }
                            if (rows.none { it.imported }) Button(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("📥 ورود حساب‌های فعلی (فایل json)") }
                            Row {
                                TextButton(onClick = { form = Form("شروع افزودن خودکار", listOf(Field("اولین تاریخی که در اکسل ثبت نشده", Jal.today().toString()))) { v ->
                                    val d = Jal.parse(v[0])
                                    if (d == null) toast(ctx, "تاریخ درست نیست") else { Ledger.setStart(ctx, d); start = d.key; run { Ledger.sync(ctx) } }
                                } }) { Text("تاریخ شروع") }
                                TextButton(onClick = { run { Ledger.sync(ctx, true) } }) { Text("ثبت کارهای امروز") }
                                TextButton(onClick = { form = Form("ساعت انتقال کارها به حساب", listOf(Field("ساعت (مثلاً 21:30)", ltime))) { v ->
                                    val t = fixDigits(v[0]).trim()
                                    val p = t.split(":")
                                    if (p.size == 2 && p[0].toIntOrNull() in 0..23 && p[1].toIntOrNull() in 0..59) { Ledger.setTime(ctx, "%02d:%02d".format(p[0].toInt(), p[1].toInt())); ltime = Ledger.time(ctx) }
                                    else toast(ctx, "ساعت درست نیست")
                                } }) { Text("ساعت انتقال: $ltime") }
                            }
                            Row {
                                TextButton(onClick = { form = Form("نفر جدید", listOf(Field("نام و نام خانوادگی"), Field("درصد کمیسیون", "25"))) { v ->
                                    val n = v[0].trim(); val p = num(v[1]).toInt()
                                    if (n.isEmpty() || p !in 0..100 || people.any { normFa(it.name) == normFa(n) }) toast(ctx, "نام تکراری یا ناقص است")
                                    else run { Ledger.addPerson(ctx, n, p) }
                                } }) { Text("➕ نفر جدید") }
                                TextButton(onClick = { form = Form("هزینهٔ شرکت", listOf(Field("شرح"), Field("مبلغ (ریال)"), Field("پرداخت‌کننده", "روحی", PARTNERS))) { v ->
                                    val a = money(v[1]); if (a > 0) run { Ledger.expense(ctx, v[0], a, v[2]) }
                                } }) { Text("هزینه") }
                                TextButton(onClick = { form = Form("واریز بین شریک‌ها", listOf(Field("از", "صمدی", PARTNERS), Field("به", "روحی", PARTNERS), Field("مبلغ (ریال)"))) { v ->
                                    val a = money(v[2]); if (a > 0 && v[0] != v[1]) run { Ledger.transfer(ctx, v[0], v[1], a) }
                                } }) { Text("واریز شریک") }
                            }
                            if (staffNames.isNotEmpty()) TextButton(onClick = { form = Form("بدهی مشتری", listOf(Field("نام مشتری"), Field("پرسنل", staffNames[0], staffNames), Field("مبلغ (ریال)"))) { v ->
                                val a = money(v[2]); if (a > 0) run { Ledger.debt(ctx, v[0], v[1], a) }
                            } }) { Text("ثبت بدهی مشتری") }
                        }
                    }
                    val pending = rows.filter { it.kind == "JOB" && !it.imported && (it.person.isEmpty() || it.amount == 0L) }
                    if (pending.isNotEmpty()) {
                        item { Text("نیازمند تکمیل (${pending.size})", style = MaterialTheme.typography.titleMedium) }
                        items(pending, key = { "p${it.id}" }) { e ->
                            Card(Modifier.fillMaxWidth().clickable { form = editForm(e) }) {
                                Text("${e.date} — ${e.customer}، ${e.address}\n${e.person.ifEmpty { e.note }}${if (e.amount == 0L) " — مبلغ وارد نشده" else ""}", Modifier.padding(10.dp))
                            }
                        }
                    }
                }
            }
            else -> {
                val name = titles[sel]
                val tap: (List<Entry>) -> Unit = { picked = it }
                val sheet = when (name) {
                    "حساب کل" -> totalSheet(partnerSum, custSum, staffSum)
                    "حساب مشتریان" -> customersSheet(rows, ed, tap)
                    "حساب پرسنل و ماهانه" -> personnelSheet(people, rows, ms, balances) { who, code -> run {
                        val old = rows.firstOrNull { it.kind == "CODE" && it.person == who }
                        if (old != null) dao.update(old.copy(customer = code)) else dao.add(Entry(person = who, kind = "CODE", customer = code))
                    } }
                    "تنخواه" -> pettySheet(rows, ms, ed, tap)
                    "روحی", "صمدی" -> people.firstOrNull { it.name == name }?.let { partnerSheet(it, rows, ms, ed, tap) }
                    else -> staffAccounts.firstOrNull { it.name == name }?.let { staffSheet(it, rows, ed, tap) }
                }
                Column(Modifier.fillMaxSize()) {
                    val pct = staffAccounts.firstOrNull { it.name == name }?.percent ?: 25
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton(onClick = { export.launch(exportName) }) { Text("📥 دانلود اکسل") }
                        when {
                            sel >= fixed.size -> {
                                TextButton(onClick = { paste = "JOBS" to "چسباندن کارها (ستون‌های A تا G)"; pasteText = "" }) { Text("📋 چسباندن کارها") }
                                TextButton(onClick = { paste = "PAYS" to "چسباندن پرداخت‌ها (ستون‌های K تا N)"; pasteText = "" }) { Text("📋 چسباندن پرداخت‌ها") }
                            }
                            name == "روحی" || name == "صمدی" -> {
                                TextButton(onClick = { paste = "PAID" to "چسباندن پرداخت‌ها (تاریخ، شرح، مسیر، مبلغ)"; pasteText = "" }) { Text("📋 چسباندن پرداخت‌ها") }
                                TextButton(onClick = { paste = "OWED" to "چسباندن بدهی‌ها (از بابت، مبلغ)"; pasteText = "" }) { Text("📋 چسباندن بدهی‌ها") }
                            }
                            name == "حساب مشتریان" -> TextButton(onClick = { paste = "DEBTS" to "چسباندن بدهی مشتریان (ماه، تاریخ، آدرس، مشتری، مبلغ)"; pasteText = "" }) { Text("📋 چسباندن بدهی‌ها") }
                        }
                    }
                    if (sel >= fixed.size) Row {
                        TextButton(onClick = { form = payForm(name) }) { Text("پرداخت / دریافت") }
                        TextButton(onClick = { form = Form("کار دستی — $name", listOf(Field("تاریخ", Jal.today().toString()), Field("مشتری"), Field("آدرس"), Field("مبلغ (ریال)"), Field("درصد", (staffAccounts.firstOrNull { it.name == name }?.percent ?: 25).toString()))) { v ->
                            val d = Jal.parse(v[0]); val a = money(v[3]); val p = num(v[4]).toInt()
                            if (d != null && a > 0 && p in 0..100) run { dao.add(Entry(person = name, kind = "JOB", date = shortDate(d), month = monthKey(d), customer = v[1], address = v[2], amount = a, percent = p, commission = a * p / 100)) }
                            else toast(ctx, "تاریخ، مبلغ یا درصد درست نیست")
                        } }) { Text("کار دستی") }
                    }
                    if (sheet != null) SheetGrid(sheet, Modifier.weight(1f))
                }
            }
        }
    }

    if (picked.isNotEmpty()) AlertDialog(onDismissRequest = { picked = emptyList() }, title = { Text("ردیف انتخاب‌شده") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                picked.forEach { e ->
                    Text(listOf(e.date, e.customer, e.address, fmt(e.amount)).filter { it.isNotBlank() }.joinToString(" | "))
                    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("رنگ:")
                        Box(Modifier.padding(horizontal = 3.dp).size(30.dp).border(1.dp, Color.Gray).clickable { scope.launch { dao.update(e.copy(color = 0)); picked = picked.map { if (it.id == e.id) it.copy(color = 0) else it } } }, contentAlignment = androidx.compose.ui.Alignment.Center) { Text("✕") }
                        PALETTE.forEach { c ->
                            Box(Modifier.padding(horizontal = 3.dp).size(30.dp).background(Color(c)).border(1.dp, if (e.color == c) Color.Black else Color.Gray)
                                .clickable { scope.launch { dao.update(e.copy(color = c)); picked = picked.map { if (it.id == e.id) it.copy(color = c) else it } } })
                        }
                    }
                    Row {
                        TextButton(onClick = { insertRow(e, false) }) { Text("➕ درج بالا") }
                        TextButton(onClick = { insertRow(e, true) }) { Text("➕ درج پایین") }
                    }
                    Row {
                        TextButton(onClick = { moveRow(e, "top") }) { Text("⏫ اول") }
                        TextButton(onClick = { moveRow(e, "up") }) { Text("⬆") }
                        TextButton(onClick = { moveRow(e, "down") }) { Text("⬇") }
                        TextButton(onClick = { moveRow(e, "bottom") }) { Text("⏬ آخر") }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        if (e.kind == "DEBT") TextButton(onClick = { picked = emptyList(); form = Form("وصول ${e.customer}", listOf(Field("دریافت‌کننده", "روحی", PARTNERS))) { v -> run { Ledger.settle(ctx, e, v[0]) } } }) { Text("وصول شد") }
                        if (e.kind == "JOB") TextButton(onClick = { picked = emptyList(); form = editForm(e) }) { Text("اصلاح") }
                        TextButton(onClick = { picked = emptyList(); form = Form("این ردیف حذف شود؟", emptyList()) { run { Ledger.remove(ctx, e) } } }) { Text("🗑 حذف ردیف", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { picked = emptyList() }) { Text("بستن") } })
    conv?.let { c ->
        AlertDialog(onDismissRequest = { conv = null }, title = { Text("نتیجهٔ تبدیل اکسل") },
            text = { Text(c.report, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                Row {
                    TextButton(onClick = { convOut.launch("حساب-${Jal.today().toString().replace('/', '-')}.json") }) { Text("ذخیره json") }
                    TextButton(onClick = {
                        run { toast(ctx, Ledger.import(ctx, c.json)); start = Ledger.start(ctx) }
                        conv = null
                    }) { Text("ورود به حساب‌ها") }
                }
            },
            dismissButton = { TextButton(onClick = { conv = null }) { Text("بستن") } })
    }
    paste?.let { (kind, title) ->
        val who = titles[sel.coerceAtLeast(0)]
        AlertDialog(onDismissRequest = { paste = null }, title = { Text(title) },
            text = {
                Column {
                    Text("در اکسل ردیف‌ها را انتخاب و کپی کنید، سپس اینجا Paste کنید. ستون‌ها باید به همین ترتیب باشند.")
                    OutlinedTextField(value = pasteText, onValueChange = { pasteText = it }, minLines = 6, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(onClick = {
                val pct = staffAccounts.firstOrNull { it.name == who }?.percent ?: 25
                val person = if (kind == "DEBTS") CUSTOMERS else who
                run { val n = Ledger.paste(ctx, kind, person, pasteText, pct); toast(ctx, "$n ردیف اضافه شد") }
                paste = null
            }) { Text("افزودن") } },
            dismissButton = { TextButton(onClick = { paste = null }) { Text("انصراف") } })
    }
    form?.let { f -> FormDialog(f) { form = null } }
}
