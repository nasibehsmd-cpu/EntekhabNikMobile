package ir.entekhabnik.mobile.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.entekhabnik.mobile.*
import java.text.NumberFormat
import java.util.Locale

fun toast(c: Context, s: String) { Toast.makeText(c, s, Toast.LENGTH_LONG).show() }

fun money(n: Long): String = if (n == 0L) "" else NumberFormat.getInstance(Locale.US).format(n)

fun monthsOf(orders: List<Order>): List<String> =
    orders.map { it.month }.filter { it.isNotBlank() }.distinct().sortedBy { Jal.base(it, "1")?.key ?: 0 }

@Composable
fun Dropdown(label: String, value: String, options: List<String>, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().height(36.dp), contentPadding = PaddingValues(horizontal = 8.dp)) { Text(value.ifEmpty { label }, maxLines = 1, fontSize = 13.sp) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { op -> DropdownMenuItem(text = { Text(op.ifEmpty { label }) }, onClick = { onSelect(op); open = false }) }
        }
    }
}

@Composable
fun Cell(t: String, w: Int, bold: Boolean = false, color: Color = Color.Unspecified, onClick: (() -> Unit)? = null) {
    Text(
        t.replace("\n", " | "),
        modifier = Modifier.width(w.dp).then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, color = color
    )
}

@Composable
fun HeaderRow(cols: List<Pair<String, Int>>) {
    Row(Modifier.background(Color(0xFFFFEB00))) { cols.forEach { c -> Cell(c.first, c.second, true, Color.Black) } }
}

/** ردیف عنوان زرد؛ روی هر ستون دکمهٔ فیلتر و مرتب‌سازی (مثل Show filter buttons اکسل) */
@Composable
fun FilterHeader(
    cols: List<Pair<String, Int>>, lead: Int, options: (Int) -> List<String>, active: Map<Int, String>,
    sortCol: Int, sortAsc: Boolean, onSort: (Int, Boolean?) -> Unit, onPick: (Int, String?) -> Unit,
    disabled: Set<Int> = emptySet()
) {
    Row(Modifier.background(Color(0xFFFFEB00))) {
        Box(Modifier.width(lead.dp))
        cols.forEachIndexed { i, c ->
            var open by remember { mutableStateOf(false) }
            if (i in disabled) { Cell(c.first, c.second, true, Color.Black); return@forEachIndexed }
            Box(Modifier.width(c.second.dp).clickable { open = true }) {
                Text(
                    c.first + " ▾" + (if (active.containsKey(i)) " ●" else "") + (if (sortCol == i) (if (sortAsc) " ↑" else " ↓") else ""),
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                    fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.Black, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(text = { Text("⬆ مرتب‌سازی صعودی") }, onClick = { onSort(i, true); open = false })
                    DropdownMenuItem(text = { Text("⬇ مرتب‌سازی نزولی") }, onClick = { onSort(i, false); open = false })
                    if (sortCol == i) DropdownMenuItem(text = { Text("↺ حذف مرتب‌سازی") }, onClick = { onSort(i, null); open = false })
                    Divider()
                    DropdownMenuItem(text = { Text("✕ حذف فیلتر این ستون") }, onClick = { onPick(i, null); open = false })
                    options(i).forEach { v ->
                        DropdownMenuItem(text = { Text(v.ifEmpty { "(خالی)" }, maxLines = 1) }, onClick = { onPick(i, v); open = false })
                    }
                }
            }
        }
    }
}

@Composable
fun KV(label: String, value: String) {
    if (value.isBlank()) return
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
        androidx.compose.foundation.text.selection.SelectionContainer { Text(value) }   // با نگه‌داشتن، متن انتخاب و کپی می‌شود
    }
}

@Composable
fun RegisterDialog(o: Order, date: String, onDismiss: () -> Unit, time: String = "", onOk: (RegData) -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(o.customer) }
    var addr by remember { mutableStateOf(o.address) }
    var d by remember { mutableStateOf(date) }
    var tm by remember { mutableStateOf(time) }
    var amount by remember { mutableStateOf(if (o.amount > 0) o.amount.toString() else "") }
    var acc by remember { mutableStateOf("") }
    var staff by remember { mutableStateOf(o.staff) }
    var job by remember { mutableStateOf(o.job) }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ثبت سفارش — ${o.customer}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CField(value = name, onValueChange = { name = it }, label = { Text("نام مشتری") }, singleLine = true)
                CField(value = addr, onValueChange = { addr = it }, label = { Text("آدرس") })
                CField(value = d, onValueChange = { d = it }, label = { Text("تاریخ نظافت (مثلاً 1405/09/20)") }, singleLine = true)
                Jal.parse(d)?.let { Text("روز: ${Jal.weekday(it)}", fontSize = 14.sp, color = MaterialTheme.colorScheme.primary) }
                CField(value = tm, onValueChange = { tm = it }, label = { Text("تایم (مثلاً صبح۹ یا 10:30) — اختیاری") }, singleLine = true)
                CField(value = amount, onValueChange = { amount = it }, label = { Text("مبلغ (ریال)") }, singleLine = true)
                CField(value = acc, onValueChange = { acc = it }, label = { Text("حساب (ریال) — اختیاری") }, singleLine = true)
                CField(value = staff, onValueChange = { staff = it }, label = { Text("پرسنل معرفی‌شده") }, singleLine = true)
                val people by remember { AppDb.get(ctx).dao().staff() }.collectAsState(emptyList())
                if (people.any { it.active }) Dropdown("افزودن از فهرست پرسنل", "", people.filter { it.active }.map { it.name },
                    { n -> staff = if (staff.isBlank()) n else "$staff، $n" })
                CField(value = job, onValueChange = { job = it }, label = { Text("نوع کار") }, singleLine = true)
                CField(value = note, onValueChange = { note = it }, label = { Text("توضیحات (اختیاری)") })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val jd = Jal.parse(d)
                if (jd == null) toast(ctx, "تاریخ را درست وارد کن")
                else onOk(RegData(jd, num(amount), staff.trim(), job.trim(), note.trim(), tm.trim(), name.trim(), addr.trim(), num(acc)))
            }) { Text("ثبت") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("انصراف") } }
    )
}

@Composable
fun FilterBar(f: Flt, months: List<String>, jobs: List<String>, full: Boolean = true, staffs: List<String> = emptyList()) {
    val winLabels = listOf("رسیده یا گذشته", "تا ۱۵ روز", "تا ۳۰ روز", "تا ۶۰ روز", "تا ۹۰ روز", "همه (بدون محدودیت موعد)")
    val winVals = listOf(0, 15, 30, 60, 90, 36500)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            Dropdown("همهٔ ماه‌ها (بر اساس موعد)", f.month, listOf("") + months, { f.month = it }, Modifier.weight(1f))
            if (full) CField(value = f.day, onValueChange = { f.day = it }, label = { Text("روز") }, singleLine = true, modifier = Modifier.width(84.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Dropdown("همهٔ انواع نظافت", f.job, listOf("") + jobs, { f.job = it }, Modifier.weight(1f))
            Dropdown("بازه", winLabels[winVals.indexOf(f.win).coerceAtLeast(0)], winLabels, { f.win = winVals[winLabels.indexOf(it)] }, Modifier.weight(1f))
        }
        if (staffs.isNotEmpty()) Dropdown("همهٔ پرسنل معرفی‌شده", f.staff, listOf("") + staffs, { f.staff = it })
        if (full) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            CField(value = f.until, onValueChange = { f.until = it }, label = { Text("تا تاریخ (شمسی)") }, singleLine = true, modifier = Modifier.weight(1f))
            CField(value = f.cnt, onValueChange = { f.cnt = it }, label = { Text("تعداد") }, singleLine = true, modifier = Modifier.width(92.dp))
        }
    }
}

/** کادر ورودی کوچک و جمع‌وجور (برچسب بالای کادر) */
@Composable
fun CField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, label: (@Composable () -> Unit)? = null,
    singleLine: Boolean = false, imeAction: ImeAction = ImeAction.Default, onDone: (() -> Unit)? = null
) {
    Column(modifier) {
        if (label != null) ProvideTextStyle(MaterialTheme.typography.labelSmall) { Box(Modifier.padding(bottom = 2.dp)) { label() } }
        BasicTextField(
            value = value, onValueChange = onValueChange, singleLine = singleLine,
            keyboardOptions = KeyboardOptions(imeAction = imeAction),
            keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
            textStyle = TextStyle(fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth().heightIn(min = 34.dp)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 7.dp)
        )
    }
}
