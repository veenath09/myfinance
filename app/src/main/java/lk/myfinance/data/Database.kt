package lk.myfinance.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface TxnDao {
    @Insert suspend fun insert(t: Txn): Long
    @Update suspend fun update(t: Txn)
    @Query("SELECT * FROM Txn WHERE id = :id") suspend fun get(id: Long): Txn?

    @Query("SELECT * FROM Txn WHERE status != 'REJECTED' ORDER BY occurredAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<Txn>>

    @Query("SELECT * FROM Txn WHERE status != 'REJECTED' AND occurredAt >= :from AND occurredAt < :to ORDER BY occurredAt DESC")
    fun observeBetween(from: Long, to: Long): Flow<List<Txn>>

    @Query("SELECT * FROM Txn WHERE status != 'REJECTED' AND occurredAt >= :from AND occurredAt < :to ORDER BY occurredAt DESC")
    suspend fun getBetween(from: Long, to: Long): List<Txn>

    @Query("SELECT * FROM Txn WHERE status = 'PENDING' ORDER BY occurredAt DESC")
    fun observePending(): Flow<List<Txn>>

    @Query("SELECT * FROM Txn WHERE occurredAt >= :since")
    suspend fun since(since: Long): List<Txn>

    @Query("SELECT * FROM Txn WHERE reference = :ref LIMIT 1")
    suspend fun byReference(ref: String): Txn?

    @Query("UPDATE Txn SET smsBody = NULL WHERE createdAt < :before AND smsBody IS NOT NULL")
    suspend fun clearSmsBodiesBefore(before: Long)

    @Query("SELECT * FROM Txn WHERE status != 'REJECTED' ORDER BY occurredAt DESC LIMIT 1000")
    fun observeAll(): Flow<List<Txn>>
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM Category ORDER BY sort, name") fun observeAll(): Flow<List<Category>>
    @Query("SELECT * FROM Category ORDER BY sort, name") suspend fun getAll(): List<Category>
    @Query("SELECT * FROM Category WHERE name = :name LIMIT 1") suspend fun byName(name: String): Category?
    @Insert suspend fun insertAll(c: List<Category>)
    @Insert suspend fun insert(c: Category): Long
}

@Dao
interface AccountDao {
    @Query("SELECT * FROM Account WHERE archived = 0 ORDER BY type, name") fun observeAll(): Flow<List<Account>>
    @Query("SELECT * FROM Account WHERE archived = 0") suspend fun getAll(): List<Account>
    @Query("SELECT * FROM Account WHERE id = :id") suspend fun get(id: Long): Account?
    @Query("SELECT * FROM Account WHERE last4 = :last4 AND archived = 0 LIMIT 1") suspend fun byLast4(last4: String): Account?
    @Query("SELECT * FROM Account WHERE type = 'CASH' AND archived = 0 LIMIT 1") suspend fun cashWallet(): Account?
    @Upsert suspend fun upsert(a: Account): Long
}

@Dao
interface MerchantRuleDao {
    @Query("SELECT * FROM MerchantRule WHERE merchantKey = :key") suspend fun get(key: String): MerchantRule?
    @Upsert suspend fun upsert(r: MerchantRule)
}

@Dao
interface LimitDao {
    @Query("SELECT * FROM SpendLimit ORDER BY strength DESC, name") fun observeAll(): Flow<List<SpendLimit>>
    @Query("SELECT * FROM SpendLimit WHERE active = 1") suspend fun getActive(): List<SpendLimit>
    @Query("SELECT * FROM SpendLimit WHERE id = :id") suspend fun get(id: Long): SpendLimit?
    @Insert suspend fun insert(l: SpendLimit): Long
    @Update suspend fun update(l: SpendLimit)
    @Delete suspend fun delete(l: SpendLimit)

    @Query("SELECT * FROM PendingLimitChange") fun observePending(): Flow<List<PendingLimitChange>>
    @Query("SELECT * FROM PendingLimitChange WHERE effectiveAt <= :now") suspend fun duePending(now: Long): List<PendingLimitChange>
    @Upsert suspend fun upsertPending(p: PendingLimitChange)
    @Query("DELETE FROM PendingLimitChange WHERE limitId = :limitId") suspend fun deletePending(limitId: Long)
}

@Dao
interface LimitEventDao {
    @Insert suspend fun insert(e: LimitEvent): Long
    @Query("SELECT * FROM LimitEvent ORDER BY at DESC LIMIT 100") fun observeRecent(): Flow<List<LimitEvent>>
    @Query("SELECT COUNT(*) FROM LimitEvent WHERE limitId = :limitId AND kind = :kind AND threshold = :threshold AND at >= :since")
    suspend fun countSince(limitId: Long, kind: LimitEventKind, threshold: Int, since: Long): Int

    /** Transactions that broke a FIRM or HARD limit: confirming them asks for a reason. */
    @Query("SELECT DISTINCT e.txnId FROM LimitEvent e JOIN SpendLimit l ON l.id = e.limitId WHERE e.kind = 'BREACH' AND l.strength != 'SOFT' AND e.txnId IS NOT NULL")
    fun observeReasonNeeded(): Flow<List<Long>>

    @Query("SELECT DISTINCT limitId FROM LimitEvent WHERE kind = 'BREACH' AND txnId = :txnId")
    suspend fun breachedLimitsFor(txnId: Long): List<Long>

    @Query("UPDATE LimitEvent SET txnId = NULL, reason = 'confirmed with reason' WHERE kind = 'BREACH' AND txnId = :txnId")
    suspend fun detachBreaches(txnId: Long)
}

@Dao
interface IncomeDao {
    @Query("SELECT * FROM IncomeSource WHERE active = 1 ORDER BY expectedDay") fun observeAll(): Flow<List<IncomeSource>>
    @Query("SELECT * FROM IncomeSource WHERE active = 1") suspend fun getAll(): List<IncomeSource>
    @Upsert suspend fun upsert(i: IncomeSource): Long
    @Delete suspend fun delete(i: IncomeSource)
}

@Dao
interface BudgetDao {
    @Query("SELECT * FROM BudgetLine WHERE month = :month") fun observeMonth(month: Int): Flow<List<BudgetLine>>
    @Query("SELECT * FROM BudgetLine WHERE month = :month") suspend fun getMonth(month: Int): List<BudgetLine>
    @Query("SELECT MAX(month) FROM BudgetLine WHERE month < :month") suspend fun latestBefore(month: Int): Int?
    @Upsert suspend fun upsert(lines: List<BudgetLine>)
    @Query("DELETE FROM BudgetLine WHERE month = :month AND categoryId = :categoryId") suspend fun delete(month: Int, categoryId: Long)
}

@Dao
interface GoalDao {
    @Query("SELECT * FROM SavingsGoal ORDER BY deadlineDay IS NULL, deadlineDay") fun observeAll(): Flow<List<SavingsGoal>>
    @Upsert suspend fun upsert(g: SavingsGoal): Long
    @Delete suspend fun delete(g: SavingsGoal)
}

@Dao
interface PlanDao {
    @Query("SELECT * FROM `Plan` ORDER BY dueDay") fun observeAll(): Flow<List<Plan>>
    @Query("SELECT * FROM `Plan` ORDER BY dueDay") suspend fun getAll(): List<Plan>
    @Upsert suspend fun upsert(p: Plan): Long
    @Delete suspend fun delete(p: Plan)
}

@Dao
interface UnparsedDao {
    @Query("SELECT * FROM UnparsedSms ORDER BY receivedAt DESC") fun observeAll(): Flow<List<UnparsedSms>>
    @Query("SELECT COUNT(*) FROM UnparsedSms WHERE sender = :sender AND body = :body") suspend fun count(sender: String, body: String): Int
    @Insert suspend fun insert(u: UnparsedSms)
    @Delete suspend fun delete(u: UnparsedSms)
}

@Dao
interface MerchantGroupDao {
    @Query("SELECT * FROM MerchantGroup ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<MerchantGroup>>
    @Upsert suspend fun upsert(g: MerchantGroup): Long
    @Delete suspend fun delete(g: MerchantGroup)
}

/** v1 → v2: adds merchant groups. Nothing existing changes. */
val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `MerchantGroup` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `members` TEXT NOT NULL)")
    }
}

/** v2 → v3: an income can be moved to another finance month. Existing rows keep null (their own month). */
val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `Txn` ADD COLUMN `financeMonth` INTEGER")
    }
}

@Database(
    entities = [
        Account::class, Category::class, Txn::class, UnparsedSms::class, MerchantRule::class,
        SpendLimit::class, PendingLimitChange::class, LimitEvent::class, IncomeSource::class,
        BudgetLine::class, SavingsGoal::class, Plan::class, MerchantGroup::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun txns(): TxnDao
    abstract fun categories(): CategoryDao
    abstract fun accounts(): AccountDao
    abstract fun merchantRules(): MerchantRuleDao
    abstract fun limits(): LimitDao
    abstract fun limitEvents(): LimitEventDao
    abstract fun income(): IncomeDao
    abstract fun budget(): BudgetDao
    abstract fun goals(): GoalDao
    abstract fun plans(): PlanDao
    abstract fun unparsed(): UnparsedDao
    abstract fun groups(): MerchantGroupDao

    companion object {
        /** Encrypted with SQLCipher (AES-256); the passphrase comes from [lk.myfinance.security.DbKey]. */
        fun build(context: Context): AppDatabase {
            System.loadLibrary("sqlcipher")
            val factory = net.zetetic.database.sqlcipher.SupportOpenHelperFactory(lk.myfinance.security.DbKey.passphrase(context))
            return Room.databaseBuilder(context, AppDatabase::class.java, "myfinance.db").openHelperFactory(factory).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
        }

        val DEFAULT_CATEGORIES = listOf(
            Category(name = "Rent", isNeed = true, defaultKind = BudgetKind.FIXED, sort = 1),
            Category(name = "Savings", defaultKind = BudgetKind.SAVINGS, sort = 2),
            Category(name = "Groceries", isNeed = true, sort = 3),
            Category(name = "Food & Dining", sort = 4),
            Category(name = "Transport", isNeed = true, sort = 5),
            Category(name = "Bills & Utilities", isNeed = true, defaultKind = BudgetKind.FIXED, sort = 6),
            Category(name = "Subscriptions", sort = 7),
            Category(name = "Shopping", sort = 8),
            Category(name = "Health", isNeed = true, sort = 9),
            Category(name = "Entertainment", sort = 10),
            Category(name = "Travel", sort = 11),
            Category(name = "Education", isNeed = true, sort = 12),
            Category(name = "EMI/Loans", isNeed = true, defaultKind = BudgetKind.FIXED, sort = 13),
            Category(name = "Insurance", isNeed = true, defaultKind = BudgetKind.FIXED, sort = 14),
            Category(name = "Other", sort = 20),
            Category(name = "Income", isIncome = true, sort = 30),
            Category(name = "Transfers", isTransfer = true, sort = 31),
            Category(name = "Cash withdrawal", isTransfer = true, sort = 32),
        )
    }
}
