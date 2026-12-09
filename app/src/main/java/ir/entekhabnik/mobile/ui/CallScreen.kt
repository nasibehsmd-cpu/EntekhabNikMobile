package ir.entekhabnik.mobile.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import ir.entekhabnik.mobile.*

@SuppressLint("MissingPermission")
fun loadSims(ctx: Context): List<Pair<PhoneAccountHandle, String>> = try {
    val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
    tm.callCapablePhoneAccounts.map { h -> h to (tm.getPhoneAccount(h)?.label?.toString() ?: "سیم‌کارت") }
} catch (e: SecurityException) {
    emptyList()
}

fun placeCall(ctx: Context, number: String, h: PhoneAccountHandle?) {
    val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
    val i = Intent(if (granted) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.parse("tel:$number"))
    if (granted && h != null) i.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, h)
    try { ctx.startActivity(i) } catch (e: SecurityException) {
        ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
    }
}

private val RES = listOf(
    "پاسخ داد" to null, "پاسخ نداد" to null, "شماره اشتباه بود" to "شماره اشتباه",
    "درخواست تماس مجدد داشت" to null, "سفارش ثبت کرد" to "REG",
    "فعلاً نیاز به خدمات ندارد" to "نیاز ندارد", "نیاز به پیگیری بیشتر دارد" to null
)

@Composable
fun CallScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val orders by vm.orders.collectAsState()
    val f = vm.callFlt
    val sel = vm.callSel
    val hs = rememberScrollState()
    var stage by vm::cStage // 0 انتخاب، 2 اجرا، 3 توقف
    var confirm by remember { mutableStateOf(false) }
    var queue by vm::cQueue
    var idx by vm::cIdx
    var sims by remember { mutableStateOf(listOf<Pair<PhoneAccountHandle, String>>()) }
    var simIdx by vm::cSim
    var regFor by remember { mutableStateOf<Order?>(null) }
    var delFor by remember { mutableStateOf<Order?>(null) }
    var note by vm::cNote
    var next by vm::cNext
    val all = remember(orders, vm.set.lateMonths) { candidates(orders, vm.set) }
    val rows = remember(all, f.month, f.job, f.staff, f.win) { applyFilter(all, f) }
    val months = monthsOf(orders)
    val jobs = orders.map { it.job }.filter { it.isNotBlank() }.distinct()
    val staffs = orders.map { it.staff }.filter { it.isNotBlank() }.distinct()

    val selKey = "${f.month}|${f.job}|${f.staff}|${f.win}"
    LaunchedEffect(selKey) {
        if (vm.callKey != selKey) { vm.callKey = selKey; sel.clear() }
    }
    LaunchedEffect(Unit) { if (stage != 0 && sims.isEmpty()) sims = loadSims(ctx) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        sims = loadSims(ctx); simIdx = 0; idx = 0; stage = 2
    }

    if (stage == 0) {
        LazyColumn(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FilterBar(f, months, jobs, full = false, staffs = staffs) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { sel.clear(); rows.forEach { if (callNumber(it.o).isNotEmpty()) sel[it.o.id] = true } }, modifier = Modifier.weight(1f)) { Text("انتخاب همه") }
                    OutlinedButton(onClick = { sel.clear() }, modifier = Modifier.weight(1f)) { Text("هیچ‌کدام") }
                }
            }
            item { Text("انتخاب‌شده: ${sel.size} از ${rows.size} | ⚠️ یعنی شمارهٔ ناقص (قابل انتخاب نیست)") }
            item { Box(Modifier.horizontalScroll(hs)) { HeaderRow(listOf("" to 48, "⭐" to 40, "روز" to 110, "تاریخ" to 60, "مشتری" to 120, "پرسنل معرفی‌شده" to 130, "شماره" to 120, "نوع کار" to 90, "توضیحات" to 260, "تاریخ" to 100)) } }
            items(rows, key = { it.o.id }) { c ->
                val p = callNumber(c.o)
                Row(Modifier.horizontalScroll(hs), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(48.dp)) {
                        Checkbox(checked = sel[c.o.id] == true, enabled = p.isNotEmpty(), onCheckedChange = { if (it) sel[c.o.id] = true else sel.remove(c.o.id) })
                    }
                    Cell(if (c.prio) "⭐" else "", 40); Cell(monthLabel(c.o), 110); Cell(c.o.day, 60); Cell(c.o.customer, 120); Cell(c.o.staff, 130)
                    Cell(if (p.isEmpty()) "⚠️ ناقص" else p, 120); Cell(c.o.job, 90); Cell(c.o.notes, 260); Cell(c.o.followDate, 100)
                }
            }
            item {
                Button(onClick = { if (sel.isEmpty()) toast(ctx, "اول مشتری‌ها را تیک بزن") else confirm = true }, modifier = Modifier.fillMaxWidth()) { Text("شروع صف تماس") }
            }
        }
        if (confirm) AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("تماس با ${sel.size} مشتری شروع شود؟") },
            text = { Text("هر تماس فقط با فشردن دکمهٔ تماس برقرار می‌شود و همیشه می‌توانی توقف یا لغو کنی.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    queue = rows.map { it.o.id }.filter { sel[it] == true }
                    perm.launch(arrayOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE))
                }) { Text("بله، شروع") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("انصراف") } }
        )
        return
    }

    if (stage == 3) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("صف متوقف شد", style = MaterialTheme.typography.titleLarge)
            Button(onClick = { stage = 2 }, modifier = Modifier.fillMaxWidth()) { Text("ادامه") }
            OutlinedButton(onClick = { stage = 0 }, modifier = Modifier.fillMaxWidth()) { Text("لغو صف") }
        }
        return
    }

    val curId = queue.getOrNull(idx)
    val o = orders.firstOrNull { it.id == curId }
    when {
        curId == null -> Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("صف تمام شد ✓", style = MaterialTheme.typography.titleLarge)
            Button(onClick = { stage = 0 }, modifier = Modifier.fillMaxWidth()) { Text("بازگشت") }
        }
        o == null -> LaunchedEffect(idx) { idx++ }
        else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // جواب مشتری را بنویس و Enter/Done بزن یا «ثبت جواب و تماس بعدی»؛ در توضیحات ثبت می‌شود و صف به مشتری بعدی می‌رود
            val saveNext: () -> Unit = {
                if (note.isBlank()) toast(ctx, "اول جواب مشتری را بنویس")
                else {
                    val nx = if (next.isBlank()) null else Jal.parse(next)?.toString()
                    if (next.isNotBlank() && nx == null) toast(ctx, "تاریخ پیگیری درست نیست")
                    else { vm.addNote(o, note.trim(), null, nx); note = ""; next = ""; idx++ }
                }
            }
            Text("مشتری ${idx + 1} از ${queue.size}")
            Text(o.customer, style = MaterialTheme.typography.headlineSmall)
            KV("شماره", callNumber(o)); KV("پرسنل معرفی‌شده", o.staff); KV("آدرس", o.address); KV("نوع کار", o.job); KV("تاریخ نظافت", "${o.day} ${monthLabel(o)}"); KV("توضیحات", o.notes); KV("تاریخ", o.followDate)
            if (sims.size > 1) Dropdown("سیم‌کارت", sims[simIdx.coerceIn(0, sims.size - 1)].second, sims.map { it.second }, { simIdx = sims.indexOfFirst { s -> s.second == it }.coerceAtLeast(0) })
            Button(onClick = { placeCall(ctx, callNumber(o), sims.getOrNull(simIdx)?.first) }, modifier = Modifier.fillMaxWidth()) { Text("📞 تماس با ${callNumber(o)}") }
            CField(value = note, onValueChange = { note = it }, label = { Text("مشتری چه گفت؟ (بنویس و Enter بزن تا تماس بعدی)") }, singleLine = true, imeAction = ImeAction.Done, onDone = saveNext, modifier = Modifier.fillMaxWidth())
            CField(value = next, onValueChange = { next = it }, label = { Text("پیگیری بعدی (شمسی) — اختیاری") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = saveNext, modifier = Modifier.fillMaxWidth()) { Text("✅ ثبت جواب و تماس بعدی") }
            RES.forEach { r ->
                OutlinedButton(
                    onClick = {
                        if (r.second == "REG") { regFor = o; return@OutlinedButton }
                        val nx = if (next.isBlank()) null else Jal.parse(next)?.toString()
                        if (next.isNotBlank() && nx == null) { toast(ctx, "تاریخ پیگیری درست نیست"); return@OutlinedButton }
                        vm.addNote(o, if (note.isBlank()) r.first else "${r.first}: ${note.trim()}", r.second, nx)
                        note = ""; next = ""; idx++
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(r.first) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { idx++ }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) { Text("رد کردن", fontSize = 12.sp) }
                OutlinedButton(onClick = { stage = 3 }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) { Text("توقف", fontSize = 12.sp) }
                OutlinedButton(onClick = { stage = 0 }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) { Text("لغو", fontSize = 12.sp) }
                OutlinedButton(onClick = { delFor = o }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) { Text("🗑 حذف", fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    delFor?.let { d ->
        AlertDialog(
            onDismissRequest = { delFor = null },
            title = { Text("«${d.customer}» حذف شود؟") },
            text = { Text("از بخش سفارش‌ها هم حذف می‌شود و قابل بازگشت نیست.") },
            confirmButton = { TextButton(onClick = { vm.delete(d); delFor = null; note = ""; next = "" }) { Text("بله، حذف شود") } },
            dismissButton = { TextButton(onClick = { delFor = null }) { Text("انصراف") } }
        )
    }
    regFor?.let { r ->
        RegisterDialog(r, "", { regFor = null }) { g ->
            vm.register(r, g.copy(note = g.note.ifBlank { note.trim() }))
            regFor = null; note = ""; next = ""; idx++
        }
    }
}
