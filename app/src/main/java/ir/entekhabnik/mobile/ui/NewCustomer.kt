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

/** ثبت مشتری جدید در «سفارش‌ها» (همان ستون‌های جدول سفارش‌ها) */
@Composable
fun NewCustomerDialog(existing: List<Order>, onDismiss: () -> Unit, onOk: (Order) -> Unit) {
    val ctx = LocalContext.current
    val today = Jal.today()
    var name by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var mobile by remember { mutableStateOf("") }
    var landline by remember { mutableStateOf("") }
    var job by remember { mutableStateOf("") }
    var staff by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var monthText by remember { mutableStateOf("${MONTHS[today.m - 1]} ${today.y}") }
    var dayText by remember { mutableStateOf(today.d.toString()) }
    var notes by remember { mutableStateOf("") }
    val nm = normPhone(mobile)
    val dup = nm.isNotEmpty() && existing.any { normPhone(it.mobile) == nm }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ثبت مشتری جدید") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CField(value = name, onValueChange = { name = it }, label = { Text("مشتری (نام)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = address, onValueChange = { address = it }, label = { Text("آدرس") }, modifier = Modifier.fillMaxWidth())
                CField(value = mobile, onValueChange = { mobile = it }, label = { Text("موبایل") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (dup) Text("ℹ️ این شماره از قبل در برنامه هست؛ باز هم ثبت می‌شود (چیزی حذف نمی‌شود).", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                CField(value = landline, onValueChange = { landline = it }, label = { Text("ثابت") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = job, onValueChange = { job = it }, label = { Text("نوع کار") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = staff, onValueChange = { staff = it }, label = { Text("پرسنل معرفی‌شده") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = amount, onValueChange = { amount = it }, label = { Text("مبلغ (ریال) — اختیاری") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = monthText, onValueChange = { monthText = it }, label = { Text("روز (ماه و سال، مثل آذر 1405)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = dayText, onValueChange = { dayText = it }, label = { Text("تاریخ (شمارهٔ روز)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = notes, onValueChange = { notes = it }, label = { Text("توضیحات — اختیاری") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val b = Jal.base(monthText, dayText)
                val am = parseAmount(amount)
                if (name.isBlank()) toast(ctx, "نام مشتری را بنویس")
                else if (b == null) toast(ctx, "ماه و سال را مثل «آذر 1405» و روز را عدد بنویس")
                else if (b.d < 1 || b.d > Jal.monthLen(b.y, b.m)) toast(ctx, "شمارهٔ روز برای این ماه درست نیست")
                else if (am == null) toast(ctx, "مبلغ باید عدد باشد")
                else onOk(
                    Order(
                        month = "${MONTHS[b.m - 1]} ${b.y}", day = b.d.toString(), customer = name.trim(), address = address.trim(),
                        amount = am, landline = normPhone(landline), mobile = nm, staff = staff.trim(), job = job.trim(),
                        notes = notes.trim(), followDate = today.toString()
                    )
                )
            }) { Text("ثبت") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("انصراف") } }
    )
}
