package com.josephlteif.pocketledger

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.josephlteif.pocketledger.shared.BalanceMovement
import com.josephlteif.pocketledger.shared.LedgerBalances

@Entity
data class LedgerAccount(
    @PrimaryKey val id: String,
    val name: String,
    val currency: String,
    val openingMinor: Long,
    @ColumnInfo(defaultValue = "cash") val type: String = "cash",
    @ColumnInfo(defaultValue = "1") val includeInTotals: Boolean = true,
    @ColumnInfo(defaultValue = "0") val isArchived: Boolean = false,
    val metalType: String? = null,
    val metalUnit: String? = null,
    val metalQuantity: String? = null,
    val metalSpotMinor: Long? = null,
)

@Entity(
    foreignKeys = [ForeignKey(
        entity = LedgerAccount::class,
        parentColumns = ["id"],
        childColumns = ["accountId"],
    )],
    indices = [Index("accountId")],
)
data class LedgerEntry(
    @PrimaryKey val id: String,
    val accountId: String,
    val amountMinor: Long,
    val isExpense: Boolean,
    val note: String,
    val createdAt: Long,
    @ColumnInfo(defaultValue = "0") val isTransfer: Boolean = false,
    val categoryId: String? = null,
    val transactionId: String? = null,
    val loanId: String? = null,
    val savingsGoalId: String? = null,
    val assetTradeId: String? = null,
)

@Entity
data class LedgerCategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val parentId: String? = null,
    @ColumnInfo(defaultValue = "1") val includeInTotals: Boolean = true,
    @ColumnInfo(defaultValue = "0") val isArchived: Boolean = false,
)

@Entity
data class LedgerBudgetEntity(
    @PrimaryKey val id: String,
    val categoryId: String,
    val currency: String,
    val limitMinor: Long,
    @ColumnInfo(defaultValue = "0") val rollover: Boolean = false,
    @ColumnInfo(defaultValue = "0") val startMonth: Int = 0,
    val endMonth: Int? = null,
)

@Entity(primaryKeys = ["budgetId", "month"])
data class LedgerBudgetMonthEntity(
    val budgetId: String,
    val month: Int,
    val categoryPath: String,
    val currency: String,
    val spentMinor: Long,
    val allowanceMinor: Long,
    val limitMinor: Long?,
)

@Entity(primaryKeys = ["budgetId", "month"])
data class LedgerBudgetLimitEntity(
    val budgetId: String,
    val month: Int,
    val limitMinor: Long,
)

@Entity(
    foreignKeys = [ForeignKey(
        entity = LedgerEntry::class, parentColumns = ["id"], childColumns = ["entryId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("entryId")],
)
data class LedgerReceiptEntity(
    @PrimaryKey val id: String,
    val entryId: String,
    val fileName: String,
    val mimeType: String,
    val bytes: ByteArray,
)

@Entity
data class LedgerArchiveEntity(
    @PrimaryKey val id: Int = 1,
    val json: String,
)

@Entity
data class LedgerLoanEntity(
    @PrimaryKey val id: String,
    val personName: String,
    val currency: String,
    val isLent: Boolean,
    val principalMinor: Long,
    val settledMinor: Long,
)

@Entity
data class LedgerExchangeRateEntity(
    @PrimaryKey val id: String,
    val baseCurrency: String,
    val quoteCurrency: String,
    val rateText: String,
)

@Entity
data class LedgerSavingsGoalEntity(
    @PrimaryKey val id: String,
    val name: String,
    val currency: String,
    val targetMinor: Long,
    val savedMinor: Long,
)

@Entity
data class LedgerScheduleEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val amountMinor: Long,
    val isExpense: Boolean,
    val note: String,
    val frequency: String,
    val nextYear: Int,
    val nextMonth: Int,
    val nextDay: Int,
    val isEnabled: Boolean = true,
)

@Entity
data class LedgerTemplateEntity(
    @PrimaryKey val id: String,
    val name: String,
    val accountId: String,
    val amountMinor: Long,
    val isExpense: Boolean,
    val note: String,
)

@Entity
data class LedgerLoanContactEntity(
    @PrimaryKey val id: String,
    val name: String,
)

@Dao
interface LedgerDao {
    @Query("SELECT * FROM LedgerAccount ORDER BY rowid")
    suspend fun accounts(): List<LedgerAccount>

    @Query("SELECT * FROM LedgerEntry ORDER BY rowid DESC")
    suspend fun entries(): List<LedgerEntry>

    @Query("SELECT * FROM LedgerCategoryEntity ORDER BY rowid")
    suspend fun categories(): List<LedgerCategoryEntity>

    @Query("SELECT * FROM LedgerBudgetEntity ORDER BY rowid")
    suspend fun budgets(): List<LedgerBudgetEntity>

    @Query("SELECT * FROM LedgerLoanEntity ORDER BY rowid")
    suspend fun loans(): List<LedgerLoanEntity>

    @Query("SELECT * FROM LedgerExchangeRateEntity ORDER BY rowid")
    suspend fun exchangeRates(): List<LedgerExchangeRateEntity>

    @Query("SELECT * FROM LedgerSavingsGoalEntity ORDER BY rowid")
    suspend fun savingsGoals(): List<LedgerSavingsGoalEntity>

    @Query("SELECT * FROM LedgerScheduleEntity ORDER BY rowid")
    suspend fun schedules(): List<LedgerScheduleEntity>

    @Query("SELECT * FROM LedgerTemplateEntity ORDER BY rowid")
    suspend fun templates(): List<LedgerTemplateEntity>

    @Query("SELECT * FROM LedgerLoanContactEntity ORDER BY rowid")
    suspend fun loanContacts(): List<LedgerLoanContactEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertAccountsIgnore(accounts: List<LedgerAccount>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertCategoriesIgnore(categories: List<LedgerCategoryEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertEntriesIgnore(entries: List<LedgerEntry>)

    @Insert suspend fun insert(account: LedgerAccount)
    @Update suspend fun update(account: LedgerAccount)
    @Insert suspend fun insert(entry: LedgerEntry)
    @Insert suspend fun insertAll(entries: List<LedgerEntry>)
    @Update suspend fun update(entry: LedgerEntry)
    @Delete suspend fun delete(entry: LedgerEntry)

    @Insert suspend fun insert(category: LedgerCategoryEntity)
    @Update suspend fun update(category: LedgerCategoryEntity)
    @Delete suspend fun delete(category: LedgerCategoryEntity)

    @Query("SELECT * FROM LedgerBudgetMonthEntity")
    suspend fun budgetHistory(): List<LedgerBudgetMonthEntity>
    @Insert suspend fun insert(month: LedgerBudgetMonthEntity)

    @Query("SELECT * FROM LedgerBudgetLimitEntity")
    suspend fun budgetLimits(): List<LedgerBudgetLimitEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(limit: LedgerBudgetLimitEntity)
    @Update suspend fun update(budget: LedgerBudgetEntity)

    @Query("SELECT * FROM LedgerReceiptEntity")
    suspend fun receipts(): List<LedgerReceiptEntity>
    @Insert suspend fun insert(receipt: LedgerReceiptEntity)
    @Delete suspend fun delete(receipt: LedgerReceiptEntity)

    @Query("SELECT * FROM LedgerArchiveEntity WHERE id = 1")
    suspend fun archive(): LedgerArchiveEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(archive: LedgerArchiveEntity)

    @Insert suspend fun insert(budget: LedgerBudgetEntity)
    @Delete suspend fun delete(budget: LedgerBudgetEntity)

    @Insert suspend fun insert(loan: LedgerLoanEntity)
    @Update suspend fun update(loan: LedgerLoanEntity)
    @Delete suspend fun delete(loan: LedgerLoanEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(rate: LedgerExchangeRateEntity)
    @Delete suspend fun delete(rate: LedgerExchangeRateEntity)

    @Insert suspend fun insert(goal: LedgerSavingsGoalEntity)
    @Update suspend fun update(goal: LedgerSavingsGoalEntity)
    @Delete suspend fun delete(goal: LedgerSavingsGoalEntity)

    @Insert suspend fun insert(schedule: LedgerScheduleEntity)
    @Update suspend fun update(schedule: LedgerScheduleEntity)
    @Delete suspend fun delete(schedule: LedgerScheduleEntity)

    @Insert suspend fun insert(template: LedgerTemplateEntity)
    @Update suspend fun update(template: LedgerTemplateEntity)
    @Delete suspend fun delete(template: LedgerTemplateEntity)

    @Insert suspend fun insert(contact: LedgerLoanContactEntity)
    @Delete suspend fun delete(contact: LedgerLoanContactEntity)
}

@Database(
    entities = [
        LedgerBudgetLimitEntity::class,
        LedgerBudgetMonthEntity::class,
        LedgerReceiptEntity::class,
        LedgerArchiveEntity::class,
        LedgerAccount::class,
        LedgerEntry::class,
        LedgerCategoryEntity::class,
        LedgerBudgetEntity::class,
        LedgerLoanEntity::class,
        LedgerExchangeRateEntity::class,
        LedgerSavingsGoalEntity::class,
        LedgerScheduleEntity::class,
        LedgerTemplateEntity::class,
        LedgerLoanContactEntity::class,
    ],
    version = 6,
)
abstract class LedgerDatabase : RoomDatabase() {
    abstract fun ledger(): LedgerDao
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE LedgerAccount ADD COLUMN type TEXT NOT NULL DEFAULT 'cash'")
        db.execSQL("ALTER TABLE LedgerAccount ADD COLUMN includeInTotals INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE LedgerAccount ADD COLUMN isArchived INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE LedgerEntry ADD COLUMN isTransfer INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE LedgerEntry ADD COLUMN categoryId TEXT")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `LedgerCategoryEntity` (
                `id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `parentId` TEXT,
                `includeInTotals` INTEGER NOT NULL DEFAULT 1,
                `isArchived` INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(`id`)
            )""",
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `LedgerBudgetEntity` (
                `id` TEXT NOT NULL,
                `categoryId` TEXT NOT NULL,
                `currency` TEXT NOT NULL,
                `limitMinor` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )""",
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `LedgerLoanEntity` (
                `id` TEXT NOT NULL,
                `personName` TEXT NOT NULL,
                `currency` TEXT NOT NULL,
                `isLent` INTEGER NOT NULL,
                `principalMinor` INTEGER NOT NULL,
                `settledMinor` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )""",
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `LedgerExchangeRateEntity` (
                `id` TEXT NOT NULL,
                `baseCurrency` TEXT NOT NULL,
                `quoteCurrency` TEXT NOT NULL,
                `rateText` TEXT NOT NULL,
                PRIMARY KEY(`id`)
            )""",
        )
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `LedgerSavingsGoalEntity` (
                `id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `currency` TEXT NOT NULL,
                `targetMinor` INTEGER NOT NULL,
                `savedMinor` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )""",
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `LedgerScheduleEntity` (
                `id` TEXT NOT NULL,
                `accountId` TEXT NOT NULL,
                `amountMinor` INTEGER NOT NULL,
                `isExpense` INTEGER NOT NULL,
                `note` TEXT NOT NULL,
                `frequency` TEXT NOT NULL,
                `nextYear` INTEGER NOT NULL,
                `nextMonth` INTEGER NOT NULL,
                `nextDay` INTEGER NOT NULL,
                `isEnabled` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )""",
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `LedgerTemplateEntity` (
                `id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `accountId` TEXT NOT NULL,
                `amountMinor` INTEGER NOT NULL,
                `isExpense` INTEGER NOT NULL,
                `note` TEXT NOT NULL,
                PRIMARY KEY(`id`)
            )""",
        )
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE LedgerAccount ADD COLUMN metalType TEXT")
        db.execSQL("ALTER TABLE LedgerAccount ADD COLUMN metalUnit TEXT")
        db.execSQL("ALTER TABLE LedgerAccount ADD COLUMN metalQuantity TEXT")
        db.execSQL("ALTER TABLE LedgerAccount ADD COLUMN metalSpotMinor INTEGER")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS `LedgerLoanContactEntity` (
                `id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                PRIMARY KEY(`id`)
            )""",
        )
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE LedgerEntry ADD COLUMN transactionId TEXT")
        db.execSQL("ALTER TABLE LedgerEntry ADD COLUMN loanId TEXT")
        db.execSQL("ALTER TABLE LedgerEntry ADD COLUMN savingsGoalId TEXT")
        db.execSQL("ALTER TABLE LedgerEntry ADD COLUMN assetTradeId TEXT")
        db.execSQL("ALTER TABLE LedgerBudgetEntity ADD COLUMN rollover INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE LedgerBudgetEntity ADD COLUMN startMonth INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE LedgerBudgetEntity ADD COLUMN endMonth INTEGER")
        db.execSQL("""CREATE TABLE LedgerBudgetMonthEntity (
            budgetId TEXT NOT NULL, month INTEGER NOT NULL, categoryPath TEXT NOT NULL,
            currency TEXT NOT NULL, spentMinor INTEGER NOT NULL, allowanceMinor INTEGER NOT NULL,
            limitMinor INTEGER, PRIMARY KEY(budgetId, month))""")
        db.execSQL("""CREATE TABLE LedgerBudgetLimitEntity (
            budgetId TEXT NOT NULL, month INTEGER NOT NULL, limitMinor INTEGER NOT NULL,
            PRIMARY KEY(budgetId, month))""")
        db.execSQL("""CREATE TABLE LedgerReceiptEntity (
            id TEXT NOT NULL PRIMARY KEY, entryId TEXT NOT NULL, fileName TEXT NOT NULL,
            mimeType TEXT NOT NULL, bytes BLOB NOT NULL,
            FOREIGN KEY(entryId) REFERENCES LedgerEntry(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX index_LedgerReceiptEntity_entryId ON LedgerReceiptEntity(entryId)")
        db.execSQL("CREATE TABLE LedgerArchiveEntity (id INTEGER NOT NULL PRIMARY KEY, json TEXT NOT NULL)")
    }
}

data class LedgerSnapshot(
    val accounts: List<LedgerAccount>,
    val entries: List<LedgerEntry>,
    val categories: List<LedgerCategoryEntity> = emptyList(),
    val budgets: List<LedgerBudgetEntity> = emptyList(),
    val loans: List<LedgerLoanEntity> = emptyList(),
    val exchangeRates: List<LedgerExchangeRateEntity> = emptyList(),
    val savingsGoals: List<LedgerSavingsGoalEntity> = emptyList(),
    val schedules: List<LedgerScheduleEntity> = emptyList(),
    val templates: List<LedgerTemplateEntity> = emptyList(),
    val loanContacts: List<LedgerLoanContactEntity> = emptyList(),
    val budgetHistory: List<LedgerBudgetMonthEntity> = emptyList(),
    val budgetLimits: List<LedgerBudgetLimitEntity> = emptyList(),
    val receipts: List<LedgerReceiptEntity> = emptyList(),
    val archive: LedgerArchiveEntity? = null,
) {
    val balances = LedgerBalances.calculate(
        accounts.associate { it.id to it.openingMinor },
        entries.asReversed().map { BalanceMovement(it.accountId, it.amountMinor, it.isExpense) },
    )
}
