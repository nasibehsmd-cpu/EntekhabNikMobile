package ir.entekhabnik.mobile.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import ir.entekhabnik.mobile.AppViewModel
import ir.entekhabnik.mobile.DEFAULT_AREA

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(vm: AppViewModel = viewModel()) {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var detail by remember { mutableStateOf<Long?>(null) }
    var settings by remember { mutableStateOf(false) }
    var ai by remember { mutableStateOf(false) }
    var inbox by remember { mutableStateOf(false) }
    var showAccounts by remember { mutableStateOf(false) }
    val view = LocalView.current
    // برای ثبت خودکار پاسخ مشتری‌ها در «توضیحات» لازم است
    val smsPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    LaunchedEffect(Unit) {
        val need = mutableListOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS)
        if (android.os.Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = need.filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) smsPerm.launch(missing.toTypedArray())
    }
    SideEffect { view.keepScreenOn = vm.sendRunning }

    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { u -> if (u != null) vm.exportCsv(u) { toast(ctx, it) } }
    val xlsx = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { u -> if (u != null) vm.exportXlsx(u) { toast(ctx, it) } }
    val bak = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> if (u != null) vm.backup(u) { toast(ctx, it) } }
    val res = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) vm.restore(u) { toast(ctx, it) } }

    val tabs = listOf("📋" to "سفارش‌ها", "✅" to "ثبت‌شده‌ها", "👷" to "پرسنل", "📞" to "تماس", "✉️" to "یادآور", "📅" to "تقویم")
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("انتخاب نیک") },
                actions = { TextButton(onClick = { showAccounts = !showAccounts; inbox = false; ai = false; detail = null }) { Text("💰", fontSize = 22.sp) }; TextButton(onClick = { showAccounts = false; inbox = !inbox; ai = false; detail = null }) { Text("📥", fontSize = 22.sp) }; TextButton(onClick = { showAccounts = false; ai = !ai; inbox = false; detail = null }) { Text(if (ai) "✖" else "🤖", fontSize = 22.sp) }; TextButton(onClick = { settings = true }) { Text("⚙️", fontSize = 22.sp) } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        },
        bottomBar = {
            if (detail == null) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(vertical = 4.dp)) {
                tabs.forEachIndexed { i, t ->
                    Column(Modifier.weight(1f).clickable { tab = i; ai = false; inbox = false; showAccounts = false }.padding(vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(t.first, fontSize = 18.sp)
                        Text(
                            t.second, fontSize = 10.sp, fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Normal,
                            color = if (tab == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val d = detail
            if (showAccounts) {
                BackHandler { showAccounts = false }
                AccountsScreen()
            } else if (inbox) {
                BackHandler { inbox = false }
                InboxScreen(vm)
            } else if (ai) {
                BackHandler { ai = false }
                AssistantScreen(vm)
            } else if (d != null) {
                BackHandler { detail = null }
                DetailScreen(vm, d) { detail = null }
            } else when (tab) {
                0 -> OrdersScreen(vm, false) { detail = it }
                1 -> OrdersScreen(vm, true) { detail = it }
                2 -> StaffScreen(vm)
                3 -> CallScreen(vm)
                4 -> RemindScreen(vm)
                else -> CalScreen(vm) { detail = it }
            }
        }
    }

    if (settings) {
        var city by remember { mutableStateOf(vm.set.city) }
        var area by remember { mutableStateOf(vm.set.area) }
        var wipe by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { settings = false },
            title = { Text("تنظیمات و پشتیبان") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CField(value = city, onValueChange = { city = it; vm.set.city = it; vm.set.save() }, label = { Text("شهر (برای آب‌وهوا)") }, singleLine = true)
                    CField(value = area, onValueChange = { area = it; vm.set.area = it; DEFAULT_AREA = it; vm.set.save() }, label = { Text("کد شهر برای شماره‌های ثابت ۸ رقمی (مثلاً 041)") }, singleLine = true)
                    OutlinedButton(onClick = { xlsx.launch("entekhab-orders.xlsx") }, modifier = Modifier.fillMaxWidth()) { Text("📥 دانلود Excel (.xlsx)") }
                    OutlinedButton(onClick = { csv.launch("entekhab-orders.csv") }, modifier = Modifier.fillMaxWidth()) { Text("خروجی CSV") }
                    OutlinedButton(onClick = { bak.launch("entekhab-backup.json") }, modifier = Modifier.fillMaxWidth()) { Text("پشتیبان‌گیری") }
                    OutlinedButton(onClick = { res.launch(arrayOf("application/json", "text/plain", "*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("بازیابی پشتیبان") }
                    OutlinedButton(onClick = { wipe = true }, modifier = Modifier.fillMaxWidth()) { Text("پاک کردن همهٔ سفارش‌ها", color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = { settings = false }) { Text("بستن") } }
        )
        if (wipe) AlertDialog(
            onDismissRequest = { wipe = false },
            title = { Text("همهٔ سفارش‌ها پاک شود؟") },
            text = { Text("این کار قابل بازگشت نیست. اول پشتیبان بگیر.") },
            confirmButton = { TextButton(onClick = { vm.clearAll(); wipe = false; settings = false }) { Text("بله، پاک شود") } },
            dismissButton = { TextButton(onClick = { wipe = false }) { Text("انصراف") } }
        )
    }
}
