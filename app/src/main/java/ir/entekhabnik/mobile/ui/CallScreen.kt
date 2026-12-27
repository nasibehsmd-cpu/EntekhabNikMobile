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
    "پاسخ نداد" to null, "شماره اشتباه بود" to "شماره اشتباه",
    "سفارش ثبت کرد" to "REG",
    "فعلاً نیاز به خدمات ندارد" to "نیاز ندارد",
    "تماس خودشان" to null, "تعمیرات" to null, "نماینده عوض شده" to null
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
    val all = remember(orders, vm.set.lateMonths, vm.set.ordersOnly) { candidates(orders, vm.set) }
    val rows0 = remember(all, f.month, f.job, f.staff, f.win, vm.set.ordersOnly) { applyFilter(all, f, vm.set.ordersOnly) }
    val rows = applyColTools(rows0, f, ::callText, ::callDate)
    val selCount = rows.count { sel[it.o.id] == true }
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
        vm.cDrafts.clear(); vm.cDir = 1; note = ""
    }

    if (stage == 0) {
        LazyColumn(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Tick("فقط آنچه در «سفارش‌ها» ثبت شده (همه، نه بیشتر)", vm.set.ordersOnly) { vm.set.ordersOnly = it; vm.set.save() }
            }
            item { FilterBar(f, months, jobs, full = false, staffs = staffs) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { f.showFilters = !f.showFilters }) {
                        Text(if (f.showFilters) "🔼 پنهان کردن دکمه‌های فیلتر" else "🔽 نمایش دکمه‌های فیلتر", fontSize = 13.sp)
                    }
                    if (f.colFilters.isNotEmpty() || f.sortCol >= 0) TextButton(onClick = { f.colFilters.clear(); f.sortCol = -1 }) {
                        Text("✕ پاک کردن فیلتر و مرتب‌سازی ستون‌ها", fontSize = 12.sp)
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { sel.clear(); rows.forEach { if (callNumber(it.o).isNotEmpty()) sel[it.o.id] = true } }, modifier = Modifier.weight(1f)) { Text("انتخاب همه") }
                    OutlinedButton(onClick = { sel.clear() }, modifier = Modifier.weight(1f)) { Text("هیچ‌کدام") }
                }
            }
            item { Text("انتخاب‌شده: $selCount از ${rows.size} | ⚠️ یعنی شمارهٔ ناقص (قابل انتخاب نیست)") }
            item {
                Box(Modifier.horizontalScroll(hs)) {
                    if (f.showFilters) FilterHeader(
                        CALL_COLS, lead = 48,
                        options = { i -> rows0.map { callText(it, i) }.distinct().sorted().take(300) },
                        active = f.colFilters, sortCol = f.sortCol, sortAsc = f.sortAsc,
                        onSort = { i, asc ->
                            if (asc == null) { f.sortCol = -1 } else { f.sortCol = i; f.sortAsc = asc }
                        },
                        onPick = { i, v ->
                            if (v == null) { f.colFilters.remove(i) } else { f.colFilters[i] = v }
                        },
                        disabled = emptySet()
                    ) else HeaderRow(listOf("" to 48) + CALL_COLS)
                }
            }
            items(rows, key = { it.o.id }) { c ->
                val p = callNumber(c.o)
                Row(Modifier.horizontalScroll(hs), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(48.dp)) {
                        Checkbox(checked = sel[c.o.id] == true, enabled = p.isNotEmpty(), onCheckedChange = { if (it) sel[c.o.id] = true else sel.remove(c.o.id) })
                    }
                    Cell(monthLabel(c.o), 110); Cell(c.o.day, 60); Cell(c.o.customer, 120); Cell(c.o.address, 220)
                    Cell(money(c.o.amount), 110); Cell(c.o.landline, 100); Cell(c.o.mobile, 110); Cell(c.o.staff, 130)
                    Cell(c.o.job, 90); Cell(c.o.notes, 260); Cell(c.o.followDate, 100)
                }
            }
            item {
                Button(onClick = { if (selCount == 0) toast(ctx, "اول مشتری‌ها را تیک بزن") else confirm = true }, modifier = Modifier.fillMaxWidth()) { Text("شروع صف تماس") }
            }
        }
        if (confirm) AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("تماس با $selCount مشتری شروع شود؟") },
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
            if (queue.isNotEmpty()) OutlinedButton(
                onClick = { vm.cDir = -1; idx = queue.size - 1; note = vm.cDrafts[queue.last()] ?: "" },
                modifier = Modifier.fillMaxWidth()
            ) { Text("→ برگشت به آخرین مشتری") }
            Button(onClick = { stage = 0 }, modifier = Modifier.fillMaxWidth()) { Text("بازگشت") }
        }
        o == null -> LaunchedEffect(idx) {
            // رد شدن از مشتری حذف‌شده، در همان جهتی که کاربر می‌رفت (قبلی یا بعدی)
            idx += vm.cDir
            if (idx < 0) { idx = 0; vm.cDir = 1 }
        }
        else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // جواب مشتری را بنویس و Enter/Done بزن یا «ثبت جواب و تماس بعدی»؛ در توضیحات ثبت می‌شود و صف به مشتری بعدی می‌رود
            val saveNext: () -> Unit = {
                if (note.isBlank()) toast(ctx, "اول جواب مشتری را بنویس")
                else { vm.addNote(o, note.trim()); vm.logCall(o, note.trim()); vm.cDrafts.remove(o.id); note = ""; vm.cDir = 1; idx++ }
            }
            // رفتن به مشتری قبلی/بعدی؛ جوابِ نیمه‌نوشته‌شدهٔ هر مشتری برای خودش نگه داشته می‌شود
            val goTo: (Int) -> Unit = { target ->
                if (note.isBlank()) vm.cDrafts.remove(o.id) else vm.cDrafts[o.id] = note
                vm.cDir = if (target >= idx) 1 else -1
                idx = target
                note = queue.getOrNull(target)?.let { vm.cDrafts[it] } ?: ""
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { goTo(idx - 1) }, enabled = idx > 0, modifier = Modifier.weight(1f)) { Text("→ مشتری قبلی") }
                Text("${idx + 1} / ${queue.size}", fontSize = 13.sp)
                OutlinedButton(onClick = { goTo(idx + 1) }, enabled = idx < queue.size - 1, modifier = Modifier.weight(1f)) { Text("مشتری بعدی ←") }
            }
            Text(o.customer, style = MaterialTheme.typography.headlineSmall)
            KV("شماره", callNumber(o)); KV("پرسنل معرفی‌شده", o.staff); KV("آدرس", o.address); KV("نوع کار", o.job); KV("تاریخ نظافت", "${o.day} ${monthLabel(o)}"); KV("توضیحات", o.notes); KV("تاریخ", o.followDate)
            if (o.notes.isNotBlank()) {
                val clipC = androidx.compose.ui.platform.LocalClipboardManager.current
                TextButton(onClick = { clipC.setText(androidx.compose.ui.text.AnnotatedString(o.notes)); toast(ctx, "توضیحات کپی شد") }) { Text("📋 کپی توضیحات") }
            }
            if (sims.size > 1) Dropdown("سیم‌کارت", sims[simIdx.coerceIn(0, sims.size - 1)].second, sims.map { it.second }, { simIdx = sims.indexOfFirst { s -> s.second == it }.coerceAtLeast(0) })
            Button(onClick = { placeCall(ctx, callNumber(o), sims.getOrNull(simIdx)?.first) }, modifier = Modifier.fillMaxWidth()) { Text("📞 تماس با ${callNumber(o)}") }
            CField(value = note, onValueChange = { note = it }, label = { Text("مشتری چه گفت؟ (بنویس و Enter بزن تا تماس بعدی)") }, singleLine = true, imeAction = ImeAction.Done, onDone = saveNext, modifier = Modifier.fillMaxWidth())
            Button(onClick = saveNext, modifier = Modifier.fillMaxWidth()) { Text("✅ ثبت جواب و تماس بعدی") }
            RES.forEach { r ->
                OutlinedButton(
                    onClick = {
                        if (r.second == "REG") { regFor = o; return@OutlinedButton }
                        vm.addNote(o, if (note.isBlank()) r.first else "${r.first}: ${note.trim()}", r.second)
                        vm.logCall(o, if (note.isBlank()) r.first else "${r.first}: ${note.trim()}")
                        vm.cDrafts.remove(o.id); note = ""; vm.cDir = 1; idx++
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(r.first) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { goTo(idx + 1) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) { Text("رد کردن", fontSize = 12.sp) }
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
            confirmButton = { TextButton(onClick = { vm.delete(d); vm.cDrafts.remove(d.id); delFor = null; note = "" }) { Text("بله، حذف شود") } },
            dismissButton = { TextButton(onClick = { delFor = null }) { Text("انصراف") } }
        )
    }
    regFor?.let { r ->
        RegisterDialog(r, "", { regFor = null }) { g ->
            vm.register(r, g.copy(note = g.note.ifBlank { note.trim() }))
            vm.cDrafts.remove(r.id); regFor = null; note = ""; vm.cDir = 1; idx++
        }
    }
}

private val CALL_COLS = listOf(
    "روز" to 110, "تاریخ" to 60, "مشتری" to 120, "آدرس" to 220,
    "مبلغ" to 110, "ثابت" to 100, "موبایل" to 110, "پرسنل معرفی‌شده" to 130,
    "نوع کار" to 90, "توضیحات" to 260, "تاریخ" to 100
)

private fun callText(c: Cand, i: Int): String = when (i) {
    0 -> monthLabel(c.o); 1 -> c.o.day; 2 -> c.o.customer; 3 -> c.o.address
    4 -> money(c.o.amount); 5 -> c.o.landline; 6 -> c.o.mobile; 7 -> c.o.staff
    8 -> c.o.job; 9 -> c.o.notes.replace("\\n", " | "); 10 -> c.o.followDate
    else -> ""
}

private fun callDate(c: Cand, i: Int): Int? = when (i) {
    0, 1 -> Jal.base(c.o.month, c.o.day)?.key
    10 -> Jal.parse(c.o.followDate)?.key
    else -> null
}
