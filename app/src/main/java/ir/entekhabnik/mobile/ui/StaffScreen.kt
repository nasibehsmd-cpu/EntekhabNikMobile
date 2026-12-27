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
import androidx.compose.ui.unit.sp
import ir.entekhabnik.mobile.*
import kotlinx.coroutines.launch

@Composable
fun Tick(label: String, value: Boolean, set: (Boolean) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Checkbox(checked = value, onCheckedChange = set); Text(label)
}

@Composable
fun StaffScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val staff by vm.staffMembers.collectAsState()
    var fullName by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var active by remember { mutableStateOf(true) }
    var remind by remember { mutableStateOf(false) }
    var acct by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<String?>(null) }
    // پیام حساب پرسنل در همان روز
    var aTime by remember { mutableStateOf(AcctMsg.time(ctx)) }
    var aTpl by remember { mutableStateOf(AcctMsg.template(ctx)) }
    var aWork by remember { mutableStateOf(AcctMsg.workOnly(ctx)) }
    var preview by remember { mutableStateOf("") }
    fun reset() { fullName = ""; phone = ""; code = ""; active = true; remind = false; acct = false; editing = null }

    LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("مدیریت پرسنل", style = MaterialTheme.typography.titleLarge)
                    CField(value = fullName, onValueChange = { fullName = it }, label = { Text("نام و نام خانوادگی") }, singleLine = true)
                    CField(value = phone, onValueChange = { phone = fixDigits(it).filter { c -> c.isDigit() }.take(11) }, label = { Text("موبایل") }, singleLine = true)
                    CField(value = code, onValueChange = { code = it }, label = { Text("کد پیگیری (مثلاً Nk_8570)؛ در ثبت‌شده‌ها خودکار می‌آید") }, singleLine = true)
                    Tick("فعال", active) { active = it }
                    Tick("پیام یادآوری یک روز قبل (همهٔ کارهای فردا در یک پیام)", remind) { remind = it }
                    Tick("پیام حساب همان روز", acct) { acct = it }
                    Button(onClick = {
                        val name = fullName.trim().replace(Regex("\\s+"), " ")
                        val parts = name.split(" ")
                        if (name.isEmpty()) toast(ctx, "نام را وارد کنید")
                        else if (phone.isNotEmpty() && !validMobile(phone)) toast(ctx, "شمارهٔ موبایل معتبر نیست")
                        else if (name != editing && staff.any { it.name == name }) toast(ctx, "این نام از قبل ثبت شده")
                        else { vm.saveStaff(Staff(name, normPhone(phone), parts.dropLast(1).joinToString(" "), parts.last(), active, remind, acct, code.trim()), editing); reset() }
                    }, modifier = Modifier.fillMaxWidth()) { Text(if (editing == null) "➕ افزودن" else "ذخیرهٔ تغییرات") }
                    if (editing != null) TextButton(onClick = { reset() }) { Text("انصراف") }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("📨 پیام حساب پرسنل (همان روز)", style = MaterialTheme.typography.titleMedium)
                    Text("فقط برای پرسنلی ارسال می‌شود که در کارتشان تیک «پیام حساب» دارند. متن را خودتان بنویسید و جای مبلغ بنویسید [مبلغ] (یا فقط [])؛ [وضعیت] (بدهکار/طلبکار) و [نام] هم کار می‌کنند.", fontSize = 12.sp)
                    CField(value = aTime, onValueChange = { aTime = it }, label = { Text("ساعت ارسال (مثلاً 18:00)") }, singleLine = true)
                    CField(value = aTpl, onValueChange = { aTpl = it }, label = { Text("متن پیام (خالی = ارسال نمی‌شود)") }, singleLine = false, modifier = Modifier.fillMaxWidth())
                    Tick("فقط روزهایی که آن پرسنل کار ثبت‌شده دارد", aWork) { aWork = it }
                    Row {
                        TextButton(onClick = {
                            val p = fixDigits(aTime).trim().split(":")
                            if (p.size == 2 && p[0].toIntOrNull() in 0..23 && p[1].toIntOrNull() in 0..59) {
                                AcctMsg.save(ctx, "%02d:%02d".format(p[0].toInt(), p[1].toInt()), aTpl, aWork); toast(ctx, "ذخیره شد")
                            } else toast(ctx, "ساعت درست نیست")
                        }) { Text("ذخیره") }
                        TextButton(onClick = {
                            val s = staff.firstOrNull { it.acctMsg } ?: staff.firstOrNull()
                            if (s == null) toast(ctx, "پرسنلی نیست") else scope.launch {
                                val b = AcctMsg.balanceFor(ctx, s)
                                preview = if (aTpl.isBlank()) "متن پیام خالی است." else if (b == null) "برای ${s.name} حسابی در 💰 نیست." else "نمونه برای ${s.name}:\n" + AcctMsg.render(aTpl, s, b)
                            }
                        }) { Text("👁 نمونه") }
                        TextButton(onClick = {
                            AcctMsg.save(ctx, aTime, aTpl, aWork)
                            scope.launch { val n = AcctMsg.queue(ctx, manual = true); toast(ctx, if (n > 0) "$n پیام در صف ارسال گذاشته شد" else "پیامی ساخته نشد (تیک «پیام حساب»، شماره، متن و حساب پرسنل را ببین)") }
                        }) { Text("ارسال همین حالا") }
                    }
                    if (preview.isNotEmpty()) Text(preview, fontSize = 13.sp)
                }
            }
        }
        items(staff, key = { it.name }) { s ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp)) {
                    Text(s.name + if (s.active) "" else " (غیرفعال)", style = MaterialTheme.typography.titleMedium)
                    Text((s.phone.ifEmpty { "⚠️ بدون شماره" }) + if (s.trackCode.isNotBlank()) "   |   کد: ${s.trackCode}" else "")
                    Tick("یادآوری روز قبل (همهٔ کارها در یک پیام)", s.remind) { vm.saveStaff(s.copy(remind = it)) }
                    Tick("پیام حساب همان روز", s.acctMsg) { vm.saveStaff(s.copy(acctMsg = it)) }
                    Row {
                        TextButton(onClick = {
                            editing = s.name; fullName = s.name; phone = s.phone; code = s.trackCode
                            active = s.active; remind = s.remind; acct = s.acctMsg
                        }) { Text("ویرایش") }
                        TextButton(onClick = { deleteTarget = s.name }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }
    deleteTarget?.let { n ->
        AlertDialog(onDismissRequest = { deleteTarget = null }, title = { Text("«$n» حذف شود؟") },
            text = { Text("برای حفظ سابقه بهتر است به‌جای حذف، «غیرفعال» شود. با ↩ بالای صفحه می‌توانی برگردانی.") },
            confirmButton = { TextButton(onClick = { vm.deleteStaff(n); deleteTarget = null }) { Text("حذف") } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("انصراف") } })
    }
}
