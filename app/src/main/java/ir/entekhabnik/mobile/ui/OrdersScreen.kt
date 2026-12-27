package ir.entekhabnik.mobile.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.entekhabnik.mobile.*

val REG_COLS = listOf(
    "کد پیگیری" to 90, "روز" to 80, "تاریخ" to 60, "مشتری" to 120, "آدرس" to 240, "مبلغ" to 100, "ثابت" to 100,
    "موبایل" to 110, "پرسنل معرفی‌شده" to 130, "نوع کار" to 90, "تایم" to 80, "توضیحات" to 240, "حساب" to 100, "دریافت شد" to 90
)

val ORDER_COLS = listOf(
    "روز" to 110, "تاریخ" to 60, "مشتری" to 120, "آدرس" to 220, "مبلغ (ریال)" to 110,
    "ثابت" to 100, "موبایل" to 110, "پرسنل معرفی‌شده" to 130, "نوع کار" to 90, "توضیحات" to 260, "تاریخ" to 100
)

/** رنگ ملایم هر ماه، مثل رنگ زمینهٔ برگه‌های ماهانهٔ اکسل */
val MONTH_TINTS = listOf(0xFFFFCCFF, 0xFFDDEBF7, 0xFFFFF2CC, 0xFFE2EFDA, 0xFFFCE4D6, 0xFFD9E1F2,
    0xFFEDEDED, 0xFFE4DFEC, 0xFFDAEEF3, 0xFFF2DCDB, 0xFFEBF1DE, 0xFFFDE9D9).map { Color(it) }

/** رنگ‌های اصلی شیت؛ صفر = رنگ خودکار ماه */
private val SHEET_COLORS = listOf(0xFFFFC7CE, 0xFFF8CBAD, 0xFFFFF2CC, 0xFFC6E0B4, 0xFFBDD7EE, 0xFFD9C3F0, 0xFFFFCCFF, 0xFFD9D9D9).map { it.toInt() }

@Composable
private fun SheetPalette(selected: Int, onPick: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.padding(3.dp).size(34.dp).border(if (selected == 0) 2.dp else 1.dp, if (selected == 0) Color.Black else Color.Gray).clickable { onPick(0) }, contentAlignment = Alignment.Center) { Text("خودکار", fontSize = 9.sp) }
        SHEET_COLORS.forEach { c ->
            Box(Modifier.padding(3.dp).size(34.dp).background(Color(c)).border(if (selected == c) 2.dp else 1.dp, if (selected == c) Color.Black else Color.Gray).clickable { onPick(c) })
        }
    }
}

@Composable
private fun GridCell(t: String, w: Int, onClick: (() -> Unit)?) {
    Box(
        Modifier.width(w.dp).height(32.dp).border(0.5.dp, Color(0xFFB0B0B0))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier).padding(horizontal = 5.dp),
        contentAlignment = Alignment.CenterStart
    ) { Text(t, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.Black) }
}

/** متن خانهٔ ستون i همان‌طور که در جدول دیده می‌شود (برای فیلتر ستون‌ها) */
fun cellText(o: Order, registered: Boolean, i: Int): String {
    val t = if (registered) {
        when (i) {
            0 -> o.code; 1 -> Jal.base(o.month, o.day)?.let { Jal.weekday(it) } ?: ""; 2 -> o.day; 3 -> o.customer; 4 -> o.address
            5 -> money(o.amount); 6 -> o.landline; 7 -> o.mobile; 8 -> o.staff; 9 -> o.job; 10 -> o.time; 11 -> o.notes
            12 -> money(o.account); else -> o.received
        }
    } else {
        when (i) {
            0 -> monthLabel(o); 1 -> o.day; 2 -> o.customer; 3 -> o.address; 4 -> money(o.amount); 5 -> o.landline; 6 -> o.mobile
            7 -> o.staff; 8 -> o.job; 9 -> o.notes; else -> o.followDate
        }
    }
    return t.replace("\n", " | ")
}

/** جدول مثل اکسل. registered=false: «سفارش‌ها»، registered=true: «ثبت‌شده‌ها» */
@Composable
fun OrdersScreen(vm: AppViewModel, registered: Boolean, onOpen: (Long) -> Unit) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val all by vm.orders.collectAsState()
    val orders = all.filter { it.registered == registered }
    val fl = vm.ordFlt[if (registered) 1 else 0]
    val tdy = Jal.today()
    var pending by remember { mutableStateOf<String?>(null) }
    var monthText by remember { mutableStateOf("${MONTHS[tdy.m - 1]} ${tdy.y}") }
    var confirmDel by remember { mutableStateOf(false) }
    var confirmWipeRegistered by remember { mutableStateOf(false) }
    var trash by remember { mutableStateOf<Order?>(null) }
    var month by fl::month
    var staff by fl::staff
    var q by fl::q
    val months = orders.map { monthLabel(it) }.distinct()
        .sortedBy { lbl -> orders.firstOrNull { monthLabel(it) == lbl }?.let { Jal.base(it.month, "1")?.key } ?: 0 }
    val staffs = orders.map { it.staff }.filter { it.isNotBlank() }.distinct()
    // «ثبت‌شده‌ها» صفحه‌به‌صفحه و ماهانه است (مثل برگه‌های اکسل). ماه انتخاب‌نشده = ماه جاری یا آخرین ماه؛ "*" = همه
    // ورود یک‌جای همهٔ برگه‌های ماهانه از فایل اکسل
    val wbScope = rememberCoroutineScope()
    var wb by remember { mutableStateOf<Triple<List<Order>, Int, Int>?>(null) }   // ردیف تازه، تکراری، برگه‌ها
    val wbPick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) wbScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }
                val parsed = withContext(Dispatchers.Default) { ExcelOrders.parse(bytes, Jal.today().y) }
                val (fresh, dup) = ExcelOrders.fresh(parsed.orders, orders)
                wb = Triple(fresh, dup, parsed.sheets)
            } catch (e: Exception) { toast(ctx, "خواندن فایل ناموفق: ${e.message ?: "فایل اکسل معتبر نیست"}") }
        }
    }
    // شیت‌های ساخته‌شده (حتی خالی) و رنگ هر شیت
    var sheets by remember { mutableStateOf(RegSheets.load(ctx)) }
    var newSheet by remember { mutableStateOf(false) }
    var colorSheet by remember { mutableStateOf(false) }
    val tabMonths = if (registered) (months + sheets.map { it.label }).distinct().sortedBy { l -> Jal.base(l, "1")?.key ?: 0 } else months
    fun sheetColor(label: String): Color =
        sheets.firstOrNull { it.label == label }?.color?.takeIf { it != 0 }?.let { Color(it) }
            ?: MONTH_TINTS[((Jal.base(label, "1")?.m ?: 1) - 1).coerceIn(0, 11)]
    val curLabel = "${MONTHS[tdy.m - 1]} ${tdy.y}"
    val selMonth = if (!registered) month else when (month) {
        "*" -> ""
        "" -> if (curLabel in tabMonths) curLabel else (tabMonths.lastOrNull() ?: "")
        else -> month
    }
    val cols = if (registered) REG_COLS else ORDER_COLS
    var editing by remember { mutableStateOf<Pair<Long, Int>?>(null) }
    var showNew by remember { mutableStateOf(false) }
    var showNewCustomer by remember { mutableStateOf(false) }
    var selectedCustomer by remember { mutableStateOf<Order?>(null) }
    var customerAction by remember { mutableStateOf<Order?>(null) }
    // ترتیب: ۱) ماه/پرسنل ۲) جست‌وجو در همهٔ ستون‌ها ۳) فیلتر ستون‌ها ۴) مرتب‌سازی؛ هر مرحله مستقل از بقیه است
    val filtered = orders.filter { o ->
        (selMonth.isEmpty() || monthLabel(o) == selMonth) && (staff.isEmpty() || o.staff == staff) &&
            matchesSearch(o, registered, cols.size, q) &&
            fl.cols.all { e -> cellText(o, registered, e.key) == e.value }
    }
    // «ثبت‌شده‌ها» به‌صورت پیش‌فرض بر اساس تاریخ پشت‌سرهم است (۱۹، ۲۰، ۲۱ …)؛ اگر کاربر ستونی را مرتب کند همان اعمال می‌شود
    val list = if (fl.sortCol >= 0) sortOrders(filtered, registered, fl.sortCol, fl.sortAsc) else if (registered) byDate(filtered) else filtered
    val hs = rememberScrollState()
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!registered) {
            Button(onClick = { showNewCustomer = true }, modifier = Modifier.fillMaxWidth()) { Text("➕ ثبت مشتری جدید") }
            Button(
                onClick = {
                    val t = clip.getText()?.text.orEmpty()
                    if (t.isBlank()) toast(ctx, "اول در اکسل خانه‌ها را Copy کن")
                    else vm.importPaste(t) { a, s -> toast(ctx, "$a سفارش اضافه شد (همهٔ ردیف‌ها، حتی مشابه‌ها)؛ $s ردیف عنوان یا خالی رد شد") }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("📋 چسباندن از اکسل") }
        }
        if (registered) {
            val tabs = tabMonths + "همه"
            val idx = if (selMonth.isEmpty()) tabs.lastIndex else tabs.indexOf(selMonth).coerceAtLeast(0)
            ScrollableTabRow(selectedTabIndex = idx.coerceIn(0, tabs.lastIndex), edgePadding = 0.dp) {
                tabs.forEachIndexed { i, t ->
                    Tab(
                        selected = i == idx, onClick = { month = if (t == "همه") "*" else t },
                        modifier = Modifier.background(if (t == "همه") Color(0xFFEEEEEE) else sheetColor(t).copy(alpha = if (i == idx) 1f else 0.55f)),
                        text = { Text(t, fontWeight = if (i == idx) FontWeight.Bold else FontWeight.Normal, color = Color.Black) }
                    )
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton(onClick = { showNew = true }) { Text("➕ ردیف جدید") }
                TextButton(onClick = { newSheet = true }) { Text("🗂 شیت جدید") }
                if (selMonth.isNotEmpty()) TextButton(onClick = { colorSheet = true }) { Text("🎨 رنگ شیت") }
                if (selMonth.isNotEmpty() && sheets.any { it.label == selMonth } && orders.none { monthLabel(it) == selMonth })
                    TextButton(onClick = { sheets = sheets.filter { it.label != selMonth }; RegSheets.save(ctx, sheets); month = "" }) { Text("🗑 حذف شیت خالی") }
                TextButton(onClick = { wbPick.launch(arrayOf("*/*")) }) { Text("📥 ورود همهٔ ماه‌ها (اکسل)") }
                TextButton(onClick = {
                    val t = clip.getText()?.text.orEmpty()
                    if (t.isBlank()) toast(ctx, "اول در اکسل خانه‌ها را Copy کن") else pending = t
                }) { Text("📋 چسباندن از اکسل") }
                TextButton(onClick = { clip.setText(AnnotatedString(regTsv(list, false))); toast(ctx, "${list.size} ردیف کپی شد؛ در اکسل Paste کن") }) { Text("📄 کپی") }
                TextButton(onClick = { clip.setText(AnnotatedString(regTsv(list, true))); toast(ctx, "${list.size} ردیف با عنوان ستون‌ها کپی شد") }) { Text("با عنوان") }
                TextButton(onClick = { fl.showFilters = !fl.showFilters }) { Text(if (fl.showFilters) "🔼 فیلتر" else "🔍 فیلتر") }
                TextButton(onClick = { if (selMonth.isEmpty()) toast(ctx, "اول زبانهٔ یک ماه را انتخاب کن؛ پاک‌کردن فقط برای همان ماه است") else confirmWipeRegistered = true }) { Text("🗑 پاک‌کردن این ماه", color = MaterialTheme.colorScheme.error) }
            }
        }
        if (!registered) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(
                onClick = { clip.setText(AnnotatedString((if (registered) regTsv(list, false) else ordersTsv(list, false)))); toast(ctx, "${list.size} ردیف کپی شد؛ در اکسل Paste کن") },
                modifier = Modifier.weight(1f)
            ) { Text("📄 کپی برای اکسل", fontSize = 13.sp) }
            OutlinedButton(
                onClick = { clip.setText(AnnotatedString((if (registered) regTsv(list, true) else ordersTsv(list, true)))); toast(ctx, "${list.size} ردیف با عنوان ستون‌ها کپی شد") },
                modifier = Modifier.weight(1f)
            ) { Text("با عنوان ستون‌ها", fontSize = 13.sp) }
        }
        if (!registered && list.isNotEmpty()) OutlinedButton(onClick = { confirmDel = true }, modifier = Modifier.fillMaxWidth()) {
            Text("🗑 حذف ردیف‌های نمایش‌داده‌شده (${list.size})", fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
        }
        if (!registered) OutlinedButton(onClick = { fl.showFilters = !fl.showFilters }, modifier = Modifier.fillMaxWidth()) {
            Text(if (fl.showFilters) "🔼 پنهان کردن فیلترها" else "🔽 نمایش فیلترها")
        }
        if (fl.showFilters) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!registered) Dropdown("همهٔ ماه‌ها", month, listOf("") + months, { month = it }, Modifier.weight(1f))
                Dropdown("همهٔ پرسنل", staff, listOf("") + staffs, { staff = it }, Modifier.weight(1f))
            }
            CField(value = q, onValueChange = { q = it }, label = { Text("جست‌وجو") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        if (orders.isEmpty()) {
            Text(if (registered) "هنوز سفارشی ثبت نشده. وقتی مشتری سفارش بدهد اینجا دیده می‌شود." else "هنوز چیزی نیست. جدول اکسل را Copy کن و دکمهٔ بالا را بزن.")
        }
        if (fl.cols.isNotEmpty()) TextButton(onClick = { fl.cols.clear() }) { Text("✕ پاک کردن فیلتر ستون‌ها (${fl.cols.size})") }
        Box(Modifier.weight(1f).fillMaxWidth().horizontalScroll(hs)) {
            Column(Modifier.fillMaxHeight()) {
                if (fl.showFilters) FilterHeader(
                    cols, lead = 40,
                    options = { i -> orders.map { cellText(it, registered, i) }.distinct().sorted().take(300) },
                    active = fl.cols,
                    sortCol = fl.sortCol, sortAsc = fl.sortAsc,
                    onSort = { i, asc ->
                        if (asc == null) { fl.sortCol = -1 } else { fl.sortCol = i; fl.sortAsc = asc }
                    },
                    onPick = { i, v ->
                        if (v == null) { fl.cols.remove(i) } else { fl.cols[i] = v }
                    }
                ) else HeaderRow(listOf("" to 40) + cols)
                LazyColumn(Modifier.weight(1f)) {
                    itemsIndexed(list, key = { _, o -> o.id }) { idx, o ->
                        if (registered) {
                            val tint = sheetColor(monthLabel(o))
                            // با عوض‌شدن روز، خط جداکنندهٔ پررنگ (گروه‌های روز در برگهٔ اکسل)
                            if (idx > 0 && list[idx - 1].day != o.day) Divider(thickness = 2.dp, color = Color(0xFF444444))
                            Row(Modifier.background(tint)) {
                                Box(
                                    Modifier.width(40.dp).height(32.dp).border(0.5.dp, Color(0xFFB0B0B0))
                                        .clickable { trash = o },
                                    contentAlignment = Alignment.Center
                                ) { Text(if (o.staffSmsSent) "☑️🗑" else "🗑", fontSize = 13.sp) }
                                cols.forEachIndexed { i, c ->
                                    GridCell(cellText(o, true, i), c.second) {
                                        when (fieldOf(true, i)) {
                                            F.WEEKDAY -> toast(ctx, "روز هفته از روی تاریخ خودکار حساب می‌شود؛ ستون «تاریخ» را ویرایش کن")
                                            // یک لمس: «دریافت شد» روشن/خاموش
                                            F.RECEIVED -> vm.update(o.id) { x -> x.copy(received = if (x.received.isBlank()) "دریافت شد" else "") }
                                            else -> editing = Pair(o.id, i)
                                        }
                                        Unit
                                    }
                                }
                            }
                        } else Column {
                            Row {
                                Text(
                                    "📂",
                                    modifier = Modifier.width(40.dp).clickable { onOpen(o.id) }.padding(vertical = 5.dp),
                                    textAlign = TextAlign.Center, fontSize = 14.sp
                                )
                                cols.forEachIndexed { i, c ->
                                    Cell(cellText(o, false, i), c.second, onClick = {
                                        if (i == 2) customerAction = o
                                        else editing = Pair(o.id, i)
                                    })
                                }
                            }
                            Divider()
                        }
                    }
                }
            }
        }
        Text("${list.size} مورد | جمع مبلغ: ${money(list.sumOf { it.amount })} ریال" + if (registered) " | جمع حساب: ${money(list.sumOf { it.account })} ریال" else "")
    }

    pending?.let { t ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("ماه و سال این جدول") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("در جدول ثبت‌شده‌ها ماه نیست؛ بنویس این ردیف‌ها مال کدام ماه‌اند.", fontSize = 13.sp)
                    CField(value = monthText, onValueChange = { monthText = it }, label = { Text("مثلاً آذر 1405") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (Jal.base(monthText, "1") == null) toast(ctx, "ماه و سال را مثل «آذر 1405» بنویس")
                    else {
                        vm.importRegistered(t, monthText.trim()) { a, s -> toast(ctx, "$a ردیف اضافه شد (همه، حتی مشابه‌ها)؛ $s ردیف عنوان یا خالی رد شد") }
                        pending = null
                    }
                }) { Text("افزودن") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("انصراف") } }
        )
    }
    wb?.let { (fresh, dup, sheets) ->
        val per = fresh.groupBy { it.month }.entries.joinToString("\n") { (m, l) -> "$m: ${l.size} ردیف" }
        AlertDialog(onDismissRequest = { wb = null }, title = { Text("ورود از فایل اکسل") },
            text = { Text("$sheets برگهٔ ماهانه خوانده شد.\n${fresh.size} ردیف تازه وارد می‌شود" + (if (dup > 0) " ($dup ردیف تکراری رد شد)" else "") + ".\n\n$per") },
            confirmButton = { TextButton(enabled = fresh.isNotEmpty(), onClick = { vm.addOrdersBulk(fresh); toast(ctx, "${fresh.size} ردیف وارد «ثبت‌شده‌ها» شد"); wb = null }) { Text("وارد شود") } },
            dismissButton = { TextButton(onClick = { wb = null }) { Text("انصراف") } })
    }
    trash?.let { o ->
        AlertDialog(onDismissRequest = { trash = null }, title = { Text("حذف از «ثبت‌شده‌ها»؟") },
            text = { Text("${o.customer} — روز ${o.day} ${o.month}\nپرسنل: ${o.staff.ifBlank { "—" }}\n\nردیف از «ثبت‌شده‌ها» به «سفارش‌ها» برمی‌گردد و پاک نمی‌شود. همین کار از حساب پرسنل هم حذف شود؟") },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = {
                        vm.unregisterWithLedger(o) { n ->
                            toast(ctx, if (n > 0) "از ثبت‌شده‌ها و حساب پرسنل حذف شد ($n ردیف)" else "از ثبت‌شده‌ها حذف شد؛ این کار در حساب پرسنل ردیفی نداشت (یا از اکسل وارد شده)")
                        }
                        trash = null
                    }) { Text("حذف ثبت‌شده و حساب پرسنل", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { vm.unregister(o); toast(ctx, "فقط از ثبت‌شده‌ها حذف شد؛ حساب پرسنل دست‌نخورده ماند"); trash = null }) { Text("فقط ثبت‌شده") }
                }
            },
            dismissButton = { TextButton(onClick = { trash = null }) { Text("انصراف") } })
    }
    if (confirmWipeRegistered) AlertDialog(
        onDismissRequest = { confirmWipeRegistered = false },
        title = { Text("ثبت‌شده‌های «$selMonth» پاک شوند؟") },
        text = { Text("فقط ${orders.count { monthLabel(it) == selMonth }} سفارشِ همین ماه حذف می‌شود و به سفارش‌ها برنمی‌گردد؛ ماه‌های دیگر دست‌نخورده می‌مانند. با ↩ بالای صفحه می‌توانی برگردانی.") },
        confirmButton = { TextButton(onClick = { val m = selMonth; vm.clearRegisteredMonth(m) { n -> toast(ctx, "$n سفارش از «$m» پاک شد") }; confirmWipeRegistered = false }) { Text("بله، فقط این ماه", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmWipeRegistered = false }) { Text("انصراف") } }
    )
    if (confirmDel) AlertDialog(
        onDismissRequest = { confirmDel = false },
        title = { Text("${list.size} ردیف حذف شود؟") },
        text = { Text("فقط ردیف‌هایی که الان در جدول می‌بینی (با فیلتر فعلی) حذف می‌شوند. قابل بازگشت نیست؛ قبلش پشتیبان بگیر.") },
        confirmButton = { TextButton(onClick = { vm.deleteMany(list.map { it.id }); confirmDel = false }) { Text("بله، حذف شود") } },
        dismissButton = { TextButton(onClick = { confirmDel = false }) { Text("انصراف") } }
    )

    editing?.let { e ->
        val eo = all.firstOrNull { it.id == e.first }
        if (eo == null) LaunchedEffect(e) { editing = null }
        else CellEditDialog(eo, registered, e.second, cols[e.second].first, { editing = null }) { newText ->
            vm.update(eo.id) { x -> applyCellEdit(x, registered, e.second, newText).first ?: x }
            editing = null
        }
    }

    if (newSheet) {
        var mName by remember { mutableStateOf(MONTHS[tdy.m % 12]) }
        var yr by remember { mutableStateOf((if (tdy.m == 12) tdy.y + 1 else tdy.y).toString()) }
        var col by remember { mutableStateOf(0) }
        AlertDialog(onDismissRequest = { newSheet = false }, title = { Text("شیت جدید") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Dropdown("ماه", mName, MONTHS, { mName = it })
                    CField(value = yr, onValueChange = { yr = it }, label = { Text("سال") }, singleLine = true)
                    Text("رنگ شیت:")
                    SheetPalette(col) { col = it }
                }
            },
            confirmButton = { TextButton(onClick = {
                val y = fixDigits(yr).trim().toIntOrNull()
                if (y == null || y !in 1300..1600) toast(ctx, "سال درست نیست")
                else {
                    val label = "$mName $y"
                    if (label !in tabMonths) { sheets = sheets + SheetInfo(label, col); RegSheets.save(ctx, sheets) }
                    else toast(ctx, "این شیت از قبل هست")
                    month = label; newSheet = false
                }
            }) { Text("ساخت") } },
            dismissButton = { TextButton(onClick = { newSheet = false }) { Text("انصراف") } })
    }
    if (colorSheet && selMonth.isNotEmpty()) AlertDialog(onDismissRequest = { colorSheet = false }, title = { Text("رنگ شیت «$selMonth»") },
        text = { SheetPalette(sheets.firstOrNull { it.label == selMonth }?.color ?: 0) { c ->
            sheets = sheets.filter { it.label != selMonth } + SheetInfo(selMonth, c); RegSheets.save(ctx, sheets); colorSheet = false
        } },
        confirmButton = { TextButton(onClick = { colorSheet = false }) { Text("بستن") } })
    // ردیف تازه به‌طور پیش‌فرض در تاریخ شیت انتخاب‌شده ثبت می‌شود
    val sheetDate = selMonth.split(" ").let { p ->
        val mi = MONTHS.indexOf(p.getOrNull(0) ?: "") + 1
        val y = p.getOrNull(1)?.toIntOrNull()
        if (selMonth.isNotEmpty() && mi > 0 && y != null && !(y == tdy.y && mi == tdy.m)) "%d/%02d/01".format(java.util.Locale.US, y, mi) else Jal.today().toString()
    }
    if (showNew) NewRegisteredDialog({ showNew = false }, sheetDate) { o -> vm.addRegistered(o); showNew = false; toast(ctx, "ردیف جدید ثبت شد") }

    if (showNewCustomer) NewCustomerDialog(all, { showNewCustomer = false }) { o ->
        vm.addCustomer(o); showNewCustomer = false; toast(ctx, "مشتری جدید در سفارش‌ها ثبت شد")
    }

    customerAction?.let { customer ->
        AlertDialog(
            onDismissRequest = { customerAction = null },
            title = { Text(customer.customer) },
            text = { Text("برای این مشتری چه کاری انجام می‌دهی؟") },
            confirmButton = {
                TextButton(onClick = { selectedCustomer = customer; customerAction = null }) { Text("ثبت سفارش جدید") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { editing = Pair(customer.id, 2); customerAction = null }) { Text("ویرایش نام") }
                    TextButton(onClick = { vm.delete(customer); customerAction = null }) { Text("🗑") }
                }
            }
        )
    }

    selectedCustomer?.let { customer ->
        NewOrderForCustomerDialog(
            customer = customer,
            onDismiss = { selectedCustomer = null },
            onSave = { order ->
                val lead = if (!customer.registered) customer else all.firstOrNull { !it.registered && sameCustomer(it, customer) }
                if (lead != null) vm.moveToRegistered(lead.id, order) else vm.addRegistered(order.copy(registered = true))
                selectedCustomer = null
                toast(ctx, "سفارش ${order.customer} ثبت شد و به «ثبت‌شده‌ها» رفت")
            }
        )
    }
}
