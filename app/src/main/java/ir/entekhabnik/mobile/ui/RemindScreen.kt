package ir.entekhabnik.mobile.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ir.entekhabnik.mobile.*

@Composable
fun RemindScreen(vm: AppViewModel) {
    val replies by vm.replies.collectAsState()
    var tab by vm::remindTab
    val pending = replies.count { !it.handled }
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("پیام‌ها") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("پاسخ‌ها ($pending)") })
        }
        if (tab == 0) SendTab(vm) else RepliesTab(vm)
    }
}

@Composable
fun SendTab(vm: AppViewModel) {
    val ctx = LocalContext.current
    val orders by vm.orders.collectAsState()
    val set = vm.set
    val f = vm.smsFlt
    val hs = rememberScrollState()
    val sel = vm.smsSel
    var showTpl by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var delayText by remember { mutableStateOf(set.delaySec.toString()) }
    val ver = set.ver
    val all = remember(orders, ver, set.lateMonths) { candidates(orders, set) }
    val rows = remember(all, f.month, f.day, f.until, f.win) { applyFilter(all, f) }
    val months = monthsOf(orders)
    val jobs = orders.map { it.job }.filter { it.isNotBlank() }.distinct()

    val selKey = "${f.month}|${f.day}|${f.until}|${f.cnt}|${f.win}|${rows.isNotEmpty()}"
    LaunchedEffect(selKey) {
        if (vm.smsKey != selKey) {
            vm.smsKey = selKey
            sel.clear()
            val n = f.cnt.toIntOrNull() ?: 0
            var k = 0
            rows.forEach { c -> if (k < n && smsNumber(c.o).isNotEmpty()) { sel[c.o.id] = true; k++ } }
        }
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.SEND_SMS] == true) confirm = true else toast(ctx, "اجازهٔ ارسال پیامک داده نشد")
    }

    LazyColumn(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (vm.sendLog.isNotEmpty() || vm.sendRunning) item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (vm.sendRunning) "در حال ارسال ${vm.sendIdx + 1} از ${vm.sendTotal} — برنامه را باز نگه دار" else "ارسال: ${vm.sendIdx} از ${vm.sendTotal}")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (vm.sendRunning) OutlinedButton(onClick = { vm.stopSend() }) { Text("توقف") }
                        else if (vm.sendIdx < vm.sendTotal) OutlinedButton(onClick = { vm.resumeSend() }) { Text("ادامه") }
                    }
                    vm.sendLog.takeLast(8).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("فاصلهٔ نظافت هر نوع کار (ماه)")
                    jobs.forEach { j ->
                        var t by remember(j, ver) { mutableStateOf(set.interval(j).toString()) }
                        CField(value = t, onValueChange = { t = it; it.toIntOrNull()?.let { v -> set.setInterval(j, v) } }, label = { Text(j) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    TextButton(onClick = { showTpl = !showTpl }) { Text(if (showTpl) "بستن متن پیام‌ها" else "ویرایش متن پیام‌ها") }
                    if (showTpl) {
                        Text("به‌جای {نام} و {کار}، نام مشتری و نوع کار گذاشته می‌شود.")
                        CField(value = set.tplA, onValueChange = { set.tplA = it; set.save() }, label = { Text("پیام یادآوری عادی") }, modifier = Modifier.fillMaxWidth())
                        CField(value = set.tplB, onValueChange = { set.tplB = it; set.save() }, label = { Text("پیام «مدت‌هاست خدمات نگرفته‌اید»") }, modifier = Modifier.fillMaxWidth())
                        CField(
                            value = set.lateMonths.toString(),
                            onValueChange = { it.toIntOrNull()?.let { v -> set.lateMonths = v.coerceAtLeast(1); set.save() } },
                            label = { Text("پیام دوم وقتی بیش از چند ماه از موعد گذشته") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
        item { FilterBar(f, months) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { sel.clear(); rows.forEach { if (smsNumber(it.o).isNotEmpty()) sel[it.o.id] = true } }, modifier = Modifier.weight(1f)) { Text("انتخاب همه") }
                OutlinedButton(onClick = { sel.clear() }, modifier = Modifier.weight(1f)) { Text("هیچ‌کدام") }
            }
        }
        item { Text("انتخاب‌شده: ${sel.size} از ${rows.size} (⭐ اولویت از روی توضیحات، ⚠️ شمارهٔ موبایل ناقص)") }
        item { Box(Modifier.horizontalScroll(hs)) { HeaderRow(listOf("" to 48, "⭐" to 40, "روز" to 110, "تاریخ" to 60, "مشتری" to 120, "موبایل" to 120, "نوع کار" to 90, "موعد" to 100, "پیام" to 80, "توضیحات" to 260, "" to 48)) } }
        items(rows, key = { it.o.id }) { c ->
            val p = smsNumber(c.o)
            Row(Modifier.horizontalScroll(hs), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(48.dp)) {
                    Checkbox(checked = sel[c.o.id] == true, enabled = p.isNotEmpty(), onCheckedChange = { if (it) sel[c.o.id] = true else sel.remove(c.o.id) })
                }
                Cell(if (c.prio) "⭐" else "", 40); Cell(c.o.month, 110); Cell(c.o.day, 60); Cell(c.o.customer, 120)
                Cell(if (p.isEmpty()) "⚠️ ناقص" else p, 120); Cell(c.o.job, 90); Cell(c.due.toString(), 100)
                Cell(if (c.late) "مدت‌هاست" else "یادآوری", 80); Cell(c.o.notes, 260)
                TextButton(
                    onClick = {
                        if (p.isEmpty()) toast(ctx, "شمارهٔ موبایل ناقص است")
                        else ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$p")).putExtra("sms_body", set.msg(c.o, c.late)))
                    },
                    modifier = Modifier.width(48.dp)
                ) { Text("✉️") }
            }
        }
        item {
            Button(
                onClick = { if (sel.isEmpty()) toast(ctx, "اول مشتری‌ها را تیک بزن") else perm.launch(arrayOf(Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS)) },
                modifier = Modifier.fillMaxWidth()
            ) { Text("ارسال خودکار یکی‌یکی برای انتخاب‌شده‌ها") }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("ارسال خودکار ${sel.size} پیامک؟") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("یک بار تأیید می‌کنی و پیام‌ها یکی‌یکی فرستاده می‌شوند. هر زمان بخواهی می‌توانی توقف کنی. برنامه باید باز بماند.")
                CField(value = delayText, onValueChange = { delayText = it }, label = { Text("فاصلهٔ بین پیام‌ها (ثانیه)") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                set.delaySec = (delayText.toIntOrNull() ?: 30).coerceAtLeast(5); set.save()
                val items = rows.filter { sel[it.o.id] == true && smsNumber(it.o).isNotEmpty() }
                    .map { SendItem(it.o.id, it.o.customer, smsNumber(it.o), set.msg(it.o, it.late)) }
                confirm = false
                vm.startSend(items)
            }) { Text("تأیید و شروع") }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("انصراف") } }
    )
}

@Composable
fun RepliesTab(vm: AppViewModel) {
    val orders by vm.orders.collectAsState()
    val replies by vm.replies.collectAsState()
    var reg by remember { mutableStateOf<Pair<Reply, Order>?>(null) }
    val list = replies.filter { !it.handled }
    LazyColumn(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (list.isEmpty()) item { Text("پاسخ جدیدی نیست. وقتی مشتری به پیامک جواب بدهد اینجا می‌آید.") }
        items(list, key = { it.id }) { r ->
            val o = orders.filter { normPhone(it.mobile) == r.phone }.maxByOrNull { it.id }
            val d = remember(r.id) { parseDay(r.text) }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(o?.customer ?: r.phone, style = MaterialTheme.typography.titleMedium)
                    Text(r.text)
                    if (d != null) Text("روز پیشنهادی: ${Jal.weekday(d)} $d")
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedButton(onClick = { if (o != null) vm.addNote(o, r.text); vm.handleReply(r) }) { Text("📝 توضیحات") }
                        Button(onClick = { if (o != null) reg = r to o }) { Text("✅ ثبت سفارش") }
                        TextButton(onClick = { vm.handleReply(r) }) { Text("نادیده") }
                    }
                }
            }
        }
    }
    reg?.let { p ->
        RegisterDialog(p.second, parseDay(p.first.text)?.toString() ?: "", { reg = null }, time = parseTime(p.first.text)) { d, a, s, j, n, t ->
            vm.register(p.second, d, a, s, j, n.ifBlank { p.first.text }, t)
            vm.handleReply(p.first)
            reg = null
        }
    }
}
