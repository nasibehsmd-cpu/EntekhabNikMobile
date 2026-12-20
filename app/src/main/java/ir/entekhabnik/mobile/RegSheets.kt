package ir.entekhabnik.mobile

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** شیت (برگهٔ ماهانه) در «ثبت‌شده‌ها»؛ رنگ صفر یعنی رنگ خودکار ماه */
class SheetInfo(val label: String, val color: Int)

object RegSheets {
    private fun sp(c: Context) = c.getSharedPreferences("enik", 0)

    fun load(c: Context): List<SheetInfo> = try {
        val a = JSONArray(sp(c).getString("regSheets", "[]"))
        (0 until a.length()).map { a.getJSONObject(it).let { o -> SheetInfo(o.getString("label"), o.optInt("color")) } }
    } catch (e: Exception) { emptyList() }

    fun save(c: Context, list: List<SheetInfo>) {
        sp(c).edit().putString("regSheets", JSONArray(list.map { JSONObject().put("label", it.label).put("color", it.color) }).toString()).apply()
    }
}
