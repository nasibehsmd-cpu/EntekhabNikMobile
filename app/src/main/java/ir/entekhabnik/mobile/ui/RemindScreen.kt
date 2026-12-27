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
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ir.entekhabnik.mobile.*

@Composable
fun RemindScreen(vm: AppViewModel) {
    val replies by vm.replies.collectAsState()
    var tab by vm::remindTab
    val pending = replies.count { !it.handled }
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("پیام‌ها") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("ثبت‌شده‌ها") })
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("پاسخ‌ها ($pending)") })
        }
        when (tab) {
            0 -> SendTab(vm)
            1 -> RegSendTab(vm)
            else -> RepliesTab(vm)
        }
    }
}

private val SMS_COLS = listOf(
    "روز" to 110, "تاریخ" to 60, "مشتری" to 120, "آدرس" to 220, "مبلغ" to 110,
    "ثابت" to 100, "موبایل" to 110, "پرسنل معرفی‌شده" to 130, "نوع کار" to 90
)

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
    val all = remember(orders, ver, set.lateMonths, set.ordersOnly) { candidates(orders, set) }
    val rows0 = remember(all, f.month, f.job, f.win, set.ordersOnly) { applyFilter(all, f, set.ordersOnly) }
    val smsText: (Cand, Int) -> String = { c, i ->
        when (i) {
            0 -> monthLabel(c.o); 1 -> c.o.day; 2 -> c.o.customer; 3 -> c.o.address
            4 -> money(c.o.amount); 5 -> c.o.landline; 6 -> c.o.mobile; 7 -> c.o.staff
            8 -> c.o.job
            else -> ""
        }
    }
    val smsDate: (Cand, Int) -> Int? = { c, i ->
        when (i) {
            0, 1 -> Jal.base(c.o.month, c.o.day)?.key
            else -> null
        }
    }
    val rows = applyColTools(rows0, f, smsText, smsDate)
    val selCount = rows.count { sel[it.o.id] == true }
    val months = monthsOf(orders)
    val jobs = orders.map { it.job }.filter { it.isNotBlank() }.distinct()

    val selKey = "${f.month}|${f.job}|${f.win}"
    LaunchedEffect(selKey) {
        if (vm.smsKey != selKey) { vm.smsKey = selKey; sel.clear() }
    }
    LaunchedEffect(Unit) { while (true) { vm.refreshSched(); delay(5000) } }
    var sDate by remember { mutableStateOf("") }
    var sTime by remember { mutableStateOf("") }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.SEND_SMS] == true) confirm = true else toast(ctx, "اجازهٔ ارسال پیامک داده نشد")
    }

    LazyColumn(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Tick("فقط آنچه در «سفارش‌ها» ثبت شده (همه، نه بیشتر)", set.ordersOnly) { set.ordersOnly = it; set.save() } }
        if (vm.schedCount > 0) item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("⏰ ${vm.schedCount} پیام باقی‌مانده برای ارسال در ${Jal.fromMillis(vm.schedAt)} ساعت ${Jal.timeStr(vm.schedAt)}")
                    OutlinedButton(onClick = { vm.cancelSched(); toast(ctx, "زمان‌بندی لغو شد") }) { Text("لغو زمان‌بندی") }
                }
            }
        }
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
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = set.useCustom, onCheckedChange = { set.useCustom = it })
                        Text("✍️ پیام دلخواه خودم را بفرست (به‌جای پیام‌های خودکار)")
                    }
                    if (set.useCustom) {
                        CField(
                            value = set.customMsg, onValueChange = { set.customMsg = it; set.save() },
                            label = { Text("متن پیام — {نام} و {کار} جای نام مشتری و نوع کار می‌نشینند") }, modifier = Modifier.fillMaxWidth()
                        )
                        Text("${set.customMsg.length} نویسه — حدود ${(set.customMsg.length + 69) / 70} پیامک (هر ۷۰ نویسهٔ فارسی یک پیامک است)", fontSize = 12.sp)
                    }
                }
            }
        }
        item { FilterBar(f, months, jobs, full = false) }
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
                OutlinedButton(onClick = { sel.clear(); rows.forEach { if (smsNumber(it.o).isNotEmpty()) sel[it.o.id] = true } }, modifier = Modifier.weight(1f)) { Text("انتخاب همه") }
                OutlinedButton(onClick = { sel.clear() }, modifier = Modifier.weight(1f)) { Text("هیچ‌کدام") }
            }
        }
        item { Text("انتخاب‌شده: $selCount از ${rows.size} (⭐ اولویت‌بندی سفارش‌ها، ⚠️ شمارهٔ موبایل ناقص)") }
        item {
            Box(Modifier.horizontalScroll(hs)) {
                if (f.showFilters) FilterHeader(
                    SMS_COLS, lead = 48,
                    options = { i -> rows0.map { smsText(it, i) }.distinct().sorted().take(300) },
                    active = f.colFilters, sortCol = f.sortCol, sortAsc = f.sortAsc,
                    onSort = { i, asc ->
                        if (asc == null) { f.sortCol = -1 } else { f.sortCol = i; f.sortAsc = asc }
                    },
                    onPick = { i, v ->
                        if (v == null) { f.colFilters.remove(i) } else { f.colFilters[i] = v }
                    },
                    disabled = emptySet()
                ) else HeaderRow(listOf("" to 48) + SMS_COLS)
            }
        }
        items(rows, key = { it.o.id }) { c ->
            val p = smsNumber(c.o)
            Row(Modifier.horizontalScroll(hs), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(48.dp)) {
                    Checkbox(checked = sel[c.o.id] == true, enabled = p.isNotEmpty(), onCheckedChange = { if (it) sel[c.o.id] = true else sel.remove(c.o.id) })
                }
                Cell(monthLabel(c.o), 110); Cell(c.o.day, 60); Cell(c.o.customer, 120); Cell(c.o.address, 220)
                Cell(money(c.o.amount), 110); Cell(c.o.landline, 100); Cell(c.o.mobile.ifBlank { "⚠️ ناقص" }, 110)
                Cell(c.o.staff, 130); Cell(c.o.job, 90)
                TextButton(
                    onClick = {
                        if (p.isEmpty()) toast(ctx, "شمارهٔ موبایل ناقص است")
                        else ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$p")).putExtra("sms_body", set.out(c.o, c.late)))
                    },
                    modifier = Modifier.width(48.dp)
                ) { Text("✉️") }
            }
        }
        item {
            Button(
                onClick = { if (selCount == 0) toast(ctx, "اول مشتری‌ها را تیک بزن") else if (set.useCustom && set.customMsg.isBlank()) toast(ctx, "متن پیام دلخواه را بنویس") else perm.launch(arrayOf(Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS)) },
                modifier = Modifier.fillMaxWidth()
            ) { Text("ارسال خودکار یکی‌یکی برای انتخاب‌شده‌ها") }
        }
    }
    val firstMsg = rows.firstOrNull { sel[it.o.id] == true }?.let { set.out(it.o, it.late) } ?: ""
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("ارسال خودکار $selCount پیامک؟") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (firstMsg.isNotEmpty()) Text("نمونهٔ پیام:\n$firstMsg", style = MaterialTheme.typography.bodySmall)
                Text("اگر تاریخ و ساعت را خالی بگذاری همین الان شروع می‌شود (برنامه باید باز بماند). اگر پر کنی، در همان زمان ارسال می‌شود، حتی اگر برنامه بسته باشد؛ ممکن است به‌خاطر باتری چند دقیقه تأخیر داشته باشد.")
                CField(value = sDate, onValueChange = { sDate = it }, label = { Text("تاریخ ارسال (شمسی، مثلاً 1405/09/20)") }, singleLine = true)
                Jal.parse(sDate)?.let { Text("روز: ${Jal.weekday(it)}", fontSize = 14.sp, color = MaterialTheme.colorScheme.primary) }
                CField(value = sTime, onValueChange = { sTime = it }, label = { Text("ساعت ارسال (مثلاً 10:30)") }, singleLine = true)
                CField(value = delayText, onValueChange = { delayText = it }, label = { Text("فاصلهٔ بین پیام‌ها (ثانیه)") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val d = if (sDate.isBlank()) null else Jal.parse(sDate)
                val t = normTime(sTime)
                if (sDate.isNotBlank() && d == null) { toast(ctx, "تاریخ ارسال را درست وارد کن"); return@TextButton }
                if (t == null) { toast(ctx, "ساعت ارسال را درست وارد کن (مثلاً 10:30)"); return@TextButton }
                set.delaySec = (delayText.toIntOrNull() ?: 30).coerceAtLeast(5); set.save()
                val items = rows.filter { sel[it.o.id] == true && smsNumber(it.o).isNotEmpty() }
                    .map { SendItem(it.o.id, it.o.customer, smsNumber(it.o), set.out(it.o, it.late)) }
                if (sDate.isBlank() && sTime.isBlank()) {
                    confirm = false
                    vm.startSend(items)
                } else {
                    val parts = (t.ifEmpty { "09:00" }).split(":")
                    val at = Jal.toMillisAt(d ?: Jal.today(), parts[0].toInt(), parts[1].toInt())
                    if (at <= System.currentTimeMillis()) { toast(ctx, "این زمان گذشته است"); return@TextButton }
                    vm.scheduleSend(items, at)
                    confirm = false
                    toast(ctx, "${items.size} پیام برای ${Jal.fromMillis(at)} ساعت ${Jal.timeStr(at)} زمان‌بندی شد")
                }
            }) { Text("تأیید") }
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
        if (list.isEmpty()) item { Text("پاسخ جدیدی نیست. وقتی مشتری به پیامک جواب بدهد، پاسخ او اینجا نمایش داده می‌شود.") }
        items(list, key = { it.id }) { r ->
            val mine = orders.filter { normPhone(it.mobile) == r.phone }
            val o = mine.filter { !it.registered }.maxByOrNull { it.id } ?: mine.maxByOrNull { it.id }
            val d = remember(r.id) { parseDay(r.text) }
            val tm = remember(r.id) { parseTime(r.text) }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(o?.customer ?: r.phone, style = MaterialTheme.typography.titleMedium)
                    Text(r.text)
                    if (d != null) Text("روز پیشنهادی: ${Jal.weekday(d)} $d" + if (tm.isNotEmpty()) " — $tm" else "")
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Button(onClick = { if (o != null) reg = r to o }) { Text("✅ ثبت سفارش") }
                        TextButton(onClick = { vm.handleReply(r) }) { Text("نادیده") }
                    }
                }
            }
        }
    }
    reg?.let { p ->
        RegisterDialog(p.second, parseDay(p.first.text)?.toString() ?: "", { reg = null }, time = parseTime(p.first.text)) { g ->
            vm.register(p.second, g.copy(note = g.note.ifBlank { p.first.text }))
            vm.handleReply(p.first)
            reg = null
        }
    }
}

/** پیام فقط برای سفارش‌های «ثبت‌شده»؛ ارسال خودکار یک روز قبل از نظافت + ارسال دستی */
@Composable
fun RegSendTab(vm: AppViewModel) {
    val ctx = LocalContext.current
    val orders by vm.orders.collectAsState()
    val set = vm.set
    val hs = rememberScrollState()
    val sel = vm.regSel
    var digest by remember { mutableStateOf<List<Digest>?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var timeText by remember { mutableStateOf(set.dayTime) }
    val today = Jal.today()
    val tomorrow = Jal.addDays(today, 1)
    LaunchedEffect(Unit) { while (true) { set.sentVer++; delay(10000) } }
    val sentSet = remember(set.sentVer) { set.daySentSet() }
    val regOrders = orders.filter { it.registered }
    val months = monthsOf(regOrders)
    val rows = regOrders
        .mapNotNull { o -> Jal.base(o.month, o.day)?.let { d -> Pair(o, d) } }
        .filter { p -> if (vm.regMonth.isEmpty()) p.second.key >= today.key else p.first.month == vm.regMonth }
        .sortedWith(compareBy<Pair<Order, JDate>>({ it.second.key }, { timeKey(it.first.time) }))
    val permAuto = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.setDayBefore(true) else toast(ctx, "اجازهٔ ارسال پیامک داده نشد")
    }
    val permNow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) confirm = true else toast(ctx, "اجازهٔ ارسال پیامک داده نشد")
    }
    val chosen = rows.filter { sel[it.first.id] == true && smsNumber(it.first).isNotEmpty() }

    LazyColumn(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (vm.sendLog.isNotEmpty() || vm.sendRunning) item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (vm.sendRunning) "در حال ارسال ${vm.sendIdx + 1} از ${vm.sendTotal} — برنامه را باز نگه دار" else "ارسال: ${vm.sendIdx} از ${vm.sendTotal}")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (vm.sendRunning) OutlinedButton(onClick = { vm.stopSend() }) { Text("توقف") }
                        else if (vm.sendIdx < vm.sendTotal) OutlinedButton(onClick = { vm.resumeSend() }) { Text("ادامه") }
                    }
                    vm.sendLog.takeLast(6).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = set.dayOn,
                            onCheckedChange = { on -> if (on) permAuto.launch(Manifest.permission.SEND_SMS) else vm.setDayBefore(false) }
                        )
                        Text("ارسال خودکار یک روز قبل از نظافت به مشتری و پرسنل معرفی‌شده (فقط ثبت‌شده‌ها)")
                    }
                    Text("هر روز بعد از ساعت زیر، برای سفارش‌های ثبت‌شدهٔ فردا به مشتری و پرسنل معرفی‌شده پیام جداگانه فرستاده می‌شود؛ هر مقصد برای هر سفارش یک بار. حتی اگر برنامه بسته باشد کار می‌کند ولی ممکن است چند دقیقه تأخیر داشته باشد.", fontSize = 12.sp)
                    CField(
                        value = timeText,
                        onValueChange = {
                            timeText = it
                            val n = normTime(it)
                            if (!n.isNullOrEmpty()) { set.dayTime = n; set.save() }
                        },
                        label = { Text("ساعت ارسال هر روز (مثلاً 10:00)") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    CField(
                        value = set.dayTpl, onValueChange = { set.dayTpl = it; set.save() },
                        label = { Text("متن پیام (قابل ویرایش) — {نوع کار} و {تایم} و {نام} جایگزین می‌شوند") }, modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(onClick = { set.dayTpl = DEF_DAY; set.save() }) { Text("بازگردانی متن اصلی") }
                    rows.firstOrNull()?.let { Text("نمونه:\n${dayMsg(set.dayTpl, it.first)}", style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        item { Dropdown("ثبت‌شده‌های امروز به بعد", vm.regMonth, listOf("") + months, { vm.regMonth = it; sel.clear() }) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { sel.clear(); rows.forEach { if (smsNumber(it.first).isNotEmpty()) sel[it.first.id] = true } }, modifier = Modifier.weight(1f)) { Text("انتخاب همه") }
                OutlinedButton(onClick = { sel.clear() }, modifier = Modifier.weight(1f)) { Text("هیچ‌کدام") }
            }
        }
        item { Text("انتخاب‌شده: ${chosen.size} از ${rows.size} (✓ یعنی پیام این روز قبلاً رفته؛ ⚠️ شمارهٔ موبایل ناقص)", fontSize = 12.sp) }
        item { Box(Modifier.horizontalScroll(hs)) { HeaderRow(listOf("" to 48) + SMS_COLS + listOf("وضعیت" to 55)) } }
        items(rows, key = { it.first.id }) { p ->
            val o = p.first
            val d = p.second
            val n = smsNumber(o)
            Row(Modifier.horizontalScroll(hs), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(48.dp)) {
                    Checkbox(checked = sel[o.id] == true, enabled = n.isNotEmpty(), onCheckedChange = { if (it) sel[o.id] = true else sel.remove(o.id) })
                }
                Cell(o.month, 110); Cell(o.day, 60); Cell(o.customer, 120); Cell(o.address, 220)
                Cell(money(o.amount), 110); Cell(o.landline, 100); Cell(o.mobile.ifBlank { "⚠️ ناقص" }, 110)
                Cell(o.staff, 130); Cell(o.job, 90)
                Text(if ("${o.id}|${d.key}" in sentSet) "✓" else "", modifier = Modifier.width(36.dp))
            }
        }
        item {
            Button(
                onClick = { if (chosen.isEmpty()) toast(ctx, "اول سفارش‌ها را تیک بزن") else permNow.launch(Manifest.permission.SEND_SMS) },
                modifier = Modifier.fillMaxWidth()
            ) { Text("ارسال پیام الان برای انتخاب‌شده‌ها") }
        }
        item {
            val c2 = LocalContext.current
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = {
                    val g = StaffDigest.build(vm.orders.value, vm.staffMembers.value, tomorrow, remindOnly = false)
                    if (g.isEmpty()) toast(c2, "برای فردا پرسنلی با شمارهٔ معتبر و کار ثبت‌شده پیدا نشد") else digest = g
                }, modifier = Modifier.fillMaxWidth()) { Text("👷 ارسال همهٔ کارهای فردا به پرسنل (یک پیام برای هر نفر)") }
                digest?.let { g ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp)) {
                            Text("برای هر نفر یک پیام شامل همهٔ کارهای فردایش:", style = MaterialTheme.typography.titleSmall)
                            g.forEach { d -> Text("• ${d.staff.name} — ${d.orders.size} کار") }
                            Row {
                                TextButton(onClick = { vm.sendStaffDigest(g); toast(c2, "${g.size} پیام در صف ارسال گذاشته شد"); digest = null }) { Text("ارسال") }
                                TextButton(onClick = { digest = null }) { Text("انصراف") }
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirm) {
        val notTomorrow = chosen.count { it.second.key != tomorrow.key }
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("ارسال ${chosen.size} پیام؟") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    chosen.firstOrNull()?.let { Text("نمونهٔ پیام:\n${dayMsg(set.dayTpl, it.first)}", style = MaterialTheme.typography.bodySmall) }
                    if (notTomorrow > 0) Text("⚠️ $notTomorrow مورد نظافتشان فردا نیست، ولی متن پیام می‌گوید «فردا». اگر لازم است متن را ویرایش کن.", color = MaterialTheme.colorScheme.error)
                    Text("پیام‌ها یکی‌یکی فرستاده می‌شوند و برنامه باید باز بماند.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.startSend(chosen.map { SendItem(it.first.id, it.first.customer, smsNumber(it.first), dayMsg(set.dayTpl, it.first), "${it.first.id}|${it.second.key}") })
                    confirm = false
                }) { Text("تأیید و ارسال") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("انصراف") } }
        )
    }
}
