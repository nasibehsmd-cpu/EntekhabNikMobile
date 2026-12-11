package ir.entekhabnik.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ir.entekhabnik.mobile.*

@Composable
fun NewOrderForCustomerDialog(customer: Order, onDismiss: () -> Unit, onSave: (Order) -> Unit) {
    val ctx = LocalContext.current
    val today = Jal.today()
    var name by remember(customer.id) { mutableStateOf(customer.customer) }
    var address by remember(customer.id) { mutableStateOf(customer.address) }
    var monthText by remember { mutableStateOf("${MONTHS[today.m - 1]} ${today.y}") }
    var dayText by remember { mutableStateOf(today.d.toString()) }
    var time by remember { mutableStateOf("") }
    var job by remember { mutableStateOf(customer.job) }
    var staff by remember { mutableStateOf(customer.staff) }
    var amount by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("باقی بماند") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ثبت سفارش جدید برای ${customer.customer}") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text("اطلاعات مشتری از پروندهٔ قبلی دریافت شده است.", style = MaterialTheme.typography.bodySmall)
                CField(value = name, onValueChange = { name = it }, label = { Text("نام مشتری") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = address, onValueChange = { address = it }, label = { Text("آدرس") }, modifier = Modifier.fillMaxWidth())
                CField(value = monthText, onValueChange = { monthText = it }, label = { Text("ماه و سال انجام کار (مثلاً آذر 1405)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = dayText, onValueChange = { dayText = it }, label = { Text("روز انجام کار") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = time, onValueChange = { time = it }, label = { Text("ساعت انجام کار") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = job, onValueChange = { job = it }, label = { Text("نوع کار یا خدمت") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = staff, onValueChange = { staff = it }, label = { Text("پرسنل معرفی‌شده") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = amount, onValueChange = { amount = it }, label = { Text("مبلغ (ریال)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CField(value = notes, onValueChange = { notes = it }, label = { Text("توضیحات سفارش") }, modifier = Modifier.fillMaxWidth())
                Dropdown("وضعیت سفارش", status, STATUSES, { status = it }, Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val date = Jal.base(monthText, dayText)
                val parsedAmount = parseAmount(amount)
                when {
                    name.isBlank() -> toast(ctx, "نام مشتری را وارد کن")
                    date == null || date.d < 1 || date.d > Jal.monthLen(date.y, date.m) ->
                        toast(ctx, "تاریخ را درست وارد کن؛ مثلاً آذر 1405 و روز 20")
                    parsedAmount == null -> toast(ctx, "مبلغ باید عدد باشد")
                    else -> onSave(
                        Order(
                            month = "${MONTHS[date.m - 1]} ${date.y}",
                            day = date.d.toString(),
                            customer = name.trim(),
                            address = address.trim(),
                            amount = parsedAmount,
                            landline = customer.landline,
                            mobile = customer.mobile,
                            staff = staff.trim(),
                            job = job.trim(),
                            notes = notes.trim(),
                            followDate = today.toString(),
                            status = status,
                            time = time.trim(),
                            registered = false
                        )
                    )
                }
            }) { Text("ذخیره سفارش") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("انصراف") } }
    )
}

@Composable
fun ExistingCustomerChooserDialog(customers: List<Order>, onDismiss: () -> Unit, onSelect: (Order) -> Unit) {
    var query by remember { mutableStateOf("") }
    val unique = customers
        .filter { it.customer.isNotBlank() }
        .distinctBy { listOf(normSearch(it.customer), normSearch(it.address), normPhone(it.mobile), fixDigits(it.landline)) }
        .filter { query.isBlank() || normSearch(it.customer + " " + it.address + " " + it.mobile).contains(normSearch(query)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("انتخاب مشتری برای سفارش جدید") },
        text = {
            Column(Modifier.heightIn(max = 480.dp)) {
                CField(value = query, onValueChange = { query = it }, label = { Text("جستجوی مشتری") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    unique.forEach { customer ->
                        Column(Modifier.fillMaxWidth().clickable { onSelect(customer) }.padding(vertical = 9.dp)) {
                            Text(customer.customer, style = MaterialTheme.typography.titleSmall)
                            Text(customer.address, style = MaterialTheme.typography.bodySmall)
                        }
                        Divider()
                    }
                    if (unique.isEmpty()) Text("مشتری‌ای پیدا نشد.")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("بستن") } }
    )
}
