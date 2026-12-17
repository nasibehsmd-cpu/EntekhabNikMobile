package ir.entekhabnik.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ir.entekhabnik.mobile.*

@Composable
fun InboxScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val outbox by vm.outbox.collectAsState()
    val tasks by vm.tasks.collectAsState()
    val commands by vm.commands.collectAsState()
    val cfg = remember { AssistantCfg(ctx) }
    var on by remember { mutableStateOf(cfg.enabled) }
    var trial by remember { mutableStateOf(cfg.trial) }
    var phone by remember { mutableStateOf(cfg.manager) }
    var pin by remember { mutableStateOf(cfg.pin) }
    var confirm by remember { mutableStateOf(false) }
    val waiting = outbox.filter { it.status == "APPROVAL" }
    val queue = outbox.filter { it.status != "APPROVAL" && it.status != "CANCELLED" }.take(30)

    LazyColumn(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("تنظیم دستیار پیامکی", style = MaterialTheme.typography.titleMedium)
                    CField(value = phone, onValueChange = { phone = it }, label = { Text("شمارهٔ همکار مجاز") }, singleLine = true)
                    CField(value = pin, onValueChange = { pin = it }, label = { Text("رمز ابتدای پیام (اختیاری)") }, singleLine = true)
                    Tick("دستیار پیامکی روشن", on) {
                        if (it && !validMobile(phone)) toast(ctx, "اول شمارهٔ معتبر را وارد کنید")
                        else { cfg.manager = phone; cfg.pin = pin; cfg.enabled = it; on = it }
                    }
                    Tick("حالت آزمایشی (فقط تشخیص، بدون اجرا)", trial) { cfg.trial = it; trial = it }
                    Button(onClick = { cfg.manager = phone; cfg.pin = pin; toast(ctx, "ذخیره شد") }) { Text("ذخیره") }
                    Text("آدرس Worker و توکن را در صفحهٔ 🤖 ← «تنظیم اتصال» وارد کنید.")
                }
            }
        }
        if (waiting.isNotEmpty()) {
            item { Text("منتظر تأیید: ${waiting.size} پیام", style = MaterialTheme.typography.titleMedium) }
            items(waiting, key = { "w${it.id}" }) { s ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text("${s.name} — ${s.phone}"); Text(s.text); Text(smsStatus(s.status))
                        TextButton(onClick = { vm.reject(listOf(s.id)) }) { Text("حذف از فهرست") }
                    }
                }
            }
            item { Button(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) { Text("تأیید و ارسال همه") } }
        }
        item { Text("درخواست‌های تماس", style = MaterialTheme.typography.titleMedium) }
        items(tasks.filter { it.status != "DONE" }, key = { "t${it.id}" }) { t ->
            var result by remember { mutableStateOf("") }
            var message by remember { mutableStateOf("") }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text((if (t.urgent) "🔴 فوری — " else "") + "${t.customer} ${t.phone}" + if (t.status == "FOLLOWUP") " (نیازمند پیگیری)" else "")
                    Text(t.note)
                    Button(onClick = { vm.callStarted(t); placeCall(ctx, t.phone, null) }) { Text("📞 تماس") }
                    CField(value = result, onValueChange = { result = it }, label = { Text("نتیجه (مثلاً: فردا صبح ۹ راه پله، نام پرسنل)") })
                    Row {
                        TextButton(onClick = { if (result.isBlank()) toast(ctx, "نتیجه را بنویسید") else vm.callResult(t, result, true) }) { Text("ثبت نتیجه") }
                        TextButton(onClick = { vm.callResult(t, "پاسخ نداد", false) }) { Text("پاسخ نداد") }
                        TextButton(onClick = { vm.orderFromCall(t, result) { message = it } }) { Text("ثبت سفارش") }
                    }
                    if (message.isNotEmpty()) Text(message)
                }
            }
        }
        item { Text("وضعیت پیامک‌ها", style = MaterialTheme.typography.titleMedium) }
        items(queue, key = { "q${it.id}" }) { s ->
            Column {
                Text("${smsStatus(s.status)} — ${s.name} (${s.phone})")
                if (s.status == "FAILED" || s.status == "UNKNOWN") TextButton(onClick = { vm.retrySms(s.id) }) { Text("ارسال دوباره (ممکن است تکراری برسد)") }
            }
        }
        item { Text("دستورهای همکار", style = MaterialTheme.typography.titleMedium) }
        items(commands, key = { "c${it.id}" }) { m ->
            Column {
                Text("${m.text}\n${m.result.ifEmpty { "در صف" }}")
                if (m.status == "HELD") TextButton(onClick = { vm.runHeld(m) }) { Text("الان اجرا شود") }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("ارسال ${waiting.size} پیامک؟") },
        text = { Text("گیرندگان و متن‌ها را بررسی کرده‌اید؟ هزینهٔ پیامک با سیم‌کارت است.") },
        confirmButton = { TextButton(onClick = { vm.approve(waiting.map { it.id }); confirm = false }) { Text("تأیید") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("انصراف") } }
    )
}
