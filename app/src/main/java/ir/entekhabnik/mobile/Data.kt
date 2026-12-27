package ir.entekhabnik.mobile

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "orders")
data class Order(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val month: String = "",          // ستون «روز»: ماه و سال نظافت
    val day: String = "",            // ستون «تاریخ»: روز نظافت
    val customer: String = "",
    val address: String = "",
    val amount: Long = 0,            // ریال
    val landline: String = "",
    val mobile: String = "",
    val staff: String = "",
    val job: String = "",
    val notes: String = "",
    val followDate: String = "",     // ستون «تاریخ» آخر
    val status: String = "باقی بماند",
    val nextDate: String = "",
    val registered: Boolean = false, // true = در بخش «ثبت‌شده‌ها»
    @ColumnInfo(defaultValue = "''") val time: String = "",     // تایم، مثلاً صبح۹
    @ColumnInfo(defaultValue = "''") val code: String = "",     // کد پیگیری (خالی؛ در صورت نیاز دستی پر می‌شود)
    @ColumnInfo(defaultValue = "0") val account: Long = 0,      // حساب
    @ColumnInfo(defaultValue = "''") val received: String = "", // دریافت شد
    @ColumnInfo(defaultValue = "0") val cancelled: Boolean = false, // لغو‌شده؛ در «سفارش‌ها» به‌صورت «آذر کنسل» نمایش داده می‌شود
    @ColumnInfo(defaultValue = "0") val staffSmsSent: Boolean = false // پیامک پرسنل ارسال شده
)

@Entity(tableName = "staff")
data class Staff(
    @PrimaryKey val name: String,   // نام کامل؛ همان متنی که در «پرسنل معرفی‌شده» می‌آید
    val phone: String,
    @ColumnInfo(defaultValue = "''") val firstName: String = "",
    @ColumnInfo(defaultValue = "''") val lastName: String = "",
    @ColumnInfo(defaultValue = "1") val active: Boolean = true,
    @ColumnInfo(defaultValue = "1") val remind: Boolean = false, // پیامک یادآوری روز قبل
    @ColumnInfo(defaultValue = "0") val acctMsg: Boolean = false, // پیام حساب پرسنل در همان روز
    @ColumnInfo(defaultValue = "''") val trackCode: String = ""   // کد پیگیری؛ خودکار در ستون «کد پیگیری» ثبت‌شده‌ها می‌آید
)

@Entity(tableName = "commands", indices = [Index(value = ["dedupe"], unique = true)])
data class Command(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dedupe: String, val text: String, val time: Long,
    val status: String = "NEW", // NEW, WAIT, DONE, HELD, FAILED, TRIAL, IGNORED
    val intent: String = "", val data: String = "", val result: String = ""
)

@Entity(tableName = "call_tasks")
data class CallTask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val phone: String, val customer: String, val note: String, val urgent: Boolean,
    val status: String = "OPEN", // OPEN, FOLLOWUP, DONE
    val result: String = "", val created: Long, val calledAt: Long = 0, val doneAt: Long = 0
)

@Entity(tableName = "outbox", indices = [Index(value = ["dedupe"], unique = true)])
data class Outbox(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val phone: String, val name: String, val text: String,
    val kind: String, // REPORT, STAFF_CANCEL, STAFF_DAY, CUSTOMER
    val status: String = "QUEUED", // APPROVAL, QUEUED, HELD, SENDING, SENT, FAILED, UNKNOWN, CANCELLED
    val dedupe: String, val orderId: Long = 0, val guard: String = "", val mark: String = "",
    val sendAt: Long = 0, val parts: Int = 1, val okParts: Int = 0, val attempts: Int = 0,
    val error: String = "", val updated: Long = 0
)

@Entity(tableName = "replies")
data class Reply(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val phone: String,
    val text: String,
    val time: Long,
    val handled: Boolean = false
)

@Dao
interface AppDao {
    @Query("SELECT * FROM orders ORDER BY id") fun orders(): Flow<List<Order>>
    @Query("SELECT * FROM orders") suspend fun ordersNow(): List<Order>
    @Query("SELECT * FROM orders WHERE id = :id") suspend fun get(id: Long): Order?
    @Insert suspend fun insertOrders(l: List<Order>)
    @Update suspend fun updateOrder(o: Order)
    @Query("DELETE FROM orders WHERE id = :id") suspend fun deleteOrder(id: Long)

    /** لغوِ یک‌مرحله‌ای و تکرارشدنی: فقط اگر هنوز «ثبت‌شده» باشد تغییر می‌کند؛ بار دوم هیچ کاری نمی‌کند (۰ ردیف). ردیف جدید هرگز ساخته نمی‌شود. */
    @Query("UPDATE orders SET registered = 0, cancelled = 1, followDate = :today, nextDate = '' WHERE id = :id AND registered = 1")
    suspend fun cancelRegistered(id: Long, today: String): Int
    @Query("DELETE FROM orders") suspend fun clearOrders()
    @Query("DELETE FROM orders WHERE registered = 1") suspend fun clearRegisteredOrders()
    @Query("SELECT * FROM staff ORDER BY name") fun staff(): Flow<List<Staff>>
    @Query("SELECT * FROM staff") suspend fun staffNow(): List<Staff>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveStaff(s: Staff)
    @Query("DELETE FROM staff WHERE name = :name") suspend fun deleteStaff(name: String)
    @Query("DELETE FROM staff") suspend fun clearStaff()
    @Query("UPDATE orders SET code = :code WHERE id = :id") suspend fun setCode(id: Long, code: String)
    @Query("UPDATE orders SET code = :newCode WHERE registered = 1 AND code = :old") suspend fun replaceCode(old: String, newCode: String)
    @Query("SELECT * FROM replies") suspend fun repliesNow(): List<Reply>
    @Query("DELETE FROM replies") suspend fun clearReplies()

    // به‌روزرسانی‌های تک‌ستونی تا ردیف قدیمی روی تغییرات تازه نوشته نشود
    @Query("UPDATE orders SET staffSmsSent = 1 WHERE id = :id") suspend fun markStaffSent(id: Long)
    @Query("UPDATE orders SET followDate = :today WHERE id = :id") suspend fun touch(id: Long, today: String)
    @Query("UPDATE orders SET notes = :text, followDate = :today WHERE id = :id") suspend fun setReply(id: Long, text: String, today: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addCommand(c: Command): Long
    @Update suspend fun updateCommand(c: Command)
    @Query("SELECT * FROM commands WHERE id = :id") suspend fun command(id: Long): Command?
    @Query("SELECT * FROM commands WHERE status = 'NEW' ORDER BY id") suspend fun newCommands(): List<Command>
    @Query("SELECT * FROM commands WHERE status = 'WAIT' AND time > :since ORDER BY id DESC LIMIT 1") suspend fun waiting(since: Long): Command?
    @Query("SELECT COUNT(*) FROM commands WHERE status = 'DONE' AND intent IN ('cancel','register') AND time > :since") suspend fun recentChanges(since: Long): Int
    @Query("SELECT COUNT(*) FROM commands WHERE text = :text AND time > :since AND id != :id AND status = 'DONE'") suspend fun similar(text: String, since: Long, id: Long): Int
    @Query("SELECT * FROM commands ORDER BY id DESC LIMIT 30") fun commands(): Flow<List<Command>>

    @Insert suspend fun addTask(t: CallTask): Long
    @Update suspend fun updateTask(t: CallTask)
    @Query("SELECT * FROM call_tasks ORDER BY id DESC") fun tasks(): Flow<List<CallTask>>
    @Query("SELECT * FROM call_tasks ORDER BY id DESC") suspend fun tasksNow(): List<CallTask>
    @Query("DELETE FROM call_tasks") suspend fun clearTasks()

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addSms(o: Outbox): Long
    @Query("SELECT * FROM outbox ORDER BY id DESC LIMIT 500") fun outbox(): Flow<List<Outbox>>
    @Query("SELECT * FROM outbox WHERE id = :id") suspend fun sms(id: Long): Outbox?
    @Query("SELECT * FROM outbox WHERE status = 'QUEUED' AND sendAt <= :now ORDER BY CASE kind WHEN 'REPORT' THEN 0 WHEN 'STAFF_CANCEL' THEN 1 ELSE 2 END, sendAt, id LIMIT 1") suspend fun nextSms(now: Long): Outbox?
    @Query("SELECT MIN(sendAt) FROM outbox WHERE status = 'QUEUED'") suspend fun nextAt(): Long?
    @Query("UPDATE outbox SET status = 'SENDING', parts = :parts, okParts = 0, attempts = attempts + 1, updated = :now WHERE id = :id AND status = 'QUEUED'") suspend fun claim(id: Long, parts: Int, now: Long): Int
    @Query("UPDATE outbox SET okParts = okParts + 1 WHERE id = :id AND attempts = :attempt AND status IN ('SENDING','UNKNOWN')") suspend fun partOk(id: Long, attempt: Int): Int
    @Query("UPDATE outbox SET status = 'SENT', updated = :now WHERE id = :id AND status IN ('SENDING','UNKNOWN') AND okParts >= parts") suspend fun finishSms(id: Long, now: Long): Int
    @Query("UPDATE outbox SET status = :status, error = :error, sendAt = :sendAt, updated = :now WHERE id = :id") suspend fun setSms(id: Long, status: String, error: String, sendAt: Long, now: Long)
    @Query("UPDATE outbox SET status = :to WHERE id = :id AND status = :from") suspend fun move(id: Long, from: String, to: String): Int
    @Query("UPDATE outbox SET status = 'UNKNOWN' WHERE status = 'SENDING' AND updated < :before") suspend fun expireSending(before: Long)
    @Query("SELECT COALESCE(SUM(parts),0) FROM outbox WHERE updated > :since AND status IN ('SENDING','SENT','FAILED','UNKNOWN')") suspend fun partsSince(since: Long): Int
    @Query("SELECT COUNT(*) FROM outbox WHERE orderId = :orderId AND kind = 'STAFF_DAY' AND guard = :guard AND status != 'SENT'") suspend fun staffPending(orderId: Long, guard: String): Int
    @Query("SELECT * FROM replies ORDER BY time DESC") fun replies(): Flow<List<Reply>>
    @Insert suspend fun insertReply(r: Reply)
    @Query("UPDATE replies SET handled = 1 WHERE id = :id") suspend fun handleReply(id: Long)
}

@Database(entities = [Order::class, Reply::class, Staff::class, Command::class, CallTask::class, Outbox::class, Account::class, Entry::class], version = 9, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao
    abstract fun ledger(): LedgerDao

    companion object {
        @Volatile private var inst: AppDb? = null
        fun get(c: Context): AppDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(c.applicationContext, AppDb::class.java, "entekhab.db")
                .addMigrations(object : Migration(1, 2) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE orders ADD COLUMN time TEXT NOT NULL DEFAULT ''")
                    }
                }, object : Migration(2, 3) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE orders ADD COLUMN code TEXT NOT NULL DEFAULT ''")
                        db.execSQL("ALTER TABLE orders ADD COLUMN account INTEGER NOT NULL DEFAULT 0")
                        db.execSQL("ALTER TABLE orders ADD COLUMN received TEXT NOT NULL DEFAULT ''")
                    }
                }, object : Migration(3, 4) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE orders ADD COLUMN cancelled INTEGER NOT NULL DEFAULT 0")
                    }
                }, object : Migration(4, 5) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE orders ADD COLUMN staffSmsSent INTEGER NOT NULL DEFAULT 0")
                        db.execSQL("CREATE TABLE IF NOT EXISTS staff (name TEXT NOT NULL PRIMARY KEY, phone TEXT NOT NULL)")
                    }
                }, object : Migration(5, 6) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        // فقط افزودنی؛ پرسنل قبلی تیک یادآوری روشن می‌گیرند تا رفتار قبلی حفظ شود
                        db.execSQL("ALTER TABLE staff ADD COLUMN firstName TEXT NOT NULL DEFAULT ''")
                        db.execSQL("ALTER TABLE staff ADD COLUMN lastName TEXT NOT NULL DEFAULT ''")
                        db.execSQL("ALTER TABLE staff ADD COLUMN active INTEGER NOT NULL DEFAULT 1")
                        db.execSQL("ALTER TABLE staff ADD COLUMN remind INTEGER NOT NULL DEFAULT 1")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `commands` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dedupe` TEXT NOT NULL, `text` TEXT NOT NULL, `time` INTEGER NOT NULL, `status` TEXT NOT NULL, `intent` TEXT NOT NULL, `data` TEXT NOT NULL, `result` TEXT NOT NULL)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_commands_dedupe` ON `commands` (`dedupe`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `call_tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `phone` TEXT NOT NULL, `customer` TEXT NOT NULL, `note` TEXT NOT NULL, `urgent` INTEGER NOT NULL, `status` TEXT NOT NULL, `result` TEXT NOT NULL, `created` INTEGER NOT NULL, `calledAt` INTEGER NOT NULL, `doneAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `outbox` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `phone` TEXT NOT NULL, `name` TEXT NOT NULL, `text` TEXT NOT NULL, `kind` TEXT NOT NULL, `status` TEXT NOT NULL, `dedupe` TEXT NOT NULL, `orderId` INTEGER NOT NULL, `guard` TEXT NOT NULL, `mark` TEXT NOT NULL, `sendAt` INTEGER NOT NULL, `parts` INTEGER NOT NULL, `okParts` INTEGER NOT NULL, `attempts` INTEGER NOT NULL, `error` TEXT NOT NULL, `updated` INTEGER NOT NULL)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_outbox_dedupe` ON `outbox` (`dedupe`)")
                    }
                }, object : Migration(6, 7) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `ledger_people` (`name` TEXT NOT NULL, `kind` TEXT NOT NULL, `percent` INTEGER NOT NULL, PRIMARY KEY(`name`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `ledger_rows` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `person` TEXT NOT NULL, `kind` TEXT NOT NULL, `date` TEXT NOT NULL, `month` TEXT NOT NULL, `customer` TEXT NOT NULL, `address` TEXT NOT NULL, `amount` INTEGER NOT NULL, `commission` INTEGER NOT NULL, `percent` INTEGER NOT NULL, `mobile` TEXT NOT NULL, `landline` TEXT NOT NULL, `note` TEXT NOT NULL, `link` TEXT NOT NULL, `imported` INTEGER NOT NULL)")
                    }
                }, object : Migration(7, 8) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE ledger_rows ADD COLUMN color INTEGER NOT NULL DEFAULT 0")
                    }
                }, object : Migration(8, 9) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE staff ADD COLUMN acctMsg INTEGER NOT NULL DEFAULT 0")
                        db.execSQL("ALTER TABLE staff ADD COLUMN trackCode TEXT NOT NULL DEFAULT ''")
                    }
                })
                .addCallback(object : RoomDatabase.Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        // «حساب» ثبت‌شده‌ها همیشه ۲۵٪ مبلغ است مگر اینکه عدد دیگری نوشته شود؛ خالی (صفر) خودکار پر می‌شود
                        db.execSQL("CREATE TRIGGER IF NOT EXISTS enik_account_ins AFTER INSERT ON orders WHEN NEW.registered = 1 AND NEW.account = 0 AND NEW.amount > 0 BEGIN UPDATE orders SET account = NEW.amount / 4 WHERE id = NEW.id; END")
                        db.execSQL("CREATE TRIGGER IF NOT EXISTS enik_account_upd AFTER UPDATE OF amount, account, registered ON orders WHEN NEW.registered = 1 AND NEW.account = 0 AND NEW.amount > 0 BEGIN UPDATE orders SET account = NEW.amount / 4 WHERE id = NEW.id; END")
                        db.execSQL("UPDATE orders SET account = amount / 4 WHERE registered = 1 AND account = 0 AND amount > 0")
                        // همگام‌سازی دوطرفهٔ مبلغ: سفارش ثبت‌شده ⇄ ردیف «کار» همان سفارش در حساب پرسنل.
                        // کلید ردیف خودکار حساب «o|شناسه‌سفارش|تاریخ|» است؛ فقط ردیفِ همان تاریخِ فعلی سفارش و فقط وقتی
                        // یک ردیف دارد عوض می‌شود (سفارش دو نفره که مبلغ‌هایشان جداست دست نمی‌خورد). WHEN مانع دور باطل می‌شود.
                        fun dk(t: String) = "(CAST(substr($t.month, instr($t.month, ' ') + 1) AS INTEGER) * 10000 + (CASE substr($t.month, 1, instr($t.month, ' ') - 1) " +
                            MONTHS.mapIndexed { i, m -> "WHEN '$m' THEN ${(i + 1) * 100}" }.joinToString(" ") + " END) + CAST($t.day AS INTEGER))"
                        db.execSQL("CREATE TRIGGER IF NOT EXISTS enik_sync_o2l AFTER UPDATE OF amount ON orders WHEN NEW.amount != OLD.amount BEGIN " +
                            "UPDATE ledger_rows SET commission = CASE WHEN commission = amount * percent / 100 THEN NEW.amount * percent / 100 ELSE commission END, amount = NEW.amount " +
                            "WHERE kind = 'JOB' AND link = 'o|' || NEW.id || '|' || ${dk("NEW")} || '|' " +
                            "AND (SELECT COUNT(*) FROM ledger_rows x WHERE x.kind = 'JOB' AND x.link = ledger_rows.link) = 1; END")
                        db.execSQL("CREATE TRIGGER IF NOT EXISTS enik_sync_l2o AFTER UPDATE OF amount ON ledger_rows WHEN NEW.kind = 'JOB' AND NEW.link LIKE 'o|%' AND NEW.amount != OLD.amount BEGIN " +
                            "UPDATE orders SET account = CASE WHEN account = amount / 4 THEN NEW.amount / 4 ELSE account END, amount = NEW.amount " +
                            "WHERE id = CAST(substr(NEW.link, 3, instr(substr(NEW.link, 3), '|') - 1) AS INTEGER) " +
                            "AND ${dk("orders")} = CAST(substr(NEW.link, instr(substr(NEW.link, 3), '|') + 3, 8) AS INTEGER) " +
                            "AND (SELECT COUNT(*) FROM ledger_rows x WHERE x.kind = 'JOB' AND x.link = NEW.link) = 1; END")
                    }
                })
                .build().also { inst = it }
        }
    }
}
