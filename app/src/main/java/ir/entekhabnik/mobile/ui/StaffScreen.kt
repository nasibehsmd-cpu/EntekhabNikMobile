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
fun StaffScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val staff by vm.staffMembers.collectAsState()
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("مدیریت پرسنل", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(name, { name = it }, label = { Text("نام و نام خانوادگی") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(phone, { phone = fixDigits(it).filter { c -> c.isDigit() }.take(11) }, label = { Text("شماره تماس؛ مثال 09383287903") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Button(onClick = {
            val n = name.trim(); val p = normPhone(phone)
            if (n.isBlank()) toast(ctx, "نام پرسنل را وارد کن")
            else if (!p.matches(Regex("^09\\d{9}$"))) toast(ctx, "شماره موبایل معتبر نیست")
            else { vm.saveStaff(n, p, editing); name = ""; phone = ""; editing = null; toast(ctx, "پرسنل ذخیره شد") }
        }, modifier = Modifier.fillMaxWidth()) { Text(if (editing == null) "➕ افزودن پرسنل" else "ذخیره تغییرات") }
        Divider()
        if (staff.isEmpty()) Text("هنوز پرسنلی ثبت نشده است.")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(staff, key = { it.name }) { member ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(member.name, style = MaterialTheme.typography.titleMedium)
                        Text(member.phone)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { name = member.name; phone = member.phone; editing = member.name }) { Text("ویرایش") }
                            TextButton(onClick = { deleteTarget = member.name }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
        Text("پیامک سفارش‌های فردا برای پرسنل معرفی‌شده، با فعال بودن ارسال خودکار در صفحهٔ یادآور ارسال می‌شود.", style = MaterialTheme.typography.bodySmall)
    }
    deleteTarget?.let { target ->
        AlertDialog(onDismissRequest = { deleteTarget = null }, title = { Text("حذف پرسنل؟") },
            text = { Text("$target از فهرست پرسنل حذف شود؟") },
            confirmButton = { TextButton(onClick = { vm.deleteStaff(target); deleteTarget = null; if (editing == target) { name = ""; phone = ""; editing = null } }) { Text("حذف") } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("انصراف") } })
    }
}
