package ir.entekhabnik.mobile.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ir.entekhabnik.mobile.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale

private fun rial(n: Long): String = NumberFormat.getInstance(Locale.US).format(n)

private class Field(val label: String, val initial: String = "", val options: List<String> = emptyList())
private class Form(val title: String, val fields: List<Field>, val save: (List<String>) -> Unit)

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
        confirmButton = { TextButton(onClick = { f.save(values.toList()); close() }) { Text("ثبت") } },
        dismissButton = { TextButton(onClick = close) { Text("انصراف") } })
}

@Composable
fun AccountsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { AppDb.get(ctx).ledger() }
    val people by remember { dao.people() }.collectAsState(emptyList())
    val rows by remember { dao.rows() }.collectAsState(emptyList())
    var open by remember { mutableStateOf<String?>(null) }
    var form by remember { mutableStateOf<Form?>(null) }
    var start by remember { mutableIntStateOf(Ledger.start(ctx)) }
    LaunchedEffect(Unit) { Ledger.sync(ctx) }
    val ms = remember(rows) { months(rows) }
    val balances = remember(people, rows) { people.associate { it.name to balanceOf(it, rows, ms) } }
    val staffNames = people.filter { it.kind == "STAFF" }.map { it.name }
    fun run(block: suspend () -> Unit) { scope.launch { block() } }
    fun money(s: String): Long = num(s).also { if (it <= 0) toast(ctx, "مبلغ درست نیست") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) run {
            val msg = try {
                val text = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }
                Ledger.import(ctx, text)
            } catch (e: Exception) { "فایل حساب معتبر نیست." }
            toast(ctx, msg)
        }
    }

    fun payForm(person: String) = Form("پرداخت / دریافت — $person", listOf(Field("مبلغ (ریال)"), Field("شرح", "واریز_$person"), Field("مسیر", "به شرکت"),
        Field("پول دست چه کسی رسید", "روحی", PARTNERS + "هیچ‌کدام (مستقیم)"))) { v ->
        val a = money(v[0]); if (a > 0) run { Ledger.payment(ctx, person, a, v[1], v[2], v[3]) }
    }

    fun editForm(e: Entry) = Form("ردیف ${e.customer}", listOf(Field("پرسنل", e.person, staffNames), Field("مبلغ (ریال)", e.amount.toString()), Field("درصد", e.percent.toString()))) { v ->
        val a = num(v[1]); val p = num(v[2]).toInt()
        if (v[0].isNotEmpty() && a > 0 && p in 0..100) run { dao.update(e.copy(person = v[0], amount = a, percent = p, commission = a * p / 100, note = "")) }
        else toast(ctx, "پرسنل، مبلغ و درصد را کامل کنید")
    }

    BackHandler(open != null) { open = null }
    val person = people.firstOrNull { it.name == open }

    LazyColumn(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (person == null) {
            val partners = people.filter { it.kind == "PARTNER" }.sumOf { balances[it.name] ?: 0L }
            val others = people.filter { it.kind != "PARTNER" }.sumOf { balances[it.name] ?: 0L }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text("حساب کل", style = MaterialTheme.typography.titleLarge)
                        Text("جمع حساب شریک‌ها: ${rial(partners)}")
                        Text("پرسنل + مشتریان: ${rial(others)}")
                        Text(if (partners == others) "✓ حساب‌ها می‌خواند" else "⚠️ اختلاف: ${rial(partners - others)}")
                        Text(if (start == 0) "افزودن خودکار از «ثبت‌شده‌ها»: خاموش" else "افزودن خودکار از تاریخ ${start / 10000}/${start / 100 % 100}/${start % 100}")
                    }
                }
            }
            item {
                Column {
                    if (rows.none { it.imported }) Button(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("📥 ورود حساب‌های فعلی (فایل json)") }
                    Row {
                        TextButton(onClick = { form = Form("شروع افزودن خودکار", listOf(Field("اولین تاریخی که در اکسل ثبت نشده", Jal.today().toString()))) { v ->
                            val d = Jal.parse(v[0])
                            if (d == null) toast(ctx, "تاریخ درست نیست") else { Ledger.setStart(ctx, d); start = d.key; run { Ledger.sync(ctx) } }
                        } }) { Text("تاریخ شروع") }
                        TextButton(onClick = { run { Ledger.sync(ctx, true) } }) { Text("ثبت کارهای امروز") }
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
            items(people, key = { it.name }) { a ->
                val b = balances[a.name] ?: 0L
                Card(Modifier.fillMaxWidth().clickable { open = a.name }) {
                    Column(Modifier.padding(10.dp)) {
                        Text(a.name, style = MaterialTheme.typography.titleMedium)
                        Text(when {
                            a.kind == "PARTNER" -> if (b >= 0) "طلب از شرکت: ${rial(b)}" else "بدهی به شرکت: ${rial(-b)}"
                            a.kind == "CUSTOMERS" -> "جمع بدهی: ${rial(b)}"
                            b == 0L -> "صفر"
                            b > 0 -> "بدهی کارگر: ${rial(b)}"
                            else -> "بدهی شرکت: ${rial(-b)}"
                        })
                    }
                }
            }
            if (ms.isNotEmpty()) item { Text("سود ماهانه (تنخواه)", style = MaterialTheme.typography.titleMedium) }
            items(ms, key = { it.month }) { m ->
                Text("${m.month} ${MONTHS.getOrElse(m.month.substringAfter('/').toInt() - 1) { "" }}\nکمیسیون ${rial(m.income)} − هزینه ${rial(m.expense)} = سود ${rial(m.profit)}\nروحی ${rial(m.rouhi)} | صمدی ${rial(m.samadi)}")
            }
        } else {
            val mine = rows.filter { it.person == person.name && it.kind != "VOID" }
            item {
                Column {
                    TextButton(onClick = { open = null }) { Text("‹ همهٔ حساب‌ها") }
                    Text(person.name, style = MaterialTheme.typography.titleLarge)
                    Text("مانده: ${rial(balances[person.name] ?: 0L)}")
                    if (person.kind == "STAFF") {
                        Text("جمع کمیسیون: ${rial(mine.filter { it.kind == "JOB" }.sumOf { it.commission })} | جمع واریز: ${rial(mine.filter { it.kind == "PAY" }.sumOf { it.amount })}")
                        Row {
                            TextButton(onClick = { form = payForm(person.name) }) { Text("پرداخت / دریافت") }
                            TextButton(onClick = { form = Form("کار جدید — ${person.name}", listOf(Field("تاریخ", Jal.today().toString()), Field("مشتری"), Field("آدرس"), Field("مبلغ (ریال)"), Field("درصد", person.percent.toString()))) { v ->
                                val d = Jal.parse(v[0]); val a = money(v[3]); val p = num(v[4]).toInt()
                                if (d != null && a > 0 && p in 0..100) run { dao.add(Entry(person = person.name, kind = "JOB", date = shortDate(d), month = monthKey(d), customer = v[1], address = v[2], amount = a, percent = p, commission = a * p / 100)) }
                                else toast(ctx, "تاریخ، مبلغ یا درصد درست نیست")
                            } }) { Text("کار دستی") }
                        }
                    }
                }
            }
            val titles = mapOf("JOB" to "کارها", "MARK" to "کارها", "PAY" to "پرداخت / واریز / بدهی شرکت", "OWED" to "بدهی شرکت به ${person.name}", "PAID" to "پرداخت به ${person.name}", "DEBT" to "بدهی مشتریان")
            mine.groupBy { titles[it.kind] ?: "" }.forEach { (title, list) ->
                item { Text(title, style = MaterialTheme.typography.titleMedium) }
                items(list, key = { it.id }) { e ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(8.dp)) {
                            if (e.kind == "MARK") Text("— ${e.customer}: ${rial(e.amount)} —")
                            else {
                                Text(listOf(e.date, e.customer, e.address).filter { it.isNotBlank() }.joinToString(" | "))
                                Text("مبلغ ${rial(e.amount)}" + if (e.kind == "JOB") " | کمیسیون ${rial(e.commission)}" else "")
                                val extra = listOf(e.mobile, e.landline, e.note).filter { it.isNotBlank() }.joinToString(" | ")
                                if (extra.isNotEmpty()) Text(extra)
                            }
                            Row {
                                if (e.kind == "DEBT") TextButton(onClick = { form = Form("وصول ${e.customer}", listOf(Field("دریافت‌کننده", "روحی", PARTNERS))) { v -> run { Ledger.settle(ctx, e, v[0]) } } }) { Text("وصول شد") }
                                if (!e.imported && e.kind == "JOB") TextButton(onClick = { form = editForm(e) }) { Text("اصلاح") }
                                if (!e.imported && e.link != "settle") TextButton(onClick = { form = Form("این ردیف حذف شود؟", emptyList()) { run { Ledger.remove(ctx, e) } } }) { Text("حذف") }
                            }
                        }
                    }
                }
            }
        }
    }
    form?.let { f -> FormDialog(f) { form = null } }
}
