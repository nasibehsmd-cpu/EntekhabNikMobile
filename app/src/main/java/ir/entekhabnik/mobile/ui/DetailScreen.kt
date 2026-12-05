package ir.entekhabnik.mobile.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
    var note by remember { mutableStateOf("") }
    var status by remember(o.status) { mutableStateOf(o.status) }
    var next by remember { mutableStateOf("") }
    var confirmDel by remember { mutableStateOf(false) }
    var reg by remember { mutableStateOf(false) }
    val number = callNumber(o)

    LazyColumn(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { TextButton(onClick = onBack) { Text("→ بازگشت") } }
        item { Text(o.customer, style = MaterialTheme.typography.headlineSmall) }
        item {
            Column {
                KV("بخش", if (o.registered) "ثبت‌شده" else "سفارش‌ها")
                KV("تاریخ نظافت", "${o.day} ${o.month}")
                KV("آدرس", o.address)
                KV("مبلغ", if (o.amount > 0) money(o.amount) + " ریال" else "")
                KV("موبایل", o.mobile); KV("ثابت", o.landline)
                KV("پرسنل معرفی‌شده", o.staff); KV("نوع کار", o.job)
                KV("توضیحات", o.notes); KV("تاریخ", o.followDate)
                KV("پیگیری بعدی", o.nextDate); KV("وضعیت", o.status)
                if (number.isEmpty()) Text("⚠️ شمارهٔ ناقص است؛ برای تماس شماره را اصلاح کن.", color = MaterialTheme.colorScheme.error)
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("افزودن به توضیحات (مشتری چه گفت؟)")
                    OutlinedTextField(value = note, onValueChange = { note = it }, modifier = Modifier.fillMaxWidth())
                    Dropdown("وضعیت", status, STATUSES, { status = it })
                    OutlinedTextField(value = next, onValueChange = { next = it }, label = { Text("پیگیری بعدی (مثلاً 1405/09/20) — اختیاری") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(
                        onClick = {
                            if (note.isBlank()) { toast(ctx, "بنویس مشتری چه گفت"); return@Button }
                            val nx = if (next.isBlank()) null else Jal.parse(next)?.toString()
                            if (next.isNotBlank() && nx == null) { toast(ctx, "تاریخ پیگیری درست نیست"); return@Button }
                            vm.addNote(o, note.trim(), status, nx)
                            note = ""; next = ""
                            toast(ctx, "ثبت شد — تاریخ: ${Jal.today()}")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("ثبت (تاریخ امروز خودکار)") }
                }
            }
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
            else OutlinedButton(onClick = { vm.unregister(o) }, modifier = Modifier.fillMaxWidth()) { Text("برگرداندن به سفارش‌ها") }
        }
        item {
            OutlinedButton(onClick = { confirmDel = true }, modifier = Modifier.fillMaxWidth()) { Text("🗑 حذف", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (reg) RegisterDialog(o, "", { reg = false }) { d, a, s, j, n -> vm.register(o, d, a, s, j, n); reg = false }
    if (confirmDel) AlertDialog(
        onDismissRequest = { confirmDel = false },
        title = { Text("«${o.customer}» حذف شود؟") },
        text = { Text("این کار قابل بازگشت نیست.") },
        confirmButton = { TextButton(onClick = { vm.delete(o); confirmDel = false }) { Text("بله، حذف شود") } },
        dismissButton = { TextButton(onClick = { confirmDel = false }) { Text("انصراف") } }
    )
}
