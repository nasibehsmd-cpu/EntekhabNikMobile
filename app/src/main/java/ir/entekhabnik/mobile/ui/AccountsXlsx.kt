package ir.entekhabnik.mobile.ui

import androidx.compose.ui.graphics.toArgb
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** نوشتن فایل xlsx با رنگ، پررنگی و جهت راست‌به‌چپ، بدون کتابخانهٔ اضافه */
object AccountsXlsx {
    private const val HDR = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
    private const val NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"

    private fun esc(s: String) = s.filter { it.code >= 32 || it == '\n' || it == '\t' }
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun col(i: Int): String {
        var n = i
        val sb = StringBuilder()
        do { sb.insert(0, 'A' + n % 26); n = n / 26 - 1 } while (n >= 0)
        return sb.toString()
    }

    private fun hex(c: androidx.compose.ui.graphics.Color) = "%08X".format(c.toArgb())

    private class Styles {
        val fonts = mutableListOf("<font><sz val=\"11\"/><name val=\"Calibri\"/></font>")
        val fills = mutableListOf("<fill><patternFill patternType=\"none\"/></fill>", "<fill><patternFill patternType=\"gray125\"/></fill>")
        val xfs = mutableListOf("<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>")
        private val index = HashMap<String, Int>()

        fun of(c: GCell): Int {
            val key = "${c.bold}|${c.fg?.let { hex(it) }}|${c.bg?.let { hex(it) }}|${c.isNum}"
            return index.getOrPut(key) {
                val font = "<font>${if (c.bold) "<b/>" else ""}<sz val=\"11\"/>${c.fg?.let { "<color rgb=\"${hex(it)}\"/>" } ?: ""}<name val=\"Calibri\"/></font>"
                var f = fonts.indexOf(font); if (f < 0) { fonts.add(font); f = fonts.size - 1 }
                var l = 0
                if (c.bg != null) {
                    val fill = "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"${hex(c.bg)}\"/><bgColor indexed=\"64\"/></patternFill></fill>"
                    l = fills.indexOf(fill); if (l < 0) { fills.add(fill); l = fills.size - 1 }
                }
                xfs.add("<xf numFmtId=\"${if (c.isNum) 3 else 0}\" fontId=\"$f\" fillId=\"$l\" borderId=\"1\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\"/>")
                xfs.size - 1
            }
        }

        fun xml() = HDR + "<styleSheet xmlns=\"$NS\">" +
            "<fonts count=\"${fonts.size}\">${fonts.joinToString("")}</fonts>" +
            "<fills count=\"${fills.size}\">${fills.joinToString("")}</fills>" +
            "<borders count=\"2\"><border><left/><right/><top/><bottom/><diagonal/></border>" +
            "<border><left style=\"thin\"><color rgb=\"FFB0B0B0\"/></left><right style=\"thin\"><color rgb=\"FFB0B0B0\"/></right>" +
            "<top style=\"thin\"><color rgb=\"FFB0B0B0\"/></top><bottom style=\"thin\"><color rgb=\"FFB0B0B0\"/></bottom><diagonal/></border></borders>" +
            "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
            "<cellXfs count=\"${xfs.size}\">${xfs.joinToString("")}</cellXfs>" +
            "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles><dxfs count=\"0\"/></styleSheet>"
    }

    private fun sheetXml(sh: SheetData, st: Styles): String {
        val sb = StringBuilder(HDR + "<worksheet xmlns=\"$NS\">")
        sh.tab?.let { sb.append("<sheetPr><tabColor rgb=\"${hex(it)}\"/></sheetPr>") }
        sb.append("<sheetViews><sheetView rightToLeft=\"1\" workbookViewId=\"0\">")
        if (sh.freeze) sb.append("<pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/><selection pane=\"bottomLeft\"/>")
        sb.append("</sheetView></sheetViews><sheetFormatPr defaultRowHeight=\"15\"/><cols>")
        sh.widths.forEachIndexed { i, w -> sb.append("<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"${(w / 6.5).coerceAtLeast(3.0)}\" customWidth=\"1\"/>") }
        sb.append("</cols><sheetData>")
        sh.rows.forEachIndexed { r, row ->
            sb.append("<row r=\"${r + 1}\">")
            row.cells.forEachIndexed { c, cell ->
                // رنگ ردیف هم در فایل بیاید
                val eff = if (cell.bg == null && row.bg != null) cell.withBg(row.bg) else cell
                val ref = "${col(c)}${r + 1}"
                val s = st.of(eff)
                when {
                    eff.isNum && eff.formula && eff.raw.toLongOrNull() != null -> sb.append("<c r=\"$ref\" s=\"$s\"><f>${eff.raw}</f><v>${eff.raw}</v></c>")
                    eff.isNum && eff.raw.toLongOrNull() != null -> sb.append("<c r=\"$ref\" s=\"$s\"><v>${eff.raw}</v></c>")
                    eff.raw.isNotEmpty() -> sb.append("<c r=\"$ref\" s=\"$s\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(eff.raw)}</t></is></c>")
                    eff.bg != null -> sb.append("<c r=\"$ref\" s=\"$s\"/>")
                }
            }
            sb.append("</row>")
        }
        return sb.append("</sheetData></worksheet>").toString()
    }

    private fun names(raw: List<String>): List<String> {
        val used = HashSet<String>()
        return raw.map { n ->
            val base = n.replace(Regex("[\\[\\]:*?/\\\\]"), " ").trim().ifEmpty { "برگه" }.take(28)
            var x = base; var k = 2
            while (!used.add(x.lowercase())) { x = "$base ${k++}" }
            x
        }
    }

    fun write(out: OutputStream, sheets: List<Pair<String, SheetData>>) {
        val st = Styles()
        val nm = names(sheets.map { it.first })
        val bodies = sheets.map { sheetXml(it.second, st) }   // اول برگه‌ها تا سبک‌ها جمع شوند
        ZipOutputStream(out).use { z ->
            fun put(name: String, body: String) { z.putNextEntry(ZipEntry(name)); z.write(body.toByteArray(Charsets.UTF_8)); z.closeEntry() }
            put("[Content_Types].xml", HDR + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
                "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>" +
                "<Override PartName=\"/docProps/app.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.extended-properties+xml\"/>" +
                "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>" +
                sheets.indices.joinToString("") { "<Override PartName=\"/xl/worksheets/sheet${it + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" } + "</Types>")
            put("_rels/.rels", HDR + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
                "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>" +
                "<Relationship Id=\"rId3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties\" Target=\"docProps/app.xml\"/></Relationships>")
            val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date())
            put("docProps/core.xml", HDR + "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:dcterms=\"http://purl.org/dc/terms/\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"><dc:creator>EntekhabNik</dc:creator><dcterms:created xsi:type=\"dcterms:W3CDTF\">$now</dcterms:created><dcterms:modified xsi:type=\"dcterms:W3CDTF\">$now</dcterms:modified></cp:coreProperties>")
            put("docProps/app.xml", HDR + "<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/extended-properties\"><Application>Microsoft Excel</Application></Properties>")
            put("xl/workbook.xml", HDR + "<workbook xmlns=\"$NS\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><workbookPr/><bookViews><workbookView xWindow=\"0\" yWindow=\"0\" windowWidth=\"20000\" windowHeight=\"10000\" activeTab=\"0\"/></bookViews><sheets>" +
                nm.mapIndexed { i, n -> "<sheet name=\"${esc(n)}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") + "</sheets><calcPr calcId=\"191029\"/></workbook>")
            put("xl/_rels/workbook.xml.rels", HDR + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                sheets.indices.joinToString("") { "<Relationship Id=\"rId${it + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet${it + 1}.xml\"/>" } +
                "<Relationship Id=\"rId${sheets.size + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/></Relationships>")
            put("xl/styles.xml", st.xml())
            bodies.forEachIndexed { i, b -> put("xl/worksheets/sheet${i + 1}.xml", b) }
        }
    }
}
