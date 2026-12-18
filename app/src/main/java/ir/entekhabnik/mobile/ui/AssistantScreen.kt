package ir.entekhabnik.mobile.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import ir.entekhabnik.mobile.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private class Plan(val title: String, val info: String, val delete: Boolean = false, val old: Order? = null, val run: () -> Unit)

private fun line(o: Order) = "${o.customer} | ${o.month}، روز ${o.day} ${o.time} | ${o.job} | ${o.staff} | ${money(o.amount)}\n${o.address}" +
    (if (o.registered) " (ثبت‌شده)" else "") + (if (o.notes.isBlank()) "" else "\n${o.notes}")

@Composable
fun AssistantScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val orders by vm.orders.collectAsState()
    val saved = remember { loadAi(ctx) }
    var url by remember { mutableStateOf(saved.first) }
    var token by remember { mutableStateOf(saved.second) }
    var setup by remember { mutableStateOf(saved.second.isEmpty()) }
    var input by remember { mutableStateOf("") }
    val micCtx = LocalContext.current
    // تشخیص گفتار سیستم اندروید؛ متن گفته‌شده فقط در کادر می‌آید و تا «ارسال» نزنید اجرا نمی‌شود
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val said = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (said.isNotBlank()) input = if (input.isBlank()) said else "$input $said"
        }
    }
    var out by remember { mutableStateOf("مثلاً: سفارش‌های احمدی را نشان بده") }
    var busy by remember { mutableStateOf(false) }
    var choices by remember { mutableStateOf(listOf<Pair<String, () -> Unit>>()) }
    var plan by remember { mutableStateOf<Plan?>(null) }
    var sure by remember { mutableStateOf<Plan?>(null) }

    fun done(p: Plan) {
        plan = null; sure = null
        if (p.old != null && vm.orders.value.firstOrNull { it.id == p.old.id } != p.old) out = "این ردیف تغییر کرده؛ دوباره درخواست بده."
        else { p.run(); out = "انجام شد ✅" }
    }

    fun handle(tool: String, a: JSONObject, phones: Map<String, String>) {
        fun s(k: String): String {
            var v = a.optString(k).trim()
            phones.forEach { (p, n) -> v = v.replace(p, n) }
            return v
        }
        fun has(k: String) = s(k).isNotEmpty()
        if (tool == "request_call" || tool == "call_history") { out = "این مورد از صندوق دستیار (📥) انجام می‌شود."; return }
        val all = vm.orders.value

        if (tool == "generate_report") {
            val l = all.filter { !has("month") || it.month == fixDigits(s("month")) }
            val reg = l.filter { it.registered }
            out = "ردیف‌ها: ${l.size}\nثبت‌شده: ${reg.size}\nجمع مبلغ ثبت‌شده: ${money(reg.sumOf { it.amount })} ریال\nکنسل: ${l.count { it.cancelled }}\n" +
                reg.groupingBy { it.job.ifBlank { "نامشخص" } }.eachCount().entries.joinToString("\n") { "${it.key}: ${it.value}" }
            return
        }
        if (tool == "create_customer") {
            val d = Jal.today()
            val m = if (has("month")) s("month") else "${MONTHS[d.m - 1]} ${d.y}"
            val b = Jal.base(m, if (has("day")) s("day") else d.d.toString())
            val am = parseAmount(s("amount"))
            if (!has("name") || b == null || b.d !in 1..Jal.monthLen(b.y, b.m) || am == null) { out = "نام، تاریخ یا مبلغ کامل یا درست نیست."; return }
            val o = Order(month = "${MONTHS[b.m - 1]} ${b.y}", day = b.d.toString(), customer = s("name"), address = s("address"),
                amount = am, landline = normPhone(s("landline")), mobile = normPhone(s("mobile")), staff = s("staff"), job = s("job"),
                notes = s("notes"), followDate = d.toString())
            val dup = o.mobile.isNotEmpty() && all.any { normPhone(it.mobile) == o.mobile }
            plan = Plan("ثبت مشتری جدید؟", line(o) + "\n${o.mobile} ${o.landline}" + if (dup) "\n⚠️ این شماره از قبل هست" else "") { vm.addCustomer(o) }
            return
        }

        val q = normSearch(s("query").ifEmpty { s("name") })
        if (q.isEmpty()) { out = "نام مشتری را هم بگو."; return }
        val groups = mutableListOf<MutableList<Order>>()
        all.filter { normSearch("${it.customer} ${it.address} ${it.mobile} ${it.landline}").contains(q) }.forEach { o ->
            groups.firstOrNull { sameCustomer(it[0], o) }?.add(o) ?: groups.add(mutableListOf(o))
        }

        fun orderFor(rows: List<Order>) {
            val c = rows.last()
            val b = Jal.base(s("month"), s("day"))
            val am = parseAmount(s("amount"))
            if (b == null || b.d !in 1..Jal.monthLen(b.y, b.m) || am == null) { out = "ماه، سال و روز کار را درست بگو؛ مثلاً ۲۰ دی ۱۴۰۵."; return }
            val o = Order(month = "${MONTHS[b.m - 1]} ${b.y}", day = b.d.toString(), customer = c.customer,
                address = s("address").ifEmpty { c.address }, amount = am, landline = c.landline, mobile = c.mobile,
                staff = s("staff").ifEmpty { c.staff }, job = s("job").ifEmpty { c.job }, notes = s("notes"),
                followDate = Jal.today().toString(), time = s("time"))
            val lead = rows.firstOrNull { !it.registered }
            plan = Plan("ثبت سفارش؟", line(o) + if (lead != null) "\n\nمثل فرم برنامه، این ردیف به «ثبت‌شده‌ها» می‌رود و عوض می‌شود:\n${line(lead)}" else "", old = lead) {
                if (lead != null) vm.moveToRegistered(lead.id, o) else vm.addRegistered(o.copy(registered = true))
            }
        }

        fun change(o: Order) {
            if (tool == "delete_order") { plan = Plan("حذف این ردیف؟", line(o), true, o) { vm.delete(o) }; return }
            val b = if (has("month") || has("day")) Jal.base(s("month").ifEmpty { o.month }, s("day").ifEmpty { o.day }) else null
            val am = if (has("amount")) parseAmount(s("amount")) else o.amount
            if (am == null || ((has("month") || has("day")) && (b == null || b.d !in 1..Jal.monthLen(b.y, b.m)))) { out = "تاریخ یا مبلغ درست نیست."; return }
            val n = o.copy(month = b?.let { "${MONTHS[it.m - 1]} ${it.y}" } ?: o.month, day = b?.d?.toString() ?: o.day,
                amount = am, time = s("time").ifEmpty { o.time }, job = s("job").ifEmpty { o.job }, staff = s("staff").ifEmpty { o.staff },
                address = s("address").ifEmpty { o.address }, notes = s("notes").ifEmpty { o.notes })
            if (n == o) { out = "بگو چه چیزی تغییر کند."; return }
            plan = Plan("ویرایش سفارش؟", "قبل:\n${line(o)}\n\nبعد:\n${line(n)}", old = o) { vm.update(o.id) { n } }
        }

        fun pick(rows: List<Order>) {
            choices = emptyList()
            when (tool) {
                "create_order" -> orderFor(rows)
                "cancel_order" -> {
                    out = "کدام سفارش لغو شود؟"
                    choices = rows.filter { it.registered }.map { o -> line(o) to {
                        choices = emptyList(); plan = Plan("لغو سفارش؟", line(o), old = o) { vm.cancelOrder(o) }
                    } }
                }
                "update_order", "delete_order" -> {
                    out = "کدام ردیف؟"
                    choices = rows.map { o -> line(o) to { choices = emptyList(); change(o) } }
                }
                else -> out = rows.joinToString("\n\n") { line(it) }
            }
        }

        when (groups.size) {
            0 -> out = "مشتری‌ای پیدا نشد."
            1 -> pick(groups[0])
            else -> { out = "چند مشتری پیدا شد؛ انتخاب کن:"; choices = groups.map { g -> "${g[0].customer}\n${g[0].address}" to { pick(g) } } }
        }
    }

    fun send() {
        val phones = mutableMapOf<String, String>()
        val safe = Regex("(\\+98|0)?\\d([ -]?\\d){7,11}").replace(fixDigits(input)) { m ->
            "[PHONE_${phones.size + 1}]".also { phones[it] = m.value.replace(" ", "").replace("-", "") }
        }
        busy = true; choices = emptyList(); plan = null; out = "…"
        scope.launch {
            val r = withContext(Dispatchers.IO) { askAi(url, token, safe, Jal.today().toString()) }
            busy = false
            if (r.has("tool")) handle(r.getString("tool"), r.optJSONObject("args") ?: JSONObject(), phones)
            else out = r.optString("error").ifEmpty { r.optString("reply") }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (setup) {
            CField(value = url, onValueChange = { url = it }, label = { Text("آدرس Worker") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = token, onValueChange = { token = it }, label = { Text("توکن برنامه") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            Button(onClick = { saveAi(ctx, url, token); setup = false }) { Text("ذخیره") }
        } else TextButton(onClick = { setup = true }) { Text("تنظیم اتصال") }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CField(value = input, onValueChange = { input = it }, label = { Text("درخواست کامل را بنویس یا بگو") }, modifier = Modifier.weight(1f))
            FilledIconButton(onClick = {
                val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, "بفرمایید")
                try { mic.launch(i) } catch (e: ActivityNotFoundException) { toast(micCtx, "تشخیص گفتار روی این گوشی نصب نیست (برنامهٔ Google)") }
            }, modifier = Modifier.size(56.dp)) { Text("🎤") }
        }
        Button(onClick = { send() }, enabled = !busy && input.isNotBlank() && orders.size >= 0) { Text("ارسال") }
        Text(out)
        choices.forEach { (label, act) -> OutlinedButton(onClick = act, modifier = Modifier.fillMaxWidth()) { Text(label) } }
        plan?.let { p ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(p.title, style = MaterialTheme.typography.titleMedium)
                    Text(p.info)
                    Row {
                        TextButton(onClick = { if (p.delete) sure = p else done(p) }) { Text("تأیید") }
                        TextButton(onClick = { plan = null; out = "لغو شد؛ چیزی تغییر نکرد." }) { Text("انصراف") }
                    }
                }
            }
        }
    }
    sure?.let { p ->
        AlertDialog(onDismissRequest = { sure = null }, title = { Text("حذف قطعی؟") }, text = { Text("قابل بازگشت نیست.\n${p.info}") },
            confirmButton = { TextButton(onClick = { done(p) }) { Text("بله، حذف شود", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { sure = null }) { Text("انصراف") } })
    }
}
