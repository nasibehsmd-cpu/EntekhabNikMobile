package ir.entekhabnik.mobile

import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class XCell(val text: String, val num: Double?, val formula: Boolean)

class XSheet(val name: String, val cells: HashMap<Long, XCell>, val maxRow: Int, val maxCol: Int) {
    fun at(r: Int, c: Int): XCell? = cells[r * 1000L + c]
    fun g(col: String, r: Int): XCell? = at(r, col.fold(0) { a, ch -> a * 26 + (ch - 'A' + 1) })
}

/** خواندن xlsx بدون کتابخانه؛ مقدار ذخیره‌شدهٔ فرمول‌ها خوانده می‌شود */
object XlsxReader {
    private fun parser(b: ByteArray): XmlPullParser = Xml.newPullParser().also { it.setInput(ByteArrayInputStream(b), "UTF-8") }

    private fun sharedStrings(b: ByteArray?): List<String> {
        if (b == null) return emptyList()
        val out = mutableListOf<String>()
        val p = parser(b)
        var sb = StringBuilder(); var inT = false; var inPh = false
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (p.name) { "si" -> sb = StringBuilder(); "rPh" -> inPh = true; "t" -> inT = !inPh }
                XmlPullParser.TEXT -> if (inT) sb.append(p.text)
                XmlPullParser.END_TAG -> when (p.name) { "t" -> inT = false; "rPh" -> inPh = false; "si" -> out.add(sb.toString()) }
            }
            ev = p.next()
        }
        return out
    }

    private fun parseSheet(name: String, data: ByteArray, sst: List<String>): XSheet {
        val cells = HashMap<Long, XCell>()
        var maxRow = 0; var maxCol = 0
        val p = parser(data)
        var ref = ""; var type = "n"; var v = StringBuilder(); var inline = StringBuilder()
        var formula = false; var inV = false; var inIs = false; var inT = false
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "c" -> { ref = p.getAttributeValue(null, "r") ?: ""; type = p.getAttributeValue(null, "t") ?: "n"; v = StringBuilder(); inline = StringBuilder(); formula = false }
                    "v" -> inV = true
                    "is" -> inIs = true
                    "t" -> if (inIs) inT = true
                    "f" -> formula = true
                }
                XmlPullParser.TEXT -> { if (inV) v.append(p.text); if (inT) inline.append(p.text) }
                XmlPullParser.END_TAG -> when (p.name) {
                    "v" -> inV = false
                    "is" -> inIs = false
                    "t" -> inT = false
                    "c" -> {
                        val letters = ref.takeWhile { it.isLetter() }
                        val row = ref.dropWhile { it.isLetter() }.toIntOrNull()
                        if (letters.isNotEmpty() && row != null) {
                            val col = letters.fold(0) { a, ch -> a * 26 + (ch - 'A' + 1) }
                            val raw = v.toString()
                            val cell = when (type) {
                                "s" -> XCell(sst.getOrElse(raw.toIntOrNull() ?: -1) { "" }, null, formula)
                                "inlineStr" -> XCell(inline.toString(), null, formula)
                                "str" -> XCell(raw, null, formula)
                                "b", "e" -> XCell("", null, formula)
                                else -> XCell("", raw.toDoubleOrNull(), formula)
                            }
                            if (cell.num != null || cell.text.isNotEmpty() || formula) {
                                cells[row * 1000L + col] = cell
                                if (row > maxRow) maxRow = row
                                if (col > maxCol) maxCol = col
                            }
                        }
                    }
                }
            }
            ev = p.next()
        }
        return XSheet(name, cells, maxRow, maxCol)
    }

    fun read(bytes: ByteArray): List<XSheet> {
        val files = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            var e = z.nextEntry
            while (e != null) { files[e.name] = z.readBytes(); z.closeEntry(); e = z.nextEntry }
        }
        val wb = files["xl/workbook.xml"] ?: throw IllegalArgumentException("فایل xlsx معتبر نیست")
        val rels = HashMap<String, String>()
        files["xl/_rels/workbook.xml.rels"]?.let { b ->
            val p = parser(b)
            var ev = p.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && p.name == "Relationship") rels[p.getAttributeValue(null, "Id") ?: ""] = p.getAttributeValue(null, "Target") ?: ""
                ev = p.next()
            }
        }
        val sst = sharedStrings(files["xl/sharedStrings.xml"])
        val out = mutableListOf<XSheet>()
        val p = parser(wb)
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && p.name == "sheet") {
                val name = p.getAttributeValue(null, "name") ?: ""
                val target = rels[p.getAttributeValue(null, "r:id") ?: ""] ?: ""
                val path = if (target.startsWith("/")) target.drop(1) else "xl/$target"
                files[path]?.let { out.add(parseSheet(name, it, sst)) }
            }
            ev = p.next()
        }
        return out
    }
}

/** تبدیل فایل اکسل حساب‌ها به فایل json استاندارد برنامه، با گزارش تطبیق با جمع‌های خود اکسل */
object ExcelLedger {
    class Converted(val json: String, val report: String, val rows: Int)

    private fun XCell?.has() = this != null && (num != null || text.isNotEmpty())
    private fun XCell?.str(): String = when {
        this == null -> ""
        num != null -> if (num == Math.rint(num)) num.toLong().toString() else num.toString()
        else -> text.trim()
    }
    private fun XCell?.n(): Long = this?.num?.let { Math.round(it) } ?: 0L
    private fun key(year: Int, m: Int) = "%d/%02d".format(java.util.Locale.US, year, m)

    fun toJson(people: List<Account>, rows: List<Entry>): String = JSONObject().put("format", "enik-ledger-1")
        .put("people", JSONArray(people.map { JSONObject().put("name", it.name).put("kind", it.kind) }))
        .put("rows", JSONArray(rows.map {
            JSONObject().put("person", it.person).put("kind", it.kind).put("date", it.date).put("month", it.month).put("customer", it.customer)
                .put("address", it.address).put("amount", it.amount).put("commission", it.commission)
                .put("mobile", it.mobile).put("landline", it.landline).put("note", it.note)
        })).toString()

    fun convert(bytes: ByteArray, year: Int): Converted {
        val sheets = XlsxReader.read(bytes)
        val by = sheets.associateBy { it.name }
        val people = mutableListOf<Account>()
        val rows = mutableListOf<Entry>()
        val problems = mutableListOf<String>()
        val p1 = HashMap<String, Long>()

        // برگهٔ هر نیرو
        for (s in sheets.filter { it.g("E", 1).str() == "کمسیون" }) {
            val p = s.name
            people.add(Account(p, "STAFF"))
            p1[p] = s.g("P", 1).n()
            for (r in 3..s.maxRow) {
                val job = listOf("A", "B", "C", "D", "E", "F", "G", "I").any { s.g(it, r).has() }
                if (job) {
                    if (s.g("A", r).str() == "پایان") rows.add(Entry(person = p, kind = "MARK", customer = "پایان ${s.g("B", r).str()} ماه", amount = s.g("D", r).n(), imported = true))
                    else rows.add(Entry(person = p, kind = "JOB", date = s.g("A", r).str(), customer = s.g("B", r).str(), address = s.g("C", r).str(),
                        amount = s.g("D", r).n(), commission = s.g("E", r).n(), mobile = s.g("F", r).str(), landline = s.g("G", r).str(), note = s.g("I", r).str(), imported = true))
                }
                if (listOf("K", "L", "M", "N").any { s.g(it, r).has() })
                    rows.add(Entry(person = p, kind = "PAY", date = s.g("K", r).str(), customer = s.g("L", r).str(), address = s.g("M", r).str(), amount = s.g("N", r).n(), imported = true))
            }
        }
        if (people.isEmpty()) throw IllegalArgumentException("برگهٔ پرسنل (با ستون «کمسیون») در فایل پیدا نشد")

        // کد پیگیری و جدول‌های ماهانه
        by["حساب پرسنل و ماهانه"]?.let { s ->
            for (r in 2..s.maxRow) {
                val nm = s.g("C", r); val code = s.g("B", r)
                if (nm.has() && code.has()) rows.add(Entry(person = nm.str(), kind = "CODE", customer = code.str(), imported = true))
            }
            for (k in 0 until 12) {
                val c0 = 6 + 5 * k
                for (r in 2..s.maxRow) {
                    val nm = s.at(r, c0 + 1); val idx = s.at(r, c0)
                    if (!nm.has() || !idx.has()) continue
                    rows.add(Entry(person = nm.str(), kind = "MROW", month = key(year, k + 1), date = idx.str(), amount = s.at(r, c0 + 2).n(), commission = s.at(r, c0 + 3).n(), imported = true))
                }
            }
        }

        // تنخواه: درآمد و هزینهٔ هر ماه
        by["تنخواه"]?.let { s ->
            val starts = (1..s.maxRow).filter { s.g("A", it).str() == "مجموع درآمد" }
            starts.forEachIndexed { i, r ->
                val m = key(year, i + 1)
                rows.add(Entry(person = "", kind = "BASE", month = m, customer = MONTHS.getOrElse(i) { "" }, amount = s.g("A", r + 1).n(), imported = true))
                val end = starts.getOrElse(i + 1) { s.maxRow + 1 }
                var total = 0L
                for (x in r + 2 until end) {
                    val d = s.g("D", x)
                    if (d != null && d.num != null && !d.formula) {
                        rows.add(Entry(person = "", kind = "EXPENSE", month = m, customer = s.g("B", x).str(), amount = d.n(), imported = true)); total += d.n()
                    }
                }
                if (total != s.g("B", r + 1).n()) problems.add("هزینهٔ ${MONTHS.getOrElse(i) { m }} با جمع اکسل نمی‌خواند")
            }
        }

        // شریک‌ها
        val k1 = HashMap<String, Long>()
        for (pn in PARTNERS) {
            val s = by[pn] ?: continue
            people.add(Account(pn, "PARTNER"))
            k1[pn] = s.g("K", 1).n()
            for (r in 2..s.maxRow) {
                if (listOf("A", "B", "C", "D").any { s.g(it, r).has() })
                    rows.add(Entry(person = pn, kind = "PAID", date = s.g("A", r).str(), customer = s.g("B", r).str(), address = s.g("C", r).str(), amount = s.g("D", r).n(), imported = true))
                val f = s.g("F", r); val g = s.g("G", r)
                if (f.has() || g.has()) {
                    val label = f.str()
                    if (g?.formula == true && label in MONTHS) rows.add(Entry(person = pn, kind = "SHARE", customer = label, month = key(year, MONTHS.indexOf(label) + 1), imported = true))
                    else rows.add(Entry(person = pn, kind = "OWED", customer = label, amount = g.n(), imported = true))
                }
            }
        }

        // مشتریان
        by[CUSTOMERS]?.let { s ->
            people.add(Account(CUSTOMERS, "CUSTOMERS"))
            for (r in 2..s.maxRow) {
                val e = s.g("E", r)
                if (e != null && !e.formula && e.num != null && e.num != 0.0)
                    rows.add(Entry(person = CUSTOMERS, kind = "DEBT", note = s.g("A", r).str(), date = s.g("B", r).str(), customer = s.g("C", r).str(), address = s.g("D", r).str(), amount = e.n(), imported = true))
            }
        }

        // تطبیق با اعداد خود اکسل
        val ms = months(rows)
        var ok = 0
        for (a in people) {
            val b = balanceOf(a, rows, ms)
            val expect = when (a.kind) { "STAFF" -> p1[a.name]; "PARTNER" -> k1[a.name]; else -> null } ?: continue
            if (b == expect) ok++ else problems.add("${a.name}: اکسل ${fmtN(expect)} | برنامه ${fmtN(b)}")
        }
        val partners = people.filter { it.kind == "PARTNER" }.sumOf { balanceOf(it, rows, ms) }
        val others = people.filter { it.kind != "PARTNER" }.sumOf { balanceOf(it, rows, ms) }
        val cmp = by["حساب کل"]?.g("C", 10)
        val report = buildString {
            append("${people.count { it.kind == "STAFF" }} برگهٔ پرسنل، ${rows.size} ردیف.\n")
            append("مانده‌های هماهنگ با اکسل: $ok\n")
            append(if (partners == others) "✓ حساب شریک‌ها با پرسنل و مشتریان می‌خواند.\n" else "⚠️ اختلاف حساب کل: ${fmtN(partners - others)}\n")
            if (cmp != null) append("مقایسهٔ خود اکسل: ${cmp.str()}\n")
            if (problems.isNotEmpty()) append("\nمغایرت‌ها:\n" + problems.joinToString("\n") { "• $it" })
        }
        return Converted(toJson(people, rows), report, rows.size)
    }

    private fun fmtN(n: Long) = java.text.NumberFormat.getInstance(java.util.Locale.US).format(n)
}
