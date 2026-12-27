package ir.entekhabnik.mobile

import android.content.Context
import androidx.room.InvalidationTracker
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * برگرداندن (Undo / Redo) برای همهٔ صفحه‌ها: هر تغییر در سفارش‌ها، ثبت‌شده‌ها، پرسنل و حساب‌ها
 * (حتی تغییر از اکسل، پیامک یا دستیار) یک «وضعیت» می‌سازد و با ↩ به وضعیت قبل برمی‌گردید.
 * آخرین ۲۰ وضعیت نگه داشته می‌شود. صف پیامک و تنظیمات برنامه جزو این وضعیت‌ها نیستند.
 */
object UndoManager {
    private const val MAX = 20
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val files = ArrayList<File>()
    private val hashes = ArrayList<String>()
    private var idx = -1
    private var pending: Job? = null
    private var started = false

    private val _canUndo = MutableStateFlow(false)
    private val _canRedo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> get() = _canUndo
    val canRedo: StateFlow<Boolean> get() = _canRedo

    fun start(c: Context) {
        if (started) return
        started = true
        val app = c.applicationContext
        val dir = File(app.cacheDir, "undo").apply { deleteRecursively(); mkdirs() }
        val db = AppDb.get(app)
        scope.launch { lock.withLock { capture(app, dir, force = true) } }
        db.invalidationTracker.addObserver(object : InvalidationTracker.Observer("orders", "staff", "ledger_people", "ledger_rows") {
            override fun onInvalidated(tables: Set<String>) {
                pending?.cancel()
                pending = scope.launch {
                    delay(900)   // چند تغییر پشت‌سرهم (مثلاً ورود اکسل) یک مرحله حساب می‌شود
                    lock.withLock { capture(app, dir, force = false) }
                }
            }
        })
    }

    private fun flags() { _canUndo.value = idx > 0; _canRedo.value = idx >= 0 && idx < files.size - 1 }

    private suspend fun capture(c: Context, dir: File, force: Boolean) {
        val json = serialize(c)
        val h = MessageDigest.getInstance("SHA-256").digest(json.toByteArray()).joinToString("") { "%02x".format(it) }
        if (!force && idx >= 0 && hashes[idx] == h) return   // تغییر واقعی نبود (مثلاً پایان خود برگرداندن)
        // شاخهٔ Redo با تغییر تازه حذف می‌شود
        while (files.size > idx + 1) { files.removeAt(files.size - 1).delete(); hashes.removeAt(hashes.size - 1) }
        val f = File(dir, "s${System.nanoTime()}.json.gz")
        GZIPOutputStream(f.outputStream()).use { it.write(json.toByteArray()) }
        files.add(f); hashes.add(h); idx = files.size - 1
        while (files.size > MAX) { files.removeAt(0).delete(); hashes.removeAt(0); idx-- }
        flags()
    }

    suspend fun undo(c: Context): Boolean = move(c, -1)
    suspend fun redo(c: Context): Boolean = move(c, +1)

    private suspend fun move(c: Context, step: Int): Boolean = lock.withLock {
        val target = idx + step
        if (target < 0 || target >= files.size) return@withLock false
        val json = GZIPInputStream(files[target].inputStream()).use { String(it.readBytes()) }
        restore(c.applicationContext, JSONObject(json))
        idx = target
        flags()
        true
    }

    // ---------- سریال‌سازی ----------
    private suspend fun serialize(c: Context): String {
        // خواندن همزمان و سازگار از چهار جدول
        val db = AppDb.get(c)
        val dao = db.dao(); val l = db.ledger()
        val root = JSONObject()
        run {
            root.put("orders", JSONArray(dao.ordersNow().map { o ->
                JSONObject().put("id", o.id).put("month", o.month).put("day", o.day).put("customer", o.customer).put("address", o.address)
                    .put("amount", o.amount).put("landline", o.landline).put("mobile", o.mobile).put("staff", o.staff).put("job", o.job)
                    .put("notes", o.notes).put("followDate", o.followDate).put("nextDate", o.nextDate).put("status", o.status)
                    .put("registered", o.registered).put("cancelled", o.cancelled).put("time", o.time).put("code", o.code)
                    .put("account", o.account).put("received", o.received).put("staffSmsSent", o.staffSmsSent)
            }))
            root.put("staff", JSONArray(dao.staffNow().map { s ->
                JSONObject().put("name", s.name).put("phone", s.phone).put("first", s.firstName).put("last", s.lastName).put("active", s.active).put("remind", s.remind).put("acct", s.acctMsg).put("code", s.trackCode)
            }))
            root.put("people", JSONArray(l.peopleNow().map { JSONObject().put("name", it.name).put("kind", it.kind).put("percent", it.percent) }))
            root.put("rows", JSONArray(l.rowsNow().map { e ->
                JSONObject().put("id", e.id).put("person", e.person).put("kind", e.kind).put("date", e.date).put("month", e.month)
                    .put("customer", e.customer).put("address", e.address).put("amount", e.amount).put("commission", e.commission).put("percent", e.percent)
                    .put("mobile", e.mobile).put("landline", e.landline).put("note", e.note).put("link", e.link).put("imported", e.imported).put("color", e.color)
            }))
        }
        return root.toString()
    }

    private suspend fun restore(c: Context, root: JSONObject) {
        val db = AppDb.get(c)
        val dao = db.dao(); val l = db.ledger()
        fun arr(k: String): List<JSONObject> = root.getJSONArray(k).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        db.withTransaction {
            dao.clearOrders()
            dao.insertOrders(arr("orders").map { j ->
                Order(id = j.getLong("id"), month = j.getString("month"), day = j.getString("day"), customer = j.getString("customer"), address = j.getString("address"),
                    amount = j.getLong("amount"), landline = j.getString("landline"), mobile = j.getString("mobile"), staff = j.getString("staff"), job = j.getString("job"),
                    notes = j.getString("notes"), followDate = j.getString("followDate"), nextDate = j.getString("nextDate"), status = j.getString("status"),
                    registered = j.getBoolean("registered"), cancelled = j.getBoolean("cancelled"), time = j.getString("time"), code = j.getString("code"),
                    account = j.getLong("account"), received = j.getString("received"), staffSmsSent = j.getBoolean("staffSmsSent"))
            })
            dao.clearStaff()
            arr("staff").forEach { j -> dao.saveStaff(Staff(j.getString("name"), j.getString("phone"), j.getString("first"), j.getString("last"), j.getBoolean("active"), j.getBoolean("remind"), j.optBoolean("acct"), j.optString("code"))) }
            l.clearRows(); l.clearPeople()
            arr("people").forEach { j -> l.addPerson(Account(j.getString("name"), j.getString("kind"), j.getInt("percent"))) }
            arr("rows").forEach { j ->
                l.add(Entry(id = j.getLong("id"), person = j.getString("person"), kind = j.getString("kind"), date = j.getString("date"), month = j.getString("month"),
                    customer = j.getString("customer"), address = j.getString("address"), amount = j.getLong("amount"), commission = j.getLong("commission"),
                    percent = j.getInt("percent"), mobile = j.getString("mobile"), landline = j.getString("landline"), note = j.getString("note"),
                    link = j.getString("link"), imported = j.getBoolean("imported"), color = j.getInt("color")))
            }
        }
    }
}
