package ir.entekhabnik.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.entekhabnik.mobile.*

/** ثبت یک ردیف تازه برای آدرس جدید در «ثبت‌شده‌ها» (بدون نیاز به سفارش قبلی) */
@Composable
fun NewRegisteredDialog(onDismiss: () -> Unit, defaultDate: String = Jal.today().toString(), onOk: (Order) -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    var addr by remember { mutableStateOf("") }
    var mobile by remember { mutableStateOf("") }
    var landline by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(defaultDate) }
    var time by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var account by remember { mutableStateOf("") }
    var staff by remember { mutableStateOf("") }
    var job by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ثبت ردیف جدید (آدرس جدید)") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CField(value = name, onValueChange = { name = it }, label = { Text("نام مشتری") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = addr, onValueChange = { addr = it }, label = { Text("آدرس") }, modifier = Modifier.fillMaxWidth())
                CField(value = date, onValueChange = { date = it }, label = { Text("تاریخ نظافت (مثلاً 1405/09/20)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Jal.parse(date)?.let { Text("روز: ${Jal.weekday(it)}", fontSize = 14.sp, color = MaterialTheme.colorScheme.primary) }
                CField(value = time, onValueChange = { time = it }, label = { Text("تایم (مثلاً صبح۹)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = amount, onValueChange = { amount = it }, label = { Text("مبلغ (ریال)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = account, onValueChange = { account = it }, label = { Text("حساب (ریال) — خالی = ۲۵٪ مبلغ") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = staff, onValueChange = { staff = it }, label = { Text("پرسنل معرفی‌شده") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = job, onValueChange = { job = it }, label = { Text("نوع کار") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = mobile, onValueChange = { mobile = it }, label = { Text("موبایل مشتری") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = landline, onValueChange = { landline = it }, label = { Text("ثابت") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = code, onValueChange = { code = it }, label = { Text("کد پیگیری — اختیاری") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = notes, onValueChange = { notes = it }, label = { Text("توضیحات — اختیاری") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val d = Jal.parse(date)
                val am = parseAmount(amount)
                val ac = parseAmount(account)
                if (name.isBlank()) toast(ctx, "نام مشتری را بنویس")
                else if (d == null) toast(ctx, "تاریخ را درست بنویس (مثلاً 1405/09/20)")
                else if (am == null) toast(ctx, "مبلغ باید عدد باشد")
                else if (ac == null) toast(ctx, "حساب باید عدد باشد")
                else onOk(
                    Order(
                        month = "${MONTHS[d.m - 1]} ${d.y}", day = d.d.toString(), customer = name.trim(), address = addr.trim(),
                        amount = am, landline = normPhone(landline), mobile = normPhone(mobile), staff = staff.trim(), job = job.trim(),
                        notes = notes.trim(), followDate = Jal.today().toString(), time = time.trim(), code = code.trim(),
                        account = if (ac == 0L && am > 0) am / 4 else ac, registered = true
                    )
                )
            }) { Text("ثبت") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("انصراف") } }
    )
}
