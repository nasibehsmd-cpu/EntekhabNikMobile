package ir.entekhabnik.mobile.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ir.entekhabnik.mobile.*

@Composable
fun DetailScreen(vm: AppViewModel, id: Long, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val orders by vm.orders.collectAsState()
    val o = orders.firstOrNull { it.id == id }
    if (o == null) { LaunchedEffect(Unit) { onBack() }; return }
    // توضیحات و پیگیری بعدی با هر تغییر خودکار ذخیره می‌شوند؛ نیازی به دکمه نیست
    var text by remember(id) { mutableStateOf(o.notes) }
    var next by remember(id) { mutableStateOf(o.nextDate) }
    var code by remember(id) { mutableStateOf(o.code) }
    var tmT by remember(id) { mutableStateOf(o.time) }
    var acc by remember(id) { mutableStateOf(if (o.account == 0L) "" else o.account.toString()) }
    var rcv by remember(id) { mutableStateOf(o.received) }
    var confirmDel by remember { mutableStateOf(false) }
    var reg by remember { mutableStateOf(false) }
    var cancelAsk by remember { mutableStateOf(false) }
    val number = callNumber(o)

    LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { TextButton(onClick = onBack) { Text("→ بازگشت") } }
        item { Text(o.customer, style = MaterialTheme.typography.titleLarge) }
        item {
            Column {
                KV("بخش", if (o.registered) "ثبت‌شده" else "سفارش‌ها")
                KV("تاریخ نظافت", (Jal.base(o.month, o.day)?.let { Jal.weekday(it) + " " } ?: "") + "${o.day} ${monthLabel(o)}")
                KV("آدرس", o.address)
                KV("مبلغ", if (o.amount > 0) money(o.amount) + " ریال" else "")
                KV("موبایل", o.mobile); KV("ثابت", o.landline)
                KV("پرسنل معرفی‌شده", o.staff); KV("نوع کار", o.job)
                KV("تاریخ", o.followDate)
                if (number.isEmpty()) Text("⚠️ شمارهٔ ناقص است؛ برای تماس شماره را اصلاح کن.", color = MaterialTheme.colorScheme.error)
            }
        }
        if (o.registered) item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CField(value = code, onValueChange = { code = it; vm.update(id) { x -> x.copy(code = it) } }, label = { Text("کد پیگیری (لازم نیست پر شود)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = tmT, onValueChange = { tmT = it; vm.update(id) { x -> x.copy(time = it) } }, label = { Text("تایم (مثلاً صبح۹)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = acc, onValueChange = { acc = it; vm.update(id) { x -> x.copy(account = num(it)) } }, label = { Text("حساب (ریال)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = rcv, onValueChange = { rcv = it; vm.update(id) { x -> x.copy(received = it) } }, label = { Text("دریافت شد") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }
        item {
            CField(
                value = text,
                onValueChange = { text = it; vm.setNotes(id, it) },
                label = { Text("توضیحات (مشتری چه گفت؟) — خودکار ذخیره می‌شود و تاریخ امروز می‌نشیند") },
                modifier = Modifier.fillMaxWidth()
            )
        }
        item { Dropdown("وضعیت", o.status, STATUSES, { vm.setStatus(id, it) }) }
        item {
            CField(
                value = next,
                onValueChange = {
                    next = it
                    if (it.isBlank()) vm.setNext(id, "") else Jal.parse(it)?.let { d -> vm.setNext(id, d.toString()) }
                },
                label = { Text("پیگیری بعدی (مثلاً 1405/09/20)") }, singleLine = true, modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Button(
                onClick = {
                    val n = number.ifEmpty { normPhone(o.mobile).ifEmpty { fixDigits(o.landline) } }
                    if (n.isEmpty()) toast(ctx, "شماره‌ای ثبت نشده")
                    else ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$n")))
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("📞 تماس") }
        }
        item {
            if (!o.registered) Button(onClick = { reg = true }, modifier = Modifier.fillMaxWidth()) { Text("✅ ثبت سفارش (انتقال به ثبت‌شده‌ها)") }
            else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { cancelAsk = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("❌ لغو سفارش (کنسلی)", color = MaterialTheme.colorScheme.error)
                }
                OutlinedButton(onClick = { vm.unregister(o) }, modifier = Modifier.fillMaxWidth()) { Text("برگرداندن به سفارش‌ها (بدون کنسلی)") }
            }
        }
        item {
            OutlinedButton(onClick = { confirmDel = true }, modifier = Modifier.fillMaxWidth()) { Text("🗑 حذف", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (reg) RegisterDialog(o, parseDay(text)?.toString() ?: "", { reg = false }, time = parseTime(text)) { g -> vm.register(o, g); reg = false }
    if (cancelAsk) {
        // اگر همین مشتری از قبل در «سفارش‌ها» ردیفی دارد، خود کاربر تصمیم می‌گیرد؛ هیچ ردیفی خودکار حذف نمی‌شود
        val twin = orders.firstOrNull { !it.registered && it.id != o.id && sameCustomer(it, o) }
        AlertDialog(
            onDismissRequest = { cancelAsk = false },
            title = { Text("سفارش «${o.customer}» لغو شود؟") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("همین ردیف از ثبت‌شده‌ها خارج می‌شود (ردیف جدید ساخته نمی‌شود) و در سفارش‌ها در ستون «روز» می‌نویسد «${monthName(o.month)} کنسل».")
                    if (twin != null) Text(
                        "⚠️ این مشتری در سفارش‌ها از قبل یک ردیف دارد (${monthLabel(twin)}، روز ${twin.day}). اگر آن ردیف قدیمی حذف نشود، مشتری در سفارش‌ها دو ردیف خواهد داشت.",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { vm.cancelOrder(o); cancelAsk = false; onBack() }) {
                        Text(if (twin != null) "لغو و نگه داشتن هر دو ردیف" else "بله، لغو شود")
                    }
                    if (twin != null) TextButton(onClick = { vm.cancelOrder(o, twin.id); cancelAsk = false; onBack() }) { Text("لغو و حذف ردیف قدیمی") }
                }
            },
            dismissButton = { TextButton(onClick = { cancelAsk = false }) { Text("انصراف") } }
        )
    }
    if (confirmDel) AlertDialog(
        onDismissRequest = { confirmDel = false },
        title = { Text("«${o.customer}» حذف شود؟") },
        text = { Text("این کار قابل بازگشت نیست.") },
        confirmButton = { TextButton(onClick = { vm.delete(o); confirmDel = false }) { Text("بله، حذف شود") } },
        dismissButton = { TextButton(onClick = { confirmDel = false }) { Text("انصراف") } }
    )
}
