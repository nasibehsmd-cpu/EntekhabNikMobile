package ir.entekhabnik.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ir.entekhabnik.mobile.*

@Composable
fun Tick(label: String, value: Boolean, set: (Boolean) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Checkbox(checked = value, onCheckedChange = set); Text(label)
}

@Composable
fun StaffScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val staff by vm.staffMembers.collectAsState()
    var first by remember { mutableStateOf("") }
    var last by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var active by remember { mutableStateOf(true) }
    var remind by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<String?>(null) }
    fun reset() { first = ""; last = ""; phone = ""; active = true; remind = false; editing = null }

    LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("مدیریت پرسنل", style = MaterialTheme.typography.titleLarge)
                CField(value = first, onValueChange = { first = it }, label = { Text("نام") }, singleLine = true)
                CField(value = last, onValueChange = { last = it }, label = { Text("نام خانوادگی") }, singleLine = true)
                CField(value = phone, onValueChange = { phone = fixDigits(it).filter { c -> c.isDigit() }.take(11) }, label = { Text("موبایل") }, singleLine = true)
                Tick("فعال", active) { active = it }
                Tick("دریافت پیامک یادآوری یک روز قبل", remind) { remind = it }
                Button(onClick = {
                    val name = "${first.trim()} ${last.trim()}".trim()
                    if (name.isEmpty()) toast(ctx, "نام را وارد کنید")
                    else if (phone.isNotEmpty() && !validMobile(phone)) toast(ctx, "شمارهٔ موبایل معتبر نیست")
                    else if (name != editing && staff.any { it.name == name }) toast(ctx, "این نام از قبل ثبت شده")
                    else { vm.saveStaff(Staff(name, normPhone(phone), first.trim(), last.trim(), active, remind), editing); reset() }
                }, modifier = Modifier.fillMaxWidth()) { Text(if (editing == null) "➕ افزودن" else "ذخیرهٔ تغییرات") }
                if (editing != null) TextButton(onClick = { reset() }) { Text("انصراف") }
            }
        }
        items(staff, key = { it.name }) { s ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp)) {
                    Text(s.name + if (s.active) "" else " (غیرفعال)", style = MaterialTheme.typography.titleMedium)
                    Text(s.phone.ifEmpty { "⚠️ بدون شماره" })
                    Tick("یادآوری روز قبل", s.remind) { vm.saveStaff(s.copy(remind = it)) }
                    Row {
                        TextButton(onClick = {
                            editing = s.name
                            // ردیف‌های قدیمی نام و نام خانوادگی جدا ندارند
                            first = s.firstName.ifEmpty { if (s.lastName.isEmpty()) s.name.substringBefore(' ') else "" }
                            last = s.lastName.ifEmpty { s.name.substringAfter(' ', "") }
                            phone = s.phone; active = s.active; remind = s.remind
                        }) { Text("ویرایش") }
                        TextButton(onClick = { deleteTarget = s.name }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }
    deleteTarget?.let { n ->
        AlertDialog(onDismissRequest = { deleteTarget = null }, title = { Text("«$n» حذف شود؟") },
            text = { Text("برای حفظ سابقه بهتر است به‌جای حذف، «غیرفعال» شود.") },
            confirmButton = { TextButton(onClick = { vm.deleteStaff(n); deleteTarget = null }) { Text("حذف") } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("انصراف") } })
    }
}
