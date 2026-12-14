package ir.entekhabnik.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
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
    var month by fl::month
    var staff by fl::staff
    var q by fl::q
    val months = orders.map { monthLabel(it) }.distinct()
        .sortedBy { lbl -> orders.firstOrNull { monthLabel(it) == lbl }?.let { Jal.base(it.month, "1")?.key } ?: 0 }
    val staffs = orders.map { it.staff }.filter { it.isNotBlank() }.distinct()
    val cols = if (registered) REG_COLS else ORDER_COLS
    var editing by remember { mutableStateOf<Pair<Long, Int>?>(null) }
    var showNew by remember { mutableStateOf(false) }
    var showNewCustomer by remember { mutableStateOf(false) }
    var selectedCustomer by remember { mutableStateOf<Order?>(null) }
    var customerAction by remember { mutableStateOf<Order?>(null) }
    // ترتیب: ۱) ماه/پرسنل ۲) جست‌وجو در همهٔ ستون‌ها ۳) فیلتر ستون‌ها ۴) مرتب‌سازی؛ هر مرحله مستقل از بقیه است
    val filtered = orders.filter { o ->
        (month.isEmpty() || monthLabel(o) == month) && (staff.isEmpty() || o.staff == staff) &&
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
            OutlinedButton(onClick = { confirmWipeRegistered = true }, modifier = Modifier.fillMaxWidth()) { Text("🗑 پاک کردن همهٔ ثبت‌شده‌ها", color = MaterialTheme.colorScheme.error) }
            OutlinedButton(onClick = { showNew = true }, modifier = Modifier.fillMaxWidth()) { Text("➕ ثبت ردیف جدید (آدرس جدید)") }
            Button(
                onClick = {
                    val t = clip.getText()?.text.orEmpty()
                    if (t.isBlank()) toast(ctx, "اول در اکسل خانه‌ها را Copy کن") else pending = t
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("📋 چسباندن از اکسل (ثبت‌شده‌ها)") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
        OutlinedButton(onClick = { fl.showFilters = !fl.showFilters }, modifier = Modifier.fillMaxWidth()) {
            Text(if (fl.showFilters) "🔼 پنهان کردن فیلترها" else "🔽 نمایش فیلترها")
        }
        if (fl.showFilters) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Dropdown("همهٔ ماه‌ها", month, listOf("") + months, { month = it }, Modifier.weight(1f))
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
                    items(list, key = { it.id }) { o ->
                        Column {
                            Row {
                                Text(
                                    if (registered && o.staffSmsSent) "☑️🗑" else if (registered) "🗑" else "📂",
                                    modifier = Modifier.width(40.dp).clickable {
                                        if (registered) { vm.unregister(o); toast(ctx, "سفارش به «سفارش‌ها» برگشت") } else onOpen(o.id)
                                    }.padding(vertical = 5.dp),
                                    textAlign = TextAlign.Center, fontSize = 14.sp
                                )
                                cols.forEachIndexed { i, c ->
                                    Cell(cellText(o, registered, i), c.second, onClick = {
                                        if (!registered && i == 2) customerAction = o
                                        else if (fieldOf(registered, i) == F.WEEKDAY) toast(ctx, "روز هفته از روی تاریخ خودکار حساب می‌شود؛ ستون «تاریخ» را ویرایش کن")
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
    if (confirmWipeRegistered) AlertDialog(
        onDismissRequest = { confirmWipeRegistered = false },
        title = { Text("همهٔ ثبت‌شده‌ها پاک شوند؟") },
        text = { Text("تمام سفارش‌های این صفحه برای همیشه حذف می‌شوند و به بخش سفارش‌ها برنمی‌گردند. این کار قابل بازگشت نیست؛ ابتدا پشتیبان بگیر.") },
        confirmButton = { TextButton(onClick = { vm.clearRegistered(); confirmWipeRegistered = false }) { Text("بله، همه پاک شوند", color = MaterialTheme.colorScheme.error) } },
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

    if (showNew) NewRegisteredDialog({ showNew = false }) { o -> vm.addRegistered(o); showNew = false; toast(ctx, "ردیف جدید ثبت شد") }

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
