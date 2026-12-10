package ir.entekhabnik.mobile.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.entekhabnik.mobile.*

/** ویرایش مستقیم یک خانهٔ جدول؛ فقط همان فیلد ذخیره می‌شود */
@Composable
fun CellEditDialog(o: Order, registered: Boolean, col: Int, title: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember(o.id, col) { mutableStateOf(editText(o, registered, col)) }
    var err by remember { mutableStateOf<String?>(null) }
    val f = fieldOf(registered, col)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$title — ${o.customer}", fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CField(value = text, onValueChange = { text = it; err = null }, modifier = Modifier.fillMaxWidth())
                when (f) {
                    F.FOLLOW -> Text("تاریخ شمسی، مثل 1405/09/20 (خالی = پاک شود)", fontSize = 12.sp)
                    F.MONTH -> Text("مثل «آذر 1405» یا «آذر کنسل»", fontSize = 12.sp)
                    F.DAY -> Text("شمارهٔ روز ماه (1 تا 31)", fontSize = 12.sp)
                    F.AMOUNT, F.ACCOUNT -> Text("فقط عدد، به ریال", fontSize = 12.sp)
                    else -> {}
                }
                err?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val r = applyCellEdit(o, registered, col, text)
                if (r.second != null) err = r.second else onSave(text)
            }) { Text("ذخیره") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("انصراف") } }
    )
}
