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
import androidx.compose.ui.unit.dp
import ir.entekhabnik.mobile.*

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
    var month by remember { mutableStateOf("") }
    var staff by remember { mutableStateOf("") }
    var q by remember { mutableStateOf("") }
    val months = monthsOf(orders)
    val staffs = orders.map { it.staff }.filter { it.isNotBlank() }.distinct()
    val list = orders.filter { o ->
        (month.isEmpty() || o.month == month) && (staff.isEmpty() || o.staff == staff) &&
            (q.isBlank() || listOf(o.customer, o.address, o.mobile, o.landline, o.job, o.notes).any { it.contains(q.trim()) })
    }
    val hs = rememberScrollState()
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!registered) {
            Button(
                onClick = {
                    val t = clip.getText()?.text.orEmpty()
                    if (t.isBlank()) toast(ctx, "اول در اکسل خانه‌ها را Copy کن")
                    else vm.importPaste(t) { a, d, s -> toast(ctx, "$a سفارش اضافه شد، $d تکراری، $s ردیف رد شد") }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("📋 چسباندن از اکسل") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Dropdown("همهٔ ماه‌ها", month, listOf("") + months, { month = it }, Modifier.weight(1f))
            Dropdown("همهٔ پرسنل", staff, listOf("") + staffs, { staff = it }, Modifier.weight(1f))
        }
        OutlinedTextField(value = q, onValueChange = { q = it }, label = { Text("جست‌وجو") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (orders.isEmpty()) {
            Text(if (registered) "هنوز سفارشی ثبت نشده. وقتی مشتری سفارش بدهد اینجا دیده می‌شود." else "هنوز چیزی نیست. جدول اکسل را Copy کن و دکمهٔ بالا را بزن.")
        }
        Box(Modifier.weight(1f).fillMaxWidth().horizontalScroll(hs)) {
            Column(Modifier.fillMaxHeight()) {
                HeaderRow(ORDER_COLS)
                LazyColumn(Modifier.weight(1f)) {
                    items(list, key = { it.id }) { o ->
                        Column {
                            Row(Modifier.clickable { onOpen(o.id) }) {
                                Cell(o.month, 110); Cell(o.day, 60); Cell(o.customer, 120); Cell(o.address, 220)
                                Cell(money(o.amount), 110); Cell(o.landline, 100); Cell(o.mobile, 110)
                                Cell(o.staff, 130); Cell(o.job, 90); Cell(o.notes, 260); Cell(o.followDate, 100)
                            }
                            Divider()
                        }
                    }
                }
            }
        }
        Text("${list.size} مورد | جمع مبلغ: ${money(list.sumOf { it.amount })} ریال")
    }
}
