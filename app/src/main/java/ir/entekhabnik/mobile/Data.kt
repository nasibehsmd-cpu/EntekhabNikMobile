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
    @PrimaryKey val name: String,
    val phone: String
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
    @Query("SELECT * FROM replies ORDER BY time DESC") fun replies(): Flow<List<Reply>>
    @Insert suspend fun insertReply(r: Reply)
    @Query("UPDATE replies SET handled = 1 WHERE id = :id") suspend fun handleReply(id: Long)
}

@Database(entities = [Order::class, Reply::class, Staff::class], version = 5, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao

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
                })
                .build().also { inst = it }
        }
    }
}
