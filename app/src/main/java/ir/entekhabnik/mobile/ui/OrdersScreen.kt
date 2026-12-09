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
    var month by fl::month
    var staff by fl::staff
    var q by fl::q
    val months = orders.map { monthLabel(it) }.distinct()
        .sortedBy { lbl -> orders.firstOrNull { monthLabel(it) == lbl }?.let { Jal.base(it.month, "1")?.key } ?: 0 }
    val staffs = orders.map { it.staff }.filter { it.isNotBlank() }.distinct()
    val list = orders.filter { o ->
        (month.isEmpty() || monthLabel(o) == month) && (staff.isEmpty() || o.staff == staff) &&
            (q.isBlank() || listOf(o.customer, o.address, o.mobile, o.landline, o.job, o.notes).any { it.contains(q.trim()) })
    }
    val cols = if (registered) REG_COLS else ORDER_COLS
    val hs = rememberScrollState()
    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!registered) {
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
        if (list.isNotEmpty()) OutlinedButton(onClick = { confirmDel = true }, modifier = Modifier.fillMaxWidth()) {
            Text("🗑 حذف ردیف‌های نمایش‌داده‌شده (${list.size})", fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Dropdown("همهٔ ماه‌ها", month, listOf("") + months, { month = it }, Modifier.weight(1f))
            Dropdown("همهٔ پرسنل", staff, listOf("") + staffs, { staff = it }, Modifier.weight(1f))
        }
        CField(value = q, onValueChange = { q = it }, label = { Text("جست‌وجو") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (orders.isEmpty()) {
            Text(if (registered) "هنوز سفارشی ثبت نشده. وقتی مشتری سفارش بدهد اینجا دیده می‌شود." else "هنوز چیزی نیست. جدول اکسل را Copy کن و دکمهٔ بالا را بزن.")
        }
        Box(Modifier.weight(1f).fillMaxWidth().horizontalScroll(hs)) {
            Column(Modifier.fillMaxHeight()) {
                HeaderRow(cols)
                LazyColumn(Modifier.weight(1f)) {
                    items(list, key = { it.id }) { o ->
                        Column {
                            Row(Modifier.clickable { onOpen(o.id) }) {
                                if (registered) {
                                    Cell(o.code, 90); Cell(Jal.base(o.month, o.day)?.let { Jal.weekday(it) } ?: "", 80); Cell(o.day, 60)
                                    Cell(o.customer, 120); Cell(o.address, 240); Cell(money(o.amount), 100); Cell(o.landline, 100)
                                    Cell(o.mobile, 110); Cell(o.staff, 130); Cell(o.job, 90); Cell(o.time, 80)
                                    Cell(o.notes, 240); Cell(money(o.account), 100); Cell(o.received, 90)
                                } else {
                                    Cell(monthLabel(o), 110); Cell(o.day, 60); Cell(o.customer, 120); Cell(o.address, 220)
                                    Cell(money(o.amount), 110); Cell(o.landline, 100); Cell(o.mobile, 110)
                                    Cell(o.staff, 130); Cell(o.job, 90); Cell(o.notes, 260); Cell(o.followDate, 100)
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
    if (confirmDel) AlertDialog(
        onDismissRequest = { confirmDel = false },
        title = { Text("${list.size} ردیف حذف شود؟") },
        text = { Text("فقط ردیف‌هایی که الان در جدول می‌بینی (با فیلتر فعلی) حذف می‌شوند. قابل بازگشت نیست؛ قبلش پشتیبان بگیر.") },
        confirmButton = { TextButton(onClick = { vm.deleteMany(list.map { it.id }); confirmDel = false }) { Text("بله، حذف شود") } },
        dismissButton = { TextButton(onClick = { confirmDel = false }) { Text("انصراف") } }
    )
}
