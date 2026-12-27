package ir.entekhabnik.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.util.Locale

/** سلول جدول؛ text برای نمایش و raw برای کپی (عدد بدون جداکننده) */
class GCell(val text: String = "", val raw: String = text, val bold: Boolean = false, val bg: Color? = null, val fg: Color? = null,
           val onEdit: ((String) -> Unit)? = null, val isNum: Boolean = false, val formula: Boolean = false) {
    fun edit(f: (String) -> Unit) = GCell(text, raw, bold, bg, fg, f, isNum, formula)
    fun withBg(c: Color) = GCell(text, raw, bold, c, fg, onEdit, isNum, formula)
    /** سلول محاسباتی: در فایل اکسل به‌صورت فرمول نوشته می‌شود تا هنگام ورود دوباره ردیف واقعی حساب نشود */
    fun asFormula() = GCell(text, raw, bold, bg, fg, onEdit, isNum, true)
}

class SRow(val cells: List<GCell>, val bg: Color? = null, val onTap: (() -> Unit)? = null)

class SheetData(val letters: List<String>, val widths: List<Int>, val rows: List<SRow>, val tab: Color? = null, val freeze: Boolean = false)

fun fmt(n: Long): String = NumberFormat.getInstance(Locale.US).format(n)
fun txt(s: String, bold: Boolean = false, bg: Color? = null, fg: Color? = null) = GCell(s, s, bold, bg, fg)
fun numc(n: Long, bold: Boolean = false, bg: Color? = null, fg: Color? = null) = GCell(fmt(n), n.toString(), bold, bg, fg, null, true)

val YELLOW = Color(0xFFFFFF00)
val BLUE = Color(0xFF2F5597)
val LIGHT_BLUE = Color(0xFFB4C7E7)
val MID_BLUE = Color(0xFF8EA9DB)
val GREEN = Color(0xFF92D050)
val DARK_GREEN = Color(0xFF00B050)
val ORANGE = Color(0xFFFCE4D6)
val GRAY = Color(0xFFEDEDED)

/** جدول شبیه اکسل: ستون‌های A، B، ... از راست، اسکرول افقی، متن قابل انتخاب و دکمهٔ کپی کل جدول */
@Composable
fun SheetGrid(sh: SheetData, modifier: Modifier = Modifier) {
    val clip = LocalClipboardManager.current
    val ctx = LocalContext.current
    val line = Color(0xFFB0B0B0)
    val total = (sh.widths.sum() + 40).dp
    var editing by remember { mutableStateOf<GCell?>(null) }
    var value by remember { mutableStateOf("") }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(modifier) {
            TextButton(onClick = {
                clip.setText(AnnotatedString(sh.rows.joinToString("\n") { r -> r.cells.joinToString("\t") { it.raw } }))
                toast(ctx, "جدول کپی شد؛ در اکسل Paste کنید")
            }) { Text("📋 کپی کل جدول") }
            Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                SelectionContainer {
                    LazyColumn(Modifier.width(total)) {
                        item {
                            Row {
                                Box(Modifier.width(40.dp).height(26.dp).background(GRAY).border(0.5.dp, line))
                                sh.letters.forEachIndexed { i, l ->
                                    Box(Modifier.width(sh.widths[i].dp).height(26.dp).background(GRAY).border(0.5.dp, line), contentAlignment = Alignment.Center) {
                                        Text(l, fontSize = 12.sp, color = Color.DarkGray)
                                    }
                                }
                            }
                        }
                        itemsIndexed(sh.rows) { i, r ->
                            Row {
                                Box(Modifier.width(40.dp).height(34.dp).background(GRAY).border(0.5.dp, line)
                                    .then(if (r.onTap != null) Modifier.clickable { r.onTap.invoke() } else Modifier), contentAlignment = Alignment.Center) {
                                    Text("${i + 1}", fontSize = 11.sp, color = if (r.onTap != null) Color(0xFF1F6FEB) else Color.DarkGray)
                                }
                                sh.widths.forEachIndexed { k, w ->
                                    val c = r.cells.getOrNull(k) ?: GCell()
                                    Box(Modifier.width(w.dp).height(34.dp).background(c.bg ?: r.bg ?: Color.White).border(0.5.dp, line)
                                        .then(if (c.onEdit != null) Modifier.clickable { value = c.raw; editing = c } else Modifier).padding(horizontal = 4.dp),
                                        contentAlignment = Alignment.CenterStart) {
                                        Text(c.text, fontSize = 12.sp, fontWeight = if (c.bold) FontWeight.Bold else FontWeight.Normal,
                                            color = c.fg ?: Color.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    editing?.let { cell ->
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("ویرایش سلول") },
            text = { OutlinedTextField(value = value, onValueChange = { value = it }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { cell.onEdit?.invoke(value.trim()); editing = null }) { Text("ذخیره") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("انصراف") } })
    }
}
