package ir.entekhabnik.mobile.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.entekhabnik.mobile.*

@Composable
fun CalScreen(vm: AppViewModel, onOpen: (Long) -> Unit) {
    val orders by vm.orders.collectAsState()
    val today = Jal.today()
    var y by remember { mutableIntStateOf(today.y) }
    var m by remember { mutableIntStateOf(today.m) }
    var sel by remember { mutableIntStateOf(today.d) }
    LaunchedEffect(vm.set.city) { vm.loadWeather() }

    val ev = remember(orders) {
        val map = mutableMapOf<Int, MutableList<Pair<Order, String>>>()
        orders.forEach { o ->
            if (o.registered) {
                Jal.base(o.month, o.day)?.let { map.getOrPut(it.key) { mutableListOf() }.add(o to "✅ ثبت‌شده") }
            } else if (o.status !in CLOSED) {
                Jal.parse(o.nextDate)?.let { map.getOrPut(it.key) { mutableListOf() }.add(o to "🔔 پیگیری") }
            }
        }
        map
    }
    val len = Jal.monthLen(y, m)
    val first = Jal.weekIdx(JDate(y, m, 1))
    val cells = List(first) { 0 } + (1..len).toList()
    val weeks = cells.plus(List((7 - cells.size % 7) % 7) { 0 }).chunked(7)

    LazyColumn(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { if (m == 1) { m = 12; y-- } else m-- }) { Text("›") }
                Text("${MONTHS[m - 1]} $y", modifier = Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onClick = { if (m == 12) { m = 1; y++ } else m++ }) { Text("‹") }
            }
        }
        item {
            Row { listOf("ش", "ی", "د", "س", "چ", "پ", "ج").forEach { Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 12.sp) } }
        }
        items(weeks.size) { wi ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                weeks[wi].forEach { d ->
                    val n = if (d == 0) 0 else ev[y * 10000 + m * 100 + d]?.size ?: 0
                    val isToday = d != 0 && y == today.y && m == today.m && d == today.d
                    Box(
                        Modifier.weight(1f).height(48.dp)
                            .border(if (isToday || d == sel) 2.dp else 1.dp, if (isToday) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant)
                            .clickable(enabled = d != 0) { sel = d },
                        contentAlignment = Alignment.Center
                    ) {
                        if (d != 0) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("$d", fontSize = 14.sp)
                            if (n > 0) Text("$n", fontSize = 10.sp, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        item {
            val day = JDate(y, m, sel.coerceIn(1, len))
            Text("${Jal.weekday(day)} $day", style = MaterialTheme.typography.titleMedium)
        }
        val list = ev[y * 10000 + m * 100 + sel.coerceIn(1, len)].orEmpty().sortedBy { timeKey(it.first.time) }
        if (list.isEmpty()) item { Text("برنامه‌ای برای این روز نیست.") }
        items(list.size) { i ->
            val p = list[i]
            Card(Modifier.fillMaxWidth().clickable { onOpen(p.first.id) }) {
                Column(Modifier.padding(10.dp)) {
                    Text("${p.second}  ${p.first.customer}" + if (p.first.time.isNotBlank()) " — ${p.first.time}" else "")
                    Text("${p.first.mobile}  ${p.first.job}", fontSize = 12.sp)
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("🌤️ آب‌وهوا", style = MaterialTheme.typography.titleMedium)
                    Text(vm.weather)
                    TextButton(onClick = { vm.loadWeather() }) { Text("به‌روزرسانی") }
                }
            }
        }
    }
}
