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
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.josephlteif.pocketledger.shared.BalanceMovement
import com.josephlteif.pocketledger.shared.LedgerBalances
import kotlinx.coroutines.flow.Flow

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
    val physicalAssetSubtype: String? = null,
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
    @ColumnInfo(defaultValue = "tag") val systemImage: String = "tag",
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
    val contactId: String? = null,
    @ColumnInfo(defaultValue = "0") val hiddenFromPeople: Boolean = false,
    val note: String? = null,
    @ColumnInfo(defaultValue = "0") val startedAt: Long = 0L,
    val dueDate: Long? = null,
    @ColumnInfo(defaultValue = "cashMovement") val fundingMode: String = "cashMovement",
    val fundingAccountId: String? = null,
    val fundingTransactionId: String? = null,
    val legacyAccountId: String? = null,
    val resolvedAt: Long? = null,
)

@Entity(
    foreignKeys = [ForeignKey(
        entity = LedgerLoanEntity::class,
        parentColumns = ["id"],
        childColumns = ["loanId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("loanId")],
)
data class LedgerLoanPaymentEntity(
    @PrimaryKey val id: String,
    val loanId: String,
    val date: Long,
    val amountMinor: Long,
    val transactionId: String? = null,
    val settlementId: String? = null,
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
    val targetDate: Long? = null,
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
    val categoryId: String? = null,
    val monthlyDay: Int? = null,
    val monthlyRule: String? = null,
    val lastRunDate: Long? = null,
    val lastSkippedDate: Long? = null,
    val movementsJson: String? = null,
    @ColumnInfo(defaultValue = "0") val minuteOfDay: Int = 0,
    val reminderTiming: String? = null,
)

@Entity
data class LedgerTemplateEntity(
    @PrimaryKey val id: String,
    val name: String,
    val accountId: String,
    val amountMinor: Long,
    val isExpense: Boolean,
    val note: String,
    val categoryId: String? = null,
    val movementsJson: String? = null,
)

@Entity
data class LedgerLoanContactEntity(
    @PrimaryKey val id: String,
    val name: String,
)

@Entity(
    foreignKeys = [ForeignKey(
        entity = LedgerAccount::class,
        parentColumns = ["id"],
        childColumns = ["accountId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("accountId")],
)
data class LedgerMetalPurchaseEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val metal: String,
    val description: String,
    val date: Long,
    val enteredAt: Long,
    val quantity: String,
    val weightPerItem: String,
    val unit: String,
    val purity: String,
    val totalCostMinor: Long,
    val currency: String,
    val fundingTxId: String? = null,
)

@Entity(
    foreignKeys = [ForeignKey(
        entity = LedgerMetalPurchaseEntity::class,
        parentColumns = ["id"],
        childColumns = ["purchaseId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("purchaseId")],
)
data class LedgerMetalSaleEntity(
    @PrimaryKey val id: String,
    val purchaseId: String,
    val date: Long,
    val enteredAt: Long,
    val weightGrams: String,
    val proceedsMinor: Long,
    val costMinor: Long,
    val currency: String,
    val txIdsJson: String = "[]",
)

@Entity(primaryKeys = ["accountId", "metal"])
data class LedgerMetalPriceEntity(
    val accountId: String,
    val metal: String,
    val mode: String = "manual",
    val manualPricePerGram: String? = null,
    val asOf: Long? = null,
    @ColumnInfo(defaultValue = "0") val autoConsent: Boolean = false,
)

@Entity
data class LedgerMetalQuoteEntity(
    @PrimaryKey val metal: String,
    val usdPricePerTroyOunce: String,
    val fetchedAt: Long,
    @ColumnInfo(defaultValue = "'gold-api.com'") val sourceName: String = "gold-api.com",
)

@Entity(
    foreignKeys = [ForeignKey(
        entity = LedgerAccount::class,
        parentColumns = ["id"],
        childColumns = ["accountId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("accountId")],
)
data class LedgerInvestmentEntryEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val date: Long,
    val enteredAt: Long,
    val kind: String,
    val amountMinor: Long,
    val currency: String,
    val previousUnrealizedMinor: Long,
    val unrealizedReductionMinor: Long? = null,
    val saleCostBasisMinor: Long? = null,
    val saleProceedsMinor: Long? = null,
    val saleDestAccountId: String? = null,
    val txIdsJson: String = "[]",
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

    @Query("SELECT * FROM LedgerLoanPaymentEntity ORDER BY date DESC, rowid DESC")
    suspend fun loanPayments(): List<LedgerLoanPaymentEntity>

    @Query("SELECT * FROM LedgerMetalPurchaseEntity ORDER BY date DESC, rowid DESC")
    suspend fun metalPurchases(): List<LedgerMetalPurchaseEntity>

    @Query("SELECT * FROM LedgerMetalSaleEntity ORDER BY date DESC, rowid DESC")
    suspend fun metalSales(): List<LedgerMetalSaleEntity>

    @Query("SELECT * FROM LedgerMetalPriceEntity")
    suspend fun metalPrices(): List<LedgerMetalPriceEntity>

    @Query("SELECT * FROM LedgerMetalQuoteEntity ORDER BY metal")
    fun metalQuotesFlow(): Flow<List<LedgerMetalQuoteEntity>>

    @Query("SELECT * FROM LedgerMetalQuoteEntity ORDER BY metal")
    suspend fun metalQuotes(): List<LedgerMetalQuoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(quote: LedgerMetalQuoteEntity)

    @Query("SELECT * FROM LedgerInvestmentEntryEntity ORDER BY date ASC, enteredAt ASC, rowid ASC")
    suspend fun investmentEntries(): List<LedgerInvestmentEntryEntity>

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
    @Update suspend fun update(receipt: LedgerReceiptEntity)
    @Delete suspend fun delete(receipt: LedgerReceiptEntity)

    @Query("SELECT substr(json, :start, 262144) FROM LedgerArchiveEntity WHERE id = 1")
    suspend fun archivePart(start: Int): String?

    // A complete backup can exceed Android's SQLite cursor window. SQLite counts code points.
    @Transaction
    suspend fun archive(): LedgerArchiveEntity? {
        val json = StringBuilder()
        var start = 1
        while (true) {
            val part = archivePart(start) ?: return null
            json.append(part)
            val count = part.codePointCount(0, part.length)
            if (count < 262144) return LedgerArchiveEntity(json = json.toString())
            start += count
        }
    }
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
    @Update suspend fun update(contact: LedgerLoanContactEntity)
    @Delete suspend fun delete(contact: LedgerLoanContactEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(payment: LedgerLoanPaymentEntity)
    @Update suspend fun update(payment: LedgerLoanPaymentEntity)
    @Delete suspend fun delete(payment: LedgerLoanPaymentEntity)
    @Query("DELETE FROM LedgerLoanPaymentEntity WHERE settlementId = :settlementId")
    suspend fun deleteLoanPaymentsBySettlement(settlementId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(purchase: LedgerMetalPurchaseEntity)
    @Delete suspend fun delete(purchase: LedgerMetalPurchaseEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(sale: LedgerMetalSaleEntity)
    @Delete suspend fun delete(sale: LedgerMetalSaleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(price: LedgerMetalPriceEntity)
    @Delete suspend fun delete(price: LedgerMetalPriceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(entry: LedgerInvestmentEntryEntity)
    @Delete suspend fun delete(entry: LedgerInvestmentEntryEntity)

    @Query("DELETE FROM LedgerMetalSaleEntity") suspend fun clearMetalSales()
    @Query("DELETE FROM LedgerMetalPurchaseEntity") suspend fun clearMetalPurchases()
    @Query("DELETE FROM LedgerMetalPriceEntity") suspend fun clearMetalPrices()
    @Query("DELETE FROM LedgerMetalQuoteEntity") suspend fun clearMetalQuotes()
    @Query("DELETE FROM LedgerInvestmentEntryEntity") suspend fun clearInvestmentEntries()

    @Query("DELETE FROM LedgerAccount") suspend fun clearAccounts()
    @Query("DELETE FROM LedgerCategoryEntity") suspend fun clearCategories()
    @Query("DELETE FROM LedgerEntry") suspend fun clearEntries()
    @Query("DELETE FROM LedgerBudgetEntity") suspend fun clearBudgets()
    @Query("DELETE FROM LedgerBudgetLimitEntity") suspend fun clearBudgetLimits()
    @Query("DELETE FROM LedgerBudgetMonthEntity") suspend fun clearBudgetHistory()
    @Query("DELETE FROM LedgerLoanEntity") suspend fun clearLoans()
    @Query("DELETE FROM LedgerLoanPaymentEntity") suspend fun clearLoanPayments()
    @Query("DELETE FROM LedgerLoanContactEntity") suspend fun clearLoanContacts()
    @Query("DELETE FROM LedgerExchangeRateEntity") suspend fun clearExchangeRates()
    @Query("DELETE FROM LedgerSavingsGoalEntity") suspend fun clearSavingsGoals()
    @Query("DELETE FROM LedgerScheduleEntity") suspend fun clearSchedules()
    @Query("DELETE FROM LedgerTemplateEntity") suspend fun clearTemplates()
    @Query("DELETE FROM LedgerReceiptEntity") suspend fun clearReceipts()
    @Query("DELETE FROM LedgerArchiveEntity") suspend fun clearArchive()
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
        LedgerLoanPaymentEntity::class,
        LedgerExchangeRateEntity::class,
        LedgerSavingsGoalEntity::class,
        LedgerScheduleEntity::class,
        LedgerTemplateEntity::class,
        LedgerLoanContactEntity::class,
        LedgerMetalPurchaseEntity::class,
        LedgerMetalSaleEntity::class,
        LedgerMetalPriceEntity::class,
        LedgerMetalQuoteEntity::class,
        LedgerInvestmentEntryEntity::class,
    ],
    version = 10,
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

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE LedgerLoanEntity ADD COLUMN contactId TEXT")
        db.execSQL("ALTER TABLE LedgerLoanEntity ADD COLUMN hiddenFromPeople INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE LedgerLoanEntity ADD COLUMN note TEXT")
        db.execSQL("ALTER TABLE LedgerLoanEntity ADD COLUMN startedAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE LedgerLoanEntity ADD COLUMN dueDate INTEGER")
        db.execSQL("ALTER TABLE LedgerLoanEntity ADD COLUMN fundingMode TEXT NOT NULL DEFAULT 'cashMovement'")
        db.execSQL("ALTER TABLE LedgerLoanEntity ADD COLUMN fundingAccountId TEXT")
        db.execSQL("ALTER TABLE LedgerLoanEntity ADD COLUMN fundingTransactionId TEXT")
        db.execSQL("ALTER TABLE LedgerLoanEntity ADD COLUMN legacyAccountId TEXT")
        db.execSQL("ALTER TABLE LedgerLoanEntity ADD COLUMN resolvedAt INTEGER")
        db.execSQL("""CREATE TABLE LedgerLoanPaymentEntity (
            id TEXT NOT NULL PRIMARY KEY, loanId TEXT NOT NULL, date INTEGER NOT NULL,
            amountMinor INTEGER NOT NULL, transactionId TEXT, settlementId TEXT,
            FOREIGN KEY(loanId) REFERENCES LedgerLoanEntity(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX index_LedgerLoanPaymentEntity_loanId ON LedgerLoanPaymentEntity(loanId)")
        db.execSQL("ALTER TABLE LedgerSavingsGoalEntity ADD COLUMN targetDate INTEGER")
        db.execSQL("ALTER TABLE LedgerScheduleEntity ADD COLUMN categoryId TEXT")
        db.execSQL("ALTER TABLE LedgerScheduleEntity ADD COLUMN monthlyDay INTEGER")
        db.execSQL("ALTER TABLE LedgerScheduleEntity ADD COLUMN monthlyRule TEXT")
        db.execSQL("ALTER TABLE LedgerTemplateEntity ADD COLUMN categoryId TEXT")
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE LedgerAccount ADD COLUMN physicalAssetSubtype TEXT")
        db.execSQL("ALTER TABLE LedgerCategoryEntity ADD COLUMN systemImage TEXT NOT NULL DEFAULT 'tag'")
        db.execSQL("ALTER TABLE LedgerScheduleEntity ADD COLUMN lastRunDate INTEGER")
        db.execSQL("ALTER TABLE LedgerScheduleEntity ADD COLUMN lastSkippedDate INTEGER")
        db.execSQL("""CREATE TABLE LedgerMetalPurchaseEntity (
            id TEXT NOT NULL PRIMARY KEY, accountId TEXT NOT NULL, metal TEXT NOT NULL,
            description TEXT NOT NULL, date INTEGER NOT NULL, enteredAt INTEGER NOT NULL,
            quantity TEXT NOT NULL, weightPerItem TEXT NOT NULL, unit TEXT NOT NULL,
            purity TEXT NOT NULL, totalCostMinor INTEGER NOT NULL, currency TEXT NOT NULL,
            fundingTxId TEXT,
            FOREIGN KEY(accountId) REFERENCES LedgerAccount(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX index_LedgerMetalPurchaseEntity_accountId ON LedgerMetalPurchaseEntity(accountId)")
        db.execSQL("""CREATE TABLE LedgerMetalSaleEntity (
            id TEXT NOT NULL PRIMARY KEY, purchaseId TEXT NOT NULL, date INTEGER NOT NULL,
            enteredAt INTEGER NOT NULL, weightGrams TEXT NOT NULL, proceedsMinor INTEGER NOT NULL,
            costMinor INTEGER NOT NULL, currency TEXT NOT NULL, txIdsJson TEXT NOT NULL DEFAULT '[]',
            FOREIGN KEY(purchaseId) REFERENCES LedgerMetalPurchaseEntity(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX index_LedgerMetalSaleEntity_purchaseId ON LedgerMetalSaleEntity(purchaseId)")
        db.execSQL("""CREATE TABLE LedgerMetalPriceEntity (
            accountId TEXT NOT NULL, metal TEXT NOT NULL, mode TEXT NOT NULL DEFAULT 'manual',
            manualPricePerGram TEXT, asOf INTEGER, autoConsent INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY(accountId, metal))""")
        db.execSQL("""CREATE TABLE LedgerInvestmentEntryEntity (
            id TEXT NOT NULL PRIMARY KEY, accountId TEXT NOT NULL, date INTEGER NOT NULL,
            enteredAt INTEGER NOT NULL, kind TEXT NOT NULL, amountMinor INTEGER NOT NULL,
            currency TEXT NOT NULL, previousUnrealizedMinor INTEGER NOT NULL,
            unrealizedReductionMinor INTEGER, saleCostBasisMinor INTEGER,
            saleProceedsMinor INTEGER, saleDestAccountId TEXT, txIdsJson TEXT NOT NULL DEFAULT '[]',
            FOREIGN KEY(accountId) REFERENCES LedgerAccount(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX index_LedgerInvestmentEntryEntity_accountId ON LedgerInvestmentEntryEntity(accountId)")
    }
}

val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS `LedgerMetalQuoteEntity` (
            `metal` TEXT NOT NULL, `usdPricePerTroyOunce` TEXT NOT NULL, `fetchedAt` INTEGER NOT NULL,
            `sourceName` TEXT NOT NULL DEFAULT 'gold-api.com', PRIMARY KEY(`metal`))""")
    }
}

val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE LedgerScheduleEntity ADD COLUMN movementsJson TEXT")
        db.execSQL("ALTER TABLE LedgerScheduleEntity ADD COLUMN minuteOfDay INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE LedgerScheduleEntity ADD COLUMN reminderTiming TEXT")
        db.execSQL("ALTER TABLE LedgerTemplateEntity ADD COLUMN movementsJson TEXT")
        backfillScheduleTimes(db)
    }
}

data class LedgerSnapshot(
    val accounts: List<LedgerAccount>,
    val entries: List<LedgerEntry>,
    val categories: List<LedgerCategoryEntity> = emptyList(),
    val budgets: List<LedgerBudgetEntity> = emptyList(),
    val loans: List<LedgerLoanEntity> = emptyList(),
    val loanPayments: List<LedgerLoanPaymentEntity> = emptyList(),
    val exchangeRates: List<LedgerExchangeRateEntity> = emptyList(),
    val savingsGoals: List<LedgerSavingsGoalEntity> = emptyList(),
    val schedules: List<LedgerScheduleEntity> = emptyList(),
    val templates: List<LedgerTemplateEntity> = emptyList(),
    val loanContacts: List<LedgerLoanContactEntity> = emptyList(),
    val budgetHistory: List<LedgerBudgetMonthEntity> = emptyList(),
    val budgetLimits: List<LedgerBudgetLimitEntity> = emptyList(),
    val receipts: List<LedgerReceiptEntity> = emptyList(),
    val archive: LedgerArchiveEntity? = null,
    val metalPurchases: List<LedgerMetalPurchaseEntity> = emptyList(),
    val metalSales: List<LedgerMetalSaleEntity> = emptyList(),
    val metalPrices: List<LedgerMetalPriceEntity> = emptyList(),
    val investmentEntries: List<LedgerInvestmentEntryEntity> = emptyList(),
    val metalQuotes: List<LedgerMetalQuoteEntity> = emptyList(),
) {
    val balances = LedgerBalances.calculate(
        accounts.associate { it.id to it.openingMinor },
        entries.asReversed().map { BalanceMovement(it.accountId, it.amountMinor, it.isExpense) },
    )
}
