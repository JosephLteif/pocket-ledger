package com.josephlteif.pocketledger

import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.josephlteif.pocketledger.shared.CalendarDate
import com.josephlteif.pocketledger.shared.CategoryNode
import com.josephlteif.pocketledger.shared.ExchangeRateSpec
import com.josephlteif.pocketledger.shared.LedgerBalances
import com.josephlteif.pocketledger.shared.LedgerCategories
import com.josephlteif.pocketledger.shared.LedgerStoreReducers
import com.josephlteif.pocketledger.shared.LedgerValidation
import com.josephlteif.pocketledger.shared.MonthlyRecurrenceRule
import com.josephlteif.pocketledger.shared.RecurrenceFrequency
import com.josephlteif.pocketledger.shared.TransactionValidationError
import com.josephlteif.pocketledger.shared.TransferLeg
import com.josephlteif.pocketledger.shared.ValidationAccount
import com.josephlteif.pocketledger.shared.ValidationAccountType
import com.josephlteif.pocketledger.shared.ValidationCategory
import com.josephlteif.pocketledger.shared.ValidationLedgerSnapshot
import com.josephlteif.pocketledger.shared.ValidationLoan
import com.josephlteif.pocketledger.shared.ValidationLoanDirection
import com.josephlteif.pocketledger.shared.ValidationLoanContact
import com.josephlteif.pocketledger.shared.ValidationLoanPayment
import com.josephlteif.pocketledger.shared.ValidationMoney
import com.josephlteif.pocketledger.shared.ValidationMovement
import com.josephlteif.pocketledger.shared.ValidationTransaction
import com.josephlteif.pocketledger.shared.ValidationTransactionKind
import java.math.BigDecimal
import com.josephlteif.pocketledger.shared.LedgerConversion
import com.josephlteif.pocketledger.shared.LedgerLoans
import com.josephlteif.pocketledger.shared.LedgerSavings
import java.text.NumberFormat
import java.time.LocalDate
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

fun formatAmount(minorUnits: Long, currency: String): String {
    val digits = if (currency == "LBP") 0 else 2
    val formatter = NumberFormat.getNumberInstance().apply {
        minimumFractionDigits = digits
        maximumFractionDigits = digits
    }
    return formatter.format(BigDecimal.valueOf(minorUnits, digits))
}

fun formatCurrencyAmount(minorUnits: Long, currency: String, masked: Boolean = false): String {
    if (masked) return "••••"
    val sign = if (minorUnits < 0) "−" else ""
    val absText = formatAmount(abs(minorUnits), currency)
    return when (currency) {
        "USD" -> "$sign$$absText"
        "EUR" -> "$sign€$absText"
        else -> "${sign}LBP $absText"
    }
}

fun accountTypeLabel(type: String): String = when (type) {
    "bankAccount" -> "Bank account"
    "loan" -> "Loan"
    "physicalAsset" -> "Physical asset"
    "investment" -> "Investment"
    else -> "Cash"
}

fun physicalAssetValuationMinor(account: LedgerAccount, recordedMinor: Long): Long {
    if (account.type != "physicalAsset") return recordedMinor
    return LedgerConversion.assetValueMinor(
        account.metalQuantity ?: return recordedMinor,
        account.metalSpotMinor ?: return recordedMinor,
    ) ?: recordedMinor
}

enum class EditorMode { ACCOUNT, EDIT_ACCOUNT, PHYSICAL_ASSET, INVESTMENT_PURCHASE, LOAN, EXPENSE, INCOME, TRANSFER, EDIT_ENTRY }

data class Editor(
    val mode: EditorMode = EditorMode.ACCOUNT,
    val account: LedgerAccount? = null,
    val entry: LedgerEntry? = null,
    val loan: LedgerLoanEntity? = null,
    val draftAmount: String = "",
)

internal fun LedgerAccount.toValidationAccount() = ValidationAccount(
    id = id,
    name = name,
    type = when (type) {
        "bankAccount" -> ValidationAccountType.BANK_ACCOUNT
        "loan" -> ValidationAccountType.LOAN
        "physicalAsset" -> ValidationAccountType.PHYSICAL_ASSET
        "investment" -> ValidationAccountType.INVESTMENT
        else -> ValidationAccountType.CASH
    },
    currency = currency,
    openingBalance = ValidationMoney(currency, openingMinor),
    includeInTotals = includeInTotals,
    isArchived = isArchived,
)

internal fun LedgerCategoryEntity.toValidationCategory() = ValidationCategory(id, name, parentId, isArchived)

internal fun LedgerCategoryEntity.toCategoryNode() = CategoryNode(id, name, parentId, includeInTotals, isArchived)

internal fun LedgerLoanEntity.toValidationLoan(payments: List<LedgerLoanPaymentEntity>) = ValidationLoan(
    id = id,
    counterparty = personName,
    counterpartyContactId = contactId,
    direction = if (isLent) ValidationLoanDirection.LENT else ValidationLoanDirection.BORROWED,
    currency = currency,
    startingAmount = ValidationMoney(currency, principalMinor),
    startedAtEpochSeconds = startedAt / 1000.0,
    settlementAccountId = fundingAccountId,
    fundingTransactionId = fundingTransactionId,
    legacyAccountId = legacyAccountId,
    payments = payments.filter { it.loanId == id }.map { payment ->
        ValidationLoanPayment(
            id = payment.id,
            dateEpochSeconds = payment.date / 1000.0,
            amount = ValidationMoney(currency, payment.amountMinor),
            transactionId = payment.transactionId,
            settlementId = payment.settlementId,
        )
    },
)

internal fun List<LedgerEntry>.toValidationTransaction(
    accounts: List<LedgerAccount>,
    rates: List<LedgerExchangeRateEntity>,
    attachmentIds: List<String> = emptyList(),
): ValidationTransaction? {
    val first = firstOrNull() ?: return null
    val accountsById = accounts.associateBy { it.id }
    val outflows = filter { it.isExpense }.map { it.toValidationMovement(accountsById) }
    val inflows = filterNot { it.isExpense }.map { it.toValidationMovement(accountsById) }
    val kind = when {
        first.isTransfer -> ValidationTransactionKind.TRANSFER
        first.isExpense -> ValidationTransactionKind.EXPENSE
        else -> ValidationTransactionKind.INCOME
    }
    val currencies = (outflows + inflows).map { it.money.currency }.toSet()
    val exchangeRate = if (currencies.size > 1) {
        findValidationExchangeRate(outflows.firstOrNull()?.money?.currency, inflows.firstOrNull()?.money?.currency, rates)
    } else null
    return ValidationTransaction(
        id = first.transactionId ?: first.id,
        dateEpochSeconds = first.createdAt / 1000.0,
        kind = kind,
        categoryId = first.categoryId,
        outflows = outflows,
        inflows = inflows,
        exchangeRate = exchangeRate,
        attachmentIds = attachmentIds,
        loanId = first.loanId,
    )
}

private fun LedgerEntry.toValidationMovement(accountsById: Map<String, LedgerAccount>) = ValidationMovement(
    accountId = accountId,
    money = ValidationMoney(accountsById[accountId]?.currency.orEmpty(), amountMinor),
    categoryId = categoryId,
)

private fun findValidationExchangeRate(
    baseCurrency: String?,
    quoteCurrency: String?,
    rates: List<LedgerExchangeRateEntity>,
): ExchangeRateSpec? {
    if (baseCurrency == null || quoteCurrency == null) return null
    return rates.firstOrNull {
        LedgerStoreReducers.isSameExchangeRatePair(baseCurrency, quoteCurrency, it.baseCurrency, it.quoteCurrency)
    }?.let { ExchangeRateSpec(it.baseCurrency, it.quoteCurrency, it.rateText) }
}

internal fun LedgerSnapshot.toValidationLedgerSnapshot(): ValidationLedgerSnapshot = ValidationLedgerSnapshot(
    accounts = accounts.map(LedgerAccount::toValidationAccount),
    categories = categories.map(LedgerCategoryEntity::toValidationCategory),
    transactions = entries.groupBy { it.transactionId ?: it.id }.values.mapNotNull {
        it.toValidationTransaction(accounts, exchangeRates)
    },
    loans = loans.map { it.toValidationLoan(loanPayments) },
    loanContacts = loanContacts.map { ValidationLoanContact(it.id, it.name) },
    managedLegacyLoanAccountIds = loans.mapNotNull { it.legacyAccountId },
    exchangeRates = exchangeRates.map { ExchangeRateSpec(it.baseCurrency, it.quoteCurrency, it.rateText) },
    attachmentIds = receipts.map { it.id },
)

internal fun changedTransactionValidationError(
    previous: LedgerSnapshot,
    next: LedgerSnapshot,
): TransactionValidationError? {
    val oldById = previous.entries.associateBy { it.id }
    val changedIds = next.entries.filter { oldById[it.id] != it }.map { it.transactionId ?: it.id }.toSet()
    val validationSnapshot = next.toValidationLedgerSnapshot()
    for (transactionId in changedIds) {
        val entries = next.entries.filter { (it.transactionId ?: it.id) == transactionId }
        if (entries.any { it.loanId != null || it.savingsGoalId != null || it.assetTradeId != null }) continue
        val entryIds = entries.map { it.id }.toSet()
        val attachmentIds = next.receipts.filter { it.entryId in entryIds }.map { it.id }
        val transaction = entries.toValidationTransaction(next.accounts, next.exchangeRates, attachmentIds) ?: continue
        val allowArchivedReferences = entries.all { oldById.containsKey(it.id) }
        LedgerValidation.validateTransaction(
            transaction,
            validationSnapshot,
            allowArchivedReferences = allowArchivedReferences,
            requireDistinctTransferAccounts = transaction.kind == ValidationTransactionKind.TRANSFER,
        )?.let { return it }
    }
    return null
}

internal fun LedgerSnapshot.canDeleteAccount(accountId: String, confirmRelatedHistoryDeletion: Boolean): Boolean =
    LedgerStoreReducers.canDeleteAccount(
        accountExists = accounts.any { it.id == accountId },
        transactionCount = entries.count { it.accountId == accountId }.toLong(),
        scheduleCount = schedules.count { it.accountId == accountId || it.movementsJson.extraMovements().any { leg -> leg.accountId == accountId } }.toLong(),
        loanCount = loans.count { it.fundingAccountId == accountId || it.legacyAccountId == accountId }.toLong(),
        confirmRelatedHistoryDeletion = confirmRelatedHistoryDeletion,
    )

internal fun LedgerScheduleEntity.nextOccurrence(): CalendarDate? = LedgerStoreReducers.nextScheduleOccurrence(
    after = CalendarDate(nextYear, nextMonth, nextDay),
    frequency = RecurrenceFrequency.entries.firstOrNull { it.name == frequency } ?: RecurrenceFrequency.MONTHLY,
    monthlyDay = monthlyDay ?: nextDay,
    monthlyRule = if (monthlyRule == "lastDayOfMonth") MonthlyRecurrenceRule.LAST_DAY_OF_MONTH
    else MonthlyRecurrenceRule.DAY_OF_MONTH,
)

internal fun LedgerScheduleEntity.isOccurrenceDue(nowEpochSeconds: Double): Boolean = try {
    LedgerStoreReducers.isScheduleOccurrenceDue(
        isEnabled,
        nextRunInstant().epochSecond.toDouble(),
        nowEpochSeconds,
    )
} catch (_: Exception) {
    false
}

private const val RECOVERY_DATABASE = "ledger-recovery.db"

private suspend fun LedgerDatabase.readLedger(): LedgerSnapshot {
    val dao = ledger()
    return LedgerSnapshot(
        accounts = dao.accounts(),
        entries = dao.entries(),
        categories = dao.categories(),
        budgets = dao.budgets(),
        loans = dao.loans(),
        loanPayments = dao.loanPayments(),
        exchangeRates = dao.exchangeRates(),
        savingsGoals = dao.savingsGoals(),
        schedules = dao.schedules(),
        templates = dao.templates(),
        loanContacts = dao.loanContacts(),
        receipts = dao.receipts(),
        archive = dao.archive(),
        budgetLimits = dao.budgetLimits(),
        budgetHistory = dao.budgetHistory(),
        metalPurchases = dao.metalPurchases(),
        metalSales = dao.metalSales(),
        metalPrices = dao.metalPrices(),
        metalQuotes = dao.metalQuotes(),
        investmentEntries = dao.investmentEntries(),
    )
}

internal fun openLedgerDatabase(context: Context, name: String = "ledger.db") = Room.databaseBuilder(context, LedgerDatabase::class.java, name)
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10)
        .build()

class LedgerModel(application: Application) : AndroidViewModel(application) {
    val pro = ProEntitlementManager(application)
    private val prefs = application.getSharedPreferences("pocket_ledger_prefs", Context.MODE_PRIVATE)
    private val database = openLedgerDatabase(application)

    var snapshot by mutableStateOf<LedgerSnapshot?>(null)
        private set
    var editor by mutableStateOf<Editor?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var deletedForUndo by mutableStateOf<String?>(null)
        private set
    var balancesHidden by mutableStateOf(prefs.getBoolean("balances_hidden", false))
        private set
    var appearanceMode by mutableStateOf(
        AppearanceMode.entries.firstOrNull { it.name == prefs.getString("appearance", null) }
            ?: AppearanceMode.SYSTEM,
    )
        private set
    private val lock = LedgerLock(application)
    var appLockEnabled by mutableStateOf(lock.enabled)
        private set
    var isLocked by mutableStateOf(appLockEnabled)
        private set
    var enabledHomeWidgets by mutableStateOf(loadHomeWidgets())
        private set
    var setupCompleted by mutableStateOf(prefs.getBoolean("setup_completed", false))
        private set

    init { load() }

    fun completeSetupWizard() {
        setupCompleted = true
        prefs.edit().putBoolean("setup_completed", true).apply()
    }

    fun createFirstLedgerFromSetup(draft: SetupAccountDraft) {
        val current = snapshot ?: return
        if (busy) return
        val account = LedgerAccount(
            id = UUID.randomUUID().toString(),
            name = draft.name,
            currency = draft.currency,
            openingMinor = draft.openingMinor,
            type = draft.type,
        )
        val starterCategories = if (draft.addStarterCategories) {
            StarterCategoryNames.map { name -> LedgerCategoryEntity(UUID.randomUUID().toString(), name) }
        } else emptyList()
        completeSetupWizard()
        commit(current.copy(accounts = current.accounts + account, categories = current.categories + starterCategories)) {
            database.withTransaction {
                database.ledger().insert(account)
                starterCategories.forEach { database.ledger().insert(it) }
            }
        }
    }

    suspend fun importStatementRows(rows: List<PreparedImportRow>, createMissingCategories: Boolean): String {
        val current = snapshot ?: return "Ledger is not loaded."
        if (rows.isEmpty()) return "No rows to import."
        return try {
            val existingByName = current.categories.associateBy { it.name.trim().lowercase(java.util.Locale.ROOT) }.toMutableMap()
            val newCategories = mutableListOf<LedgerCategoryEntity>()
            val newEntries = rows.mapNotNull { row ->
                val accountId = row.accountId ?: return@mapNotNull null
                val catName = row.categoryName?.trim().orEmpty()
                val categoryId = if (catName.isEmpty()) null else {
                    val key = catName.lowercase(java.util.Locale.ROOT)
                    existingByName[key]?.id ?: if (createMissingCategories) {
                        LedgerCategoryEntity(UUID.randomUUID().toString(), catName).also { created ->
                            existingByName[key] = created
                            newCategories += created
                        }.id
                    } else null
                }
                LedgerEntry(
                    id = UUID.randomUUID().toString(),
                    accountId = accountId,
                    amountMinor = row.amountMinor,
                    isExpense = row.isExpense,
                    note = row.note,
                    createdAt = row.createdAtMillis,
                    categoryId = categoryId,
                )
            }
            val nextSnapshot = current.copy(
                categories = current.categories + newCategories,
                entries = (newEntries + current.entries).sortedByDescending { it.createdAt },
            )
            changedTransactionValidationError(current, nextSnapshot)?.let {
                return "Could not import rows: ${it.name.lowercase().replace('_', ' ')}."
            }
            withContext(Dispatchers.IO) {
                database.withTransaction {
                    newCategories.forEach { database.ledger().insert(it) }
                    newEntries.forEach { database.ledger().insert(it) }
                }
            }
            snapshot = nextSnapshot
            "Imported ${newEntries.size} entries."
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            "Could not import statement rows."
        }
    }

    private fun loadHomeWidgets(): List<HomeWidget> {
        val raw = prefs.getString("home_widgets_v3", null)
            ?: prefs.getString("home_widgets_v2", null)?.let { "ATTENTION,$it" }
            ?: return DefaultHomeWidgets
        if (raw.isEmpty()) return emptyList()
        val parsed = raw.split(",").mapNotNull { name -> HomeWidget.entries.firstOrNull { it.name == name } }
        return if (parsed.isEmpty()) DefaultHomeWidgets else parsed
    }

    fun updateHomeWidgets(widgets: List<HomeWidget>) {
        enabledHomeWidgets = widgets
        prefs.edit().putString("home_widgets_v3", widgets.joinToString(",") { it.name }).apply()
    }

    fun clearError() { error = null }

    fun relock() {
        isLocked = appLockEnabled
        if (appLockEnabled && !balancesHidden) {
            balancesHidden = true
            prefs.edit().putBoolean("balances_hidden", true).apply()
        }
    }

    fun verifyPin(pin: String): Boolean = lock.verify(pin)

    fun remainingLockoutSeconds(): Long = lock.remainingLockoutSeconds()

    fun unlockWithPin(pin: String): Boolean {
        if (!lock.verify(pin)) return false
        isLocked = false
        return true
    }

    fun unlockWithBiometrics() { isLocked = false }

    fun updateAppLockPin(pin: String?, biometric: Boolean) {
        if (isLocked) return
        if (!lock.update(pin, biometric)) {
            error = "Could not update app lock. Check your device security settings."
            return
        }
        appLockEnabled = lock.enabled
    }

    fun toggleBalancesHidden() {
        balancesHidden = !balancesHidden
        prefs.edit().putBoolean("balances_hidden", balancesHidden).apply()
    }

    fun setAppearance(mode: AppearanceMode) {
        appearanceMode = mode
        prefs.edit().putString("appearance", mode.name).apply()
    }

    fun load() {
        if (busy) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                snapshot = database.readLedger()
                if (snapshot?.balances == null) error = "A balance is outside the supported range."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Could not open the ledger. Your data has not been reset."
            } finally {
                busy = false
            }
        }
    }

    fun show(next: Editor?) {
        if (busy) return
        error = null
        editor = next
    }

    fun saveAccount(request: AccountSaveRequest) {
        val current = snapshot ?: return
        if (busy) return
        val existing = request.existing
        val name = LedgerStoreReducers.normalizeAccountName(request.name)
        if (!LedgerStoreReducers.validateAccountName(name)) {
            error = "Enter an account name."
            return
        }
        if (!LedgerStoreReducers.validateAccountOpeningBalance(existing?.currency ?: request.currency, request.currency)) {
            error = "The opening balance must use the account currency."
            return
        }
        if (!LedgerStoreReducers.canArchiveAccount(
                isArchiving = existing?.isArchived != true || request.isArchived,
                isManagedLegacyLoanAccount = existing != null && current.loans.any { it.legacyAccountId == existing.id },
            )
        ) {
            error = "This legacy loan account cannot be restored."
            return
        }
        if (existing != null && existing.type == "physicalAsset" &&
            current.entries.any { it.accountId == existing.id && it.assetTradeId != null } &&
            (existing.openingMinor != request.openingMinor || existing.type != request.type ||
                existing.metalType != request.metalType || existing.metalUnit != request.metalUnit ||
                existing.metalQuantity != request.metalQuantity)
        ) {
            error = "Use Buy or Sell to change holdings that have linked trades."
            return
        }
        val duplicate = current.accounts.any {
            it.id != existing?.id && it.currency == request.currency &&
                LedgerStoreReducers.normalizeAccountName(it.name).equals(name, ignoreCase = true)
        }
        if (duplicate) {
            error = "An account with this name and currency already exists."
            return
        }
        val activeAccountCount = current.accounts.count { !it.isArchived }
        if (existing == null) {
            if (PocketLedgerTierPolicy.accountTypeRequiresPro(request.type) && !pro.hasProAccess) {
                pro.requestUpgrade(ProFeature.ACCOUNT_TYPES)
                error = "Investment and physical-asset accounts require Pocket Ledger Pro."
                return
            }
            if (!request.isArchived && !PocketLedgerTierPolicy.canCreateAccount(request.type, activeAccountCount, pro.hasProAccess)) {
                pro.requestUpgrade(ProFeature.ACCOUNTS)
                error = "Free plan supports up to ${PocketLedgerTierPolicy.FREE_ACCOUNT_LIMIT} active accounts. Upgrade to Pro for unlimited accounts."
                return
            }
            val added = LedgerAccount(
                id = UUID.randomUUID().toString(),
                name = name,
                currency = request.currency,
                openingMinor = request.openingMinor,
                type = request.type,
                includeInTotals = request.includeInTotals,
                isArchived = request.isArchived,
                metalType = request.metalType,
                metalUnit = request.metalUnit,
                metalQuantity = request.metalQuantity,
                metalSpotMinor = request.metalSpotMinor,
                physicalAssetSubtype = request.physicalAssetSubtype,
            )
            commit(current.copy(accounts = current.accounts + added)) { database.ledger().insert(added) }
        } else {
            val becomingProType = PocketLedgerTierPolicy.accountTypeRequiresPro(request.type) && existing.type != request.type
            val restoringArchived = existing.isArchived && !request.isArchived
            if (becomingProType && !pro.hasProAccess) {
                pro.requestUpgrade(ProFeature.ACCOUNT_TYPES)
                error = "Investment and physical-asset accounts require Pocket Ledger Pro."
                return
            }
            if (restoringArchived && !pro.hasProAccess && activeAccountCount >= PocketLedgerTierPolicy.FREE_ACCOUNT_LIMIT) {
                pro.requestUpgrade(ProFeature.ACCOUNTS)
                error = "Free plan supports up to ${PocketLedgerTierPolicy.FREE_ACCOUNT_LIMIT} active accounts. Upgrade to Pro to restore more."
                return
            }
            val updated = existing.copy(
                name = name,
                openingMinor = request.openingMinor,
                type = request.type,
                includeInTotals = request.includeInTotals,
                isArchived = request.isArchived,
                metalType = request.metalType,
                metalUnit = request.metalUnit,
                metalQuantity = request.metalQuantity,
                metalSpotMinor = request.metalSpotMinor,
                physicalAssetSubtype = request.physicalAssetSubtype ?: existing.physicalAssetSubtype,
            )
            val accounts = current.accounts.map { if (it.id == existing.id) updated else it }
            commit(current.copy(accounts = accounts)) { database.ledger().update(updated) }
        }
    }

    fun addLoanContact(name: String) {
        val current = snapshot ?: return
        val trimmed = name.trim()
        if (busy || trimmed.isEmpty()) return
        val existingPeople = buildLoanPeople(current.loanContacts, current.loans)
        if (existingPeople.any { it.name.equals(trimmed, ignoreCase = true) }) return
        val contact = LedgerLoanContactEntity(UUID.randomUUID().toString(), trimmed)
        commit(current.copy(loanContacts = current.loanContacts + contact)) {
            database.ledger().insert(contact)
        }
    }

    fun renameLoanPerson(person: LoanPersonEntry, newName: String) {
        val current = snapshot ?: return
        val trimmed = newName.trim()
        if (busy || trimmed.isEmpty()) return
        val existingContact = person.contactId?.let { id -> current.loanContacts.firstOrNull { it.id == id } }
        val contact = existingContact?.copy(name = trimmed) ?: LedgerLoanContactEntity(UUID.randomUUID().toString(), trimmed)
        val updatedContacts = if (existingContact != null) {
            current.loanContacts.map { if (it.id == contact.id) contact else it }
        } else {
            current.loanContacts + contact
        }
        val updatedLoans = current.loans.map { loan ->
            val matches = (person.contactId != null && loan.contactId == person.contactId) ||
                (loan.contactId == null && loan.personName.equals(person.name, ignoreCase = true))
            if (matches) loan.copy(personName = trimmed, contactId = contact.id, hiddenFromPeople = false) else loan
        }
        commit(current.copy(loanContacts = updatedContacts, loans = updatedLoans)) {
            if (existingContact != null) database.ledger().update(contact) else database.ledger().insert(contact)
            updatedLoans.forEach { database.ledger().update(it) }
        }
    }

    fun mergeLoanPerson(source: LoanPersonEntry, target: LoanPersonEntry) {
        val current = snapshot ?: return
        if (busy || source.key == target.key) return
        val targetContact = target.contactId?.let { id -> current.loanContacts.firstOrNull { it.id == id } }
            ?: LedgerLoanContactEntity(UUID.randomUUID().toString(), target.name)
        val sourceContact = source.contactId?.let { id -> current.loanContacts.firstOrNull { it.id == id } }
        val nextContacts = current.loanContacts
            .filterNot { sourceContact != null && it.id == sourceContact.id }
            .let { list -> if (list.any { it.id == targetContact.id }) list else list + targetContact }
        val updatedLoans = current.loans.map { loan ->
            val fromSource = (source.contactId != null && loan.contactId == source.contactId) ||
                (loan.contactId == null && loan.personName.equals(source.name, ignoreCase = true))
            val fromTarget = (target.contactId != null && loan.contactId == target.contactId) ||
                (loan.contactId == null && loan.personName.equals(target.name, ignoreCase = true))
            if (fromSource || fromTarget) {
                loan.copy(personName = targetContact.name, contactId = targetContact.id, hiddenFromPeople = false)
            } else loan
        }
        commit(current.copy(loanContacts = nextContacts, loans = updatedLoans)) {
            if (current.loanContacts.none { it.id == targetContact.id }) database.ledger().insert(targetContact)
            if (sourceContact != null) database.ledger().delete(sourceContact)
            updatedLoans.forEach { database.ledger().update(it) }
        }
    }

    fun deleteLoanPerson(person: LoanPersonEntry) {
        val current = snapshot ?: return
        if (busy) return
        val existingContact = person.contactId?.let { id -> current.loanContacts.firstOrNull { it.id == id } }
        val updatedContacts = if (existingContact != null) current.loanContacts.filterNot { it.id == existingContact.id } else current.loanContacts
        val updatedLoans = current.loans.map { loan ->
            val matches = (person.contactId != null && loan.contactId == person.contactId) ||
                (loan.contactId == null && loan.personName.equals(person.name, ignoreCase = true))
            if (matches) loan.copy(contactId = null, hiddenFromPeople = true) else loan
        }
        commit(current.copy(loanContacts = updatedContacts, loans = updatedLoans)) {
            if (existingContact != null) database.ledger().delete(existingContact)
            updatedLoans.forEach { database.ledger().update(it) }
        }
    }

    fun saveEntry(
        existing: LedgerEntry?,
        account: LedgerAccount,
        isExpense: Boolean,
        amountMinor: Long,
        note: String,
        categoryId: String?,
        createdAt: Long = System.currentTimeMillis(),
        pendingReceipts: List<LedgerReceiptEntity> = emptyList(),
    ) {
        val current = snapshot ?: return
        if (busy) return
        if (existing?.assetTradeId != null) {
            error = "Linked asset trades cannot be edited directly."
            return
        }
        if (existing?.isTransfer == true) {
            error = "Delete the transfer and create a replacement to change both accounts."
            return
        }
        if (existing?.loanId != null || existing?.savingsGoalId != null) {
            error = "Linked payments, savings and asset trades cannot be changed directly."
            return
        }
        if (existing == null) {
            val entryId = UUID.randomUUID().toString()
            val entry = LedgerEntry(
                entryId,
                account.id,
                amountMinor,
                isExpense,
                note,
                createdAt,
                isTransfer = false,
                categoryId = categoryId,
            )
            val attached = pendingReceipts.map { it.copy(entryId = entryId) }
            commit(
                current.copy(
                    entries = (listOf(entry) + current.entries).sortedByDescending { it.createdAt },
                    receipts = current.receipts + attached,
                ),
            ) {
                database.ledger().insert(entry)
                attached.forEach { database.ledger().insert(it) }
            }
        } else {
            val updated = existing.copy(
                accountId = account.id,
                amountMinor = amountMinor,
                isExpense = isExpense,
                note = note,
                categoryId = categoryId,
                createdAt = createdAt,
            )
            val entries = current.entries.map { if (it.id == existing.id) updated else it }.sortedByDescending { it.createdAt }
            commit(current.copy(entries = entries)) { database.ledger().update(updated) }
        }
    }

    fun saveSplitTransaction(
        legs: List<SplitLegInput>,
        note: String,
        createdAt: Long = System.currentTimeMillis(),
        pendingReceipts: List<LedgerReceiptEntity> = emptyList(),
        expenseLoans: List<ExpenseLoanInput> = emptyList(),
    ) {
        val current = snapshot ?: return
        if (busy || legs.isEmpty() || legs.any { it.amountMinor <= 0L }) return
        if (expenseLoans.any { it.borrowerName.isBlank() || it.amountMinor <= 0L }) return
        val txId = UUID.randomUUID().toString()
        val entries = legs.map { leg ->
            LedgerEntry(
                id = UUID.randomUUID().toString(),
                accountId = leg.account.id,
                amountMinor = leg.amountMinor,
                isExpense = leg.isExpense,
                note = note,
                createdAt = createdAt,
                isTransfer = false,
                categoryId = leg.categoryId,
                transactionId = txId,
            )
        }
        val firstAccount = legs.first().account
        val newLoans = expenseLoans.map { loan ->
            LedgerLoanEntity(
                id = UUID.randomUUID().toString(),
                personName = loan.borrowerName.trim(),
                currency = firstAccount.currency,
                isLent = true,
                principalMinor = loan.amountMinor,
                settledMinor = 0L,
                contactId = loan.contactId,
                note = note.ifBlank { null },
                startedAt = createdAt,
                fundingMode = "cashMovement",
                fundingAccountId = firstAccount.id,
                fundingTransactionId = txId,
            )
        }
        val firstId = entries.first().id
        val attached = pendingReceipts.map { it.copy(entryId = firstId) }
        commit(
            current.copy(
                entries = (entries.asReversed() + current.entries).sortedByDescending { it.createdAt },
                receipts = current.receipts + attached,
                loans = current.loans + newLoans,
            ),
        ) {
            database.ledger().insertAll(entries)
            attached.forEach { database.ledger().insert(it) }
            newLoans.forEach { database.ledger().insert(it) }
        }
    }

    fun updateSplitTransaction(
        existing: LedgerEntry,
        legs: List<SplitLegInput>,
        note: String,
        createdAt: Long = System.currentTimeMillis(),
    ) {
        val current = snapshot ?: return
        if (busy || legs.isEmpty() || legs.any { it.amountMinor <= 0L }) return
        val result = applySplitTransactionUpdate(current, existing, legs, note, createdAt)
        if (result == null) {
            error = "Linked payments, transfers, savings and asset trades cannot be edited as a split."
            return
        }
        commit(result.snapshot) {
            result.updatedEntries.forEach { database.ledger().update(it) }
            if (result.insertedEntries.isNotEmpty()) database.ledger().insertAll(result.insertedEntries)
            result.updatedReceipts.forEach { database.ledger().update(it) }
            result.deletedEntries.forEach { database.ledger().delete(it) }
        }
    }

    fun duplicateEntry(entry: LedgerEntry) {
        val current = snapshot ?: return
        val account = current.accounts.firstOrNull { it.id == entry.accountId } ?: return
        val prefill = entry.copy(
            id = "",
            createdAt = System.currentTimeMillis(),
            transactionId = null,
            loanId = null,
            savingsGoalId = null,
            assetTradeId = null,
        )
        show(Editor(if (entry.isExpense) EditorMode.EXPENSE else EditorMode.INCOME, account, prefill))
    }

    fun bulkDeleteEntries(entryIds: Set<String>) {
        val current = snapshot ?: return
        if (busy || entryIds.isEmpty()) return
        val selected = current.entries.filter {
            it.id in entryIds && it.loanId == null && it.savingsGoalId == null && it.assetTradeId == null
        }
        val txIds = selected.mapNotNull { it.transactionId }.toSet()
        val removed = current.entries.filter {
            (it.id in entryIds || (it.transactionId != null && it.transactionId in txIds)) &&
                it.loanId == null && it.savingsGoalId == null && it.assetTradeId == null
        }
        if (removed.isEmpty()) {
            error = "Linked loan, savings, or asset transactions cannot be bulk deleted."
            return
        }
        val removedIds = removed.map { it.id }.toSet()
        val removedReceipts = current.receipts.filter { it.entryId in removedIds }
        commit(
            current.copy(
                entries = current.entries.filterNot { it.id in removedIds },
                receipts = current.receipts - removedReceipts.toSet(),
            ),
            onSuccess = {
                deletedEntries = removed
                deletedReceipts = removedReceipts
                deletedForUndo = "${removed.size} entries"
            },
        ) {
            removed.forEach { database.ledger().delete(it) }
        }
    }

    fun bulkSetAccount(entryIds: Set<String>, accountId: String, onUpdated: (Set<String>) -> Unit) {
        val current = snapshot ?: return
        if (busy || entryIds.isEmpty()) return
        val target = current.accounts.firstOrNull { it.id == accountId && !it.isArchived } ?: return
        val eligible = current.accounts.filter { it.currency == target.currency }.map { it.id }.toSet()
        val grouped = current.entries.mapNotNull { it.transactionId }.groupingBy { it }.eachCount()
        val ids = current.entries.filter {
            it.id in entryIds && it.accountId in eligible && !it.isTransfer && it.loanId == null &&
                it.savingsGoalId == null && it.assetTradeId == null &&
                (it.transactionId == null || grouped[it.transactionId] == 1)
        }.map { it.id }.toSet()
        if (ids.isEmpty()) {
            error = "No unlinked, single-account entries match the target currency."
            return
        }
        val updated = current.entries.map { if (it.id in ids) it.copy(accountId = accountId) else it }
        commit(current.copy(entries = updated), onSuccess = { onUpdated(ids) }) {
            updated.filter { it.id in ids }.forEach { database.ledger().update(it) }
        }
    }

    fun bulkSetCategory(entryIds: Set<String>, categoryId: String?) {
        val current = snapshot ?: return
        if (busy || entryIds.isEmpty()) return
        val targets = current.entries.filter {
            it.id in entryIds && !it.isTransfer && it.loanId == null && it.savingsGoalId == null && it.assetTradeId == null
        }
        if (targets.isEmpty()) return
        val targetIds = targets.map { it.id }.toSet()
        val updatedList = current.entries.map { if (it.id in targetIds) it.copy(categoryId = categoryId) else it }
        val changed = updatedList.filter { it.id in targetIds }
        commit(current.copy(entries = updatedList)) {
            changed.forEach { database.ledger().update(it) }
        }
    }

    fun deleteEntry(entry: LedgerEntry) {
        val current = snapshot ?: return
        if (busy) return
        if (entry.loanId != null || entry.savingsGoalId != null || entry.assetTradeId != null) {
            error = "Linked payments, savings and asset trades cannot be changed directly."
            return
        }
        val removed = current.entries.filter {
            it.id == entry.id || (entry.transactionId != null && it.transactionId == entry.transactionId)
        }
        if (removed.any { it.loanId != null || it.savingsGoalId != null }) return
        if (entry.isTransfer && removed.size < 2) {
            error = "This older transfer cannot be safely matched to its other account."
            return
        }
        val ids = removed.map { it.id }.toSet()
        val receipts = current.receipts.filter { it.entryId in ids }
        val next = current.copy(entries = current.entries.filterNot { it.id in ids }, receipts = current.receipts - receipts.toSet())
        commit(next, onSuccess = {
            deletedForUndo = entry.note.ifBlank { if (entry.isExpense) "expense" else "income" }
            deletedEntries = removed
            deletedReceipts = receipts
        }) { removed.forEach { database.ledger().delete(it) } }
    }

    private var deletedEntries = emptyList<LedgerEntry>()
    private var deletedReceipts = emptyList<LedgerReceiptEntity>()

    fun undoDelete() {
        val current = snapshot ?: return
        if (busy || deletedForUndo == null) return
        val entries = deletedEntries
        val receipts = deletedReceipts
        val restored = (entries + current.entries).sortedByDescending { it.createdAt }
        commit(current.copy(entries = restored, receipts = current.receipts + receipts), onSuccess = ::dismissUndo) {
            database.ledger().insertAll(entries)
            receipts.forEach { database.ledger().insert(it) }
        }
    }

    fun dismissUndo() {
        deletedForUndo = null
        deletedEntries = emptyList()
        deletedReceipts = emptyList()
    }

    fun addReceipt(receipt: LedgerReceiptEntity) {
        val current = snapshot ?: return
        if (receipt.bytes.size !in 1..MAX_RECEIPT_BYTES || current.entries.none { it.id == receipt.entryId }) return
        commit(current.copy(receipts = current.receipts + receipt), keepEditor = true) {
            database.ledger().insert(receipt)
        }
    }

    fun removeReceipt(receipt: LedgerReceiptEntity) {
        val current = snapshot ?: return
        commit(current.copy(receipts = current.receipts.filterNot { it.id == receipt.id }), keepEditor = true) {
            database.ledger().delete(receipt)
        }
    }

    fun addMetalPurchase(request: MetalPurchaseRequest) {
        val current = snapshot ?: return
        if (busy || request.totalCostMinor <= 0L) return
        val account = current.accounts.firstOrNull { it.id == request.accountId && it.type == "physicalAsset" } ?: return
        val now = System.currentTimeMillis()
        val purchaseId = UUID.randomUUID().toString()
        val newEntries = mutableListOf<LedgerEntry>()
        var updatedAccount = account
        val fundingTxId = if (!request.historical && request.fundingAccountId != null) {
            val fundingAcc = current.accounts.firstOrNull { it.id == request.fundingAccountId && it.isCashOrBank() && it.currency == account.currency } ?: return
            val txId = UUID.randomUUID().toString()
            val label = "Metal purchase: ${request.description.ifBlank { request.metal.replaceFirstChar { it.uppercase() } }}"
            newEntries.add(LedgerEntry(UUID.randomUUID().toString(), fundingAcc.id, request.totalCostMinor, true, label, request.dateMillis, isTransfer = true, transactionId = txId, assetTradeId = purchaseId))
            newEntries.add(LedgerEntry(UUID.randomUUID().toString(), account.id, request.totalCostMinor, false, label, request.dateMillis, isTransfer = true, transactionId = txId, assetTradeId = purchaseId))
            txId
        } else {
            updatedAccount = account.copy(openingMinor = account.openingMinor + request.totalCostMinor)
            null
        }
        val purchase = LedgerMetalPurchaseEntity(
            id = purchaseId,
            accountId = account.id,
            metal = request.metal,
            description = request.description,
            date = request.dateMillis,
            enteredAt = now,
            quantity = request.quantity,
            weightPerItem = request.weightPerItem,
            unit = request.unit,
            purity = request.purityFraction,
            totalCostMinor = request.totalCostMinor,
            currency = account.currency,
            fundingTxId = fundingTxId,
        )
        val nextAccounts = if (updatedAccount !== account) current.accounts.map { if (it.id == account.id) updatedAccount else it } else current.accounts
        commit(
            current.copy(
                accounts = nextAccounts,
                metalPurchases = listOf(purchase) + current.metalPurchases,
                entries = (newEntries.asReversed() + current.entries).sortedByDescending { it.createdAt },
            ),
        ) {
            if (updatedAccount !== account) database.ledger().update(updatedAccount)
            database.ledger().insert(purchase)
            if (newEntries.isNotEmpty()) database.ledger().insertAll(newEntries)
        }
    }

    fun recordMetalSale(request: MetalSaleRequest) {
        val current = snapshot ?: return
        if (busy || request.proceedsMinor <= 0L) return
        val account = current.accounts.firstOrNull { it.id == request.accountId && it.type == "physicalAsset" } ?: return
        val purchase = current.metalPurchases.firstOrNull { it.id == request.purchaseId } ?: return
        val dest = current.accounts.firstOrNull { it.id == request.destAccountId && it.isCashOrBank() && it.currency == account.currency } ?: return
        val weight = request.weightGrams.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return
        val costMinor = computeMetalSaleCostMinor(purchase, current.metalSales, weight)
        val gain = request.proceedsMinor - costMinor
        val now = System.currentTimeMillis()
        val saleId = UUID.randomUUID().toString()
        val newEntries = mutableListOf<LedgerEntry>()
        val txIds = mutableListOf<String>()
        var nextCategories = current.categories
        var insertGainCategory: LedgerCategoryEntity? = null
        if (gain != 0L) {
            val gainTxId = UUID.randomUUID().toString()
            txIds.add(gainTxId)
            val existingCat = current.categories.firstOrNull { it.id.equals(INVESTMENT_GAIN_LOSS_CATEGORY_ID, true) }
            if (existingCat == null) {
                insertGainCategory = LedgerCategoryEntity(INVESTMENT_GAIN_LOSS_CATEGORY_ID, "Investment gains and losses", includeInTotals = true, systemImage = "chart.line.uptrend.xyaxis")
                nextCategories = current.categories + insertGainCategory
            }
            newEntries.add(
                LedgerEntry(
                    id = gainTxId,
                    accountId = account.id,
                    amountMinor = abs(gain),
                    isExpense = gain < 0L,
                    note = if (gain > 0L) "Realized metal gain" else "Realized metal loss",
                    createdAt = request.dateMillis,
                    isTransfer = false,
                    categoryId = INVESTMENT_GAIN_LOSS_CATEGORY_ID,
                    transactionId = gainTxId,
                    assetTradeId = saleId,
                ),
            )
        }
        val transferTxId = UUID.randomUUID().toString()
        txIds.add(transferTxId)
        val label = "Metal sale · ${purchase.description.ifBlank { purchase.metal.replaceFirstChar { it.uppercase() } }}"
        newEntries.add(LedgerEntry(UUID.randomUUID().toString(), account.id, request.proceedsMinor, true, label, request.dateMillis, isTransfer = true, transactionId = transferTxId, assetTradeId = saleId))
        newEntries.add(LedgerEntry(UUID.randomUUID().toString(), dest.id, request.proceedsMinor, false, label, request.dateMillis, isTransfer = true, transactionId = transferTxId, assetTradeId = saleId))
        val sale = LedgerMetalSaleEntity(
            id = saleId,
            purchaseId = purchase.id,
            date = request.dateMillis,
            enteredAt = now,
            weightGrams = weight.stripTrailingZeros().toPlainString(),
            proceedsMinor = request.proceedsMinor,
            costMinor = costMinor,
            currency = account.currency,
            txIdsJson = org.json.JSONArray(txIds).toString(),
        )
        commit(
            current.copy(
                categories = nextCategories,
                metalSales = listOf(sale) + current.metalSales,
                entries = (newEntries.asReversed() + current.entries).sortedByDescending { it.createdAt },
            ),
        ) {
            if (insertGainCategory != null) database.ledger().insert(insertGainCategory)
            database.ledger().insert(sale)
            database.ledger().insertAll(newEntries)
        }
    }

    fun refreshAutomaticMetalPrices(accountId: String, metals: List<String>) {
        val current = snapshot ?: return
        if (busy) return
        val account = current.accounts.firstOrNull { it.id == accountId } ?: return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                val updatedPrices = mutableListOf<LedgerMetalPriceEntity>()
                for (metal in metals.map { it.lowercase() }.distinct()) {
                    val quote = LedgerMetalApi.fetchUsdPerOunce(metal, force = true) ?: continue
                    val perGram = convertUsdPerOzToCurrencyPerGram(quote.usdPerTroyOunce, account.currency, current.exchangeRates)
                    if (perGram != null) {
                        updatedPrices.add(
                            LedgerMetalPriceEntity(
                                accountId = accountId,
                                metal = metal,
                                mode = "automatic",
                                manualPricePerGram = perGram.toPlainString(),
                                asOf = quote.fetchedAtMillis,
                                autoConsent = true,
                            ),
                        )
                    }
                }
                if (updatedPrices.isEmpty()) {
                    error = if (account.currency != "USD" && resolveRateMultiplier("USD", account.currency, current.exchangeRates) == null) {
                        "Add a USD/${account.currency} exchange rate first to convert live metal prices."
                    } else {
                        "Could not fetch live metal prices. Check your internet connection."
                    }
                } else {
                    val keys = updatedPrices.map { it.accountId to it.metal }.toSet()
                    val merged = current.metalPrices.filterNot { (it.accountId to it.metal.lowercase()) in keys } + updatedPrices
                    database.withTransaction { updatedPrices.forEach { database.ledger().upsert(it) } }
                    snapshot = current.copy(metalPrices = merged)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Could not fetch live metal prices."
            } finally {
                busy = false
            }
        }
    }

    fun updateMetalPrice(accountId: String, metal: String, pricePerGram: String?, asOfMillis: Long) {
        val current = snapshot ?: return
        if (busy) return
        val existing = current.metalPrices.firstOrNull { it.accountId == accountId && it.metal.equals(metal, true) }
        if (pricePerGram.isNullOrBlank()) {
            if (existing == null) return
            commit(current.copy(metalPrices = current.metalPrices.filterNot { it.accountId == accountId && it.metal.equals(metal, true) })) {
                database.ledger().delete(existing)
            }
            return
        }
        val next = LedgerMetalPriceEntity(accountId, metal.lowercase(), "manual", pricePerGram, asOfMillis, false)
        val list = current.metalPrices.filterNot { it.accountId == accountId && it.metal.equals(metal, true) } + next
        commit(current.copy(metalPrices = list)) { database.ledger().upsert(next) }
    }

    fun updateInvestmentUnrealized(accountId: String, newUnrealizedMinor: Long, dateMillis: Long) {
        val current = snapshot ?: return
        if (busy) return
        val account = current.accounts.firstOrNull { it.id == accountId } ?: return
        val prev = currentUnrealizedMinor(accountId, current.investmentEntries)
        val entry = LedgerInvestmentEntryEntity(
            id = UUID.randomUUID().toString(),
            accountId = accountId,
            date = dateMillis,
            enteredAt = System.currentTimeMillis(),
            kind = "valuation",
            amountMinor = newUnrealizedMinor,
            currency = account.currency,
            previousUnrealizedMinor = prev,
        )
        commit(current.copy(investmentEntries = current.investmentEntries + entry)) {
            database.ledger().insert(entry)
        }
    }

    fun realizeInvestmentGainLoss(accountId: String, signedAmountMinor: Long, dateMillis: Long) {
        val current = snapshot ?: return
        if (busy || signedAmountMinor == 0L) return
        val account = current.accounts.firstOrNull { it.id == accountId } ?: return
        val prev = currentUnrealizedMinor(accountId, current.investmentEntries)
        if (abs(signedAmountMinor) > abs(prev) || (signedAmountMinor > 0L && prev <= 0L) || (signedAmountMinor < 0L && prev >= 0L)) {
            error = "Realized amount must match the direction and not exceed unrealized gain/loss."
            return
        }
        val txId = UUID.randomUUID().toString()
        val existingCat = current.categories.firstOrNull { it.id.equals(INVESTMENT_GAIN_LOSS_CATEGORY_ID, true) }
        val insertCat = if (existingCat == null) {
            LedgerCategoryEntity(INVESTMENT_GAIN_LOSS_CATEGORY_ID, "Investment gains and losses", includeInTotals = true, systemImage = "chart.line.uptrend.xyaxis")
        } else null
        val ledgerEntry = LedgerEntry(
            id = txId,
            accountId = account.id,
            amountMinor = abs(signedAmountMinor),
            isExpense = signedAmountMinor < 0L,
            note = if (signedAmountMinor > 0L) "Realized investment gain" else "Realized investment loss",
            createdAt = dateMillis,
            isTransfer = false,
            categoryId = INVESTMENT_GAIN_LOSS_CATEGORY_ID,
            transactionId = txId,
        )
        val invEntry = LedgerInvestmentEntryEntity(
            id = UUID.randomUUID().toString(),
            accountId = accountId,
            date = dateMillis,
            enteredAt = System.currentTimeMillis(),
            kind = "realization",
            amountMinor = signedAmountMinor,
            currency = account.currency,
            previousUnrealizedMinor = prev,
            txIdsJson = org.json.JSONArray(listOf(txId)).toString(),
        )
        commit(
            current.copy(
                categories = if (insertCat != null) current.categories + insertCat else current.categories,
                entries = (listOf(ledgerEntry) + current.entries).sortedByDescending { it.createdAt },
                investmentEntries = current.investmentEntries + invEntry,
            ),
        ) {
            if (insertCat != null) database.ledger().insert(insertCat)
            database.ledger().insert(ledgerEntry)
            database.ledger().insert(invEntry)
        }
    }

    fun recordOtherAssetSale(request: OtherAssetSaleRequest) {
        val current = snapshot ?: return
        if (busy || request.proceedsMinor <= 0L) return
        val account = current.accounts.firstOrNull { it.id == request.accountId && it.type == "physicalAsset" } ?: return
        val dest = current.accounts.firstOrNull { it.id == request.destAccountId && it.isCashOrBank() && it.currency == account.currency } ?: return
        val pct = request.percent.toBigDecimalOrNull()?.takeIf { it.signum() > 0 && it <= BigDecimal(100) } ?: return
        val balance = current.balances?.get(account.id) ?: account.openingMinor
        val prevUnrealized = currentUnrealizedMinor(account.id, current.investmentEntries)
        val isFull = pct.compareTo(BigDecimal(100)) == 0
        val costBasis = if (isFull) balance else BigDecimal(balance).multiply(pct).divide(BigDecimal(100), 0, java.math.RoundingMode.HALF_UP).longValueExact()
        val unrealizedReduction = if (isFull) prevUnrealized else BigDecimal(prevUnrealized).multiply(pct).divide(BigDecimal(100), 0, java.math.RoundingMode.HALF_UP).longValueExact()
        val realizedGain = request.proceedsMinor - costBasis
        val saleId = UUID.randomUUID().toString()
        val newEntries = mutableListOf<LedgerEntry>()
        val txIds = mutableListOf<String>()
        var insertCat: LedgerCategoryEntity? = null
        if (realizedGain != 0L) {
            val gainTxId = UUID.randomUUID().toString()
            txIds.add(gainTxId)
            if (current.categories.none { it.id.equals(INVESTMENT_GAIN_LOSS_CATEGORY_ID, true) }) {
                insertCat = LedgerCategoryEntity(INVESTMENT_GAIN_LOSS_CATEGORY_ID, "Investment gains and losses", includeInTotals = true, systemImage = "chart.line.uptrend.xyaxis")
            }
            newEntries.add(
                LedgerEntry(gainTxId, account.id, abs(realizedGain), realizedGain < 0L,
                    if (realizedGain > 0L) "Realized asset gain" else "Realized asset loss",
                    request.dateMillis, false, INVESTMENT_GAIN_LOSS_CATEGORY_ID, gainTxId, assetTradeId = saleId),
            )
        }
        val transferTxId = UUID.randomUUID().toString()
        txIds.add(transferTxId)
        val label = "Asset sale · ${account.name}"
        newEntries.add(LedgerEntry(UUID.randomUUID().toString(), account.id, request.proceedsMinor, true, label, request.dateMillis, true, transactionId = transferTxId, assetTradeId = saleId))
        newEntries.add(LedgerEntry(UUID.randomUUID().toString(), dest.id, request.proceedsMinor, false, label, request.dateMillis, true, transactionId = transferTxId, assetTradeId = saleId))
        val invEntry = LedgerInvestmentEntryEntity(
            id = saleId,
            accountId = account.id,
            date = request.dateMillis,
            enteredAt = System.currentTimeMillis(),
            kind = "sale",
            amountMinor = realizedGain,
            currency = account.currency,
            previousUnrealizedMinor = prevUnrealized,
            unrealizedReductionMinor = unrealizedReduction,
            saleCostBasisMinor = costBasis,
            saleProceedsMinor = request.proceedsMinor,
            saleDestAccountId = dest.id,
            txIdsJson = org.json.JSONArray(txIds).toString(),
        )
        commit(
            current.copy(
                categories = if (insertCat != null) current.categories + insertCat else current.categories,
                entries = (newEntries.asReversed() + current.entries).sortedByDescending { it.createdAt },
                investmentEntries = current.investmentEntries + invEntry,
            ),
        ) {
            if (insertCat != null) database.ledger().insert(insertCat)
            database.ledger().insertAll(newEntries)
            database.ledger().insert(invEntry)
        }
    }

    fun recordAssetTrade(request: AssetTradeRequest) {
        val current = snapshot ?: return
        if (busy) return
        val trade = current.assetTrade(request)
        if (trade == null) {
            error = "Check the quantity, cost and account for this trade."
            return
        }
        val accounts = current.accounts.map { if (it.id == request.assetId) trade.account else it }
        commit(current.copy(accounts = accounts, entries = trade.entries.asReversed() + current.entries)) {
            database.ledger().update(trade.account)
            database.ledger().insertAll(trade.entries)
        }
    }

    fun saveTransfer(
        from: LedgerAccount,
        to: LedgerAccount,
        fromMinor: Long,
        toMinor: Long,
        note: String,
        createdAt: Long = System.currentTimeMillis(),
    ) {
        val current = snapshot ?: return
        if (busy) return
        if (from.id == to.id || fromMinor <= 0L || toMinor <= 0L) {
            error = "Choose two different accounts and positive amounts."
            return
        }
        if (from.currency == to.currency) {
            val result = LedgerBalances.sameCurrencyTransfer(
                outflows = listOf(TransferLeg(from.id, fromMinor)),
                inflows = listOf(TransferLeg(to.id, toMinor)),
                requireDistinctAccounts = true,
            )
            if (result.error != null) {
                error = "Same-currency transfer legs must match and be positive."
                return
            }
        }
        val transactionId = UUID.randomUUID().toString()
        val labelOut = note.ifBlank { "Transfer to ${to.name}" }
        val labelIn = note.ifBlank { "Transfer from ${from.name}" }
        val entries = listOf(
            LedgerEntry(UUID.randomUUID().toString(), from.id, fromMinor, true, labelOut, createdAt, isTransfer = true, transactionId = transactionId),
            LedgerEntry(UUID.randomUUID().toString(), to.id, toMinor, false, labelIn, createdAt, isTransfer = true, transactionId = transactionId),
        )
        commit(current.copy(entries = (entries.asReversed() + current.entries).sortedByDescending { it.createdAt })) {
            database.ledger().insertAll(entries)
        }
    }

    fun updateTransfer(
        existing: LedgerEntry,
        from: LedgerAccount,
        to: LedgerAccount,
        fromMinor: Long,
        toMinor: Long,
        note: String,
        createdAt: Long = System.currentTimeMillis(),
    ) {
        val current = snapshot ?: return
        if (busy) return
        if (from.id == to.id || fromMinor <= 0L || toMinor <= 0L) {
            error = "Choose two different accounts and positive amounts."
            return
        }
        if (from.currency == to.currency) {
            val check = LedgerBalances.sameCurrencyTransfer(
                outflows = listOf(TransferLeg(from.id, fromMinor)),
                inflows = listOf(TransferLeg(to.id, toMinor)),
                requireDistinctAccounts = true,
            )
            if (check.error != null) {
                error = "Same-currency transfer legs must match and be positive."
                return
            }
        }
        val result = applyTransferUpdate(current, existing, from, to, fromMinor, toMinor, note, createdAt)
        if (result == null) {
            error = "This transfer cannot be edited directly."
            return
        }
        commit(result.snapshot) {
            result.updatedEntries.forEach { database.ledger().update(it) }
            if (result.insertedEntries.isNotEmpty()) database.ledger().insertAll(result.insertedEntries)
            result.updatedReceipts.forEach { database.ledger().update(it) }
            result.deletedEntries.forEach { database.ledger().delete(it) }
        }
    }

    var hasRecovery by mutableStateOf(getApplication<Application>().getDatabasePath(RECOVERY_DATABASE).exists())
        private set

    private suspend fun saveRecovery(current: LedgerSnapshot) {
        if (current.isEmptyForImport()) return
        withContext(Dispatchers.IO) {
            val recovery = openLedgerDatabase(getApplication(), RECOVERY_DATABASE)
            try {
                recovery.withTransaction {
                    recovery.ledger().clearAllData()
                    recovery.ledger().insertBackup(current)
                }
            } finally {
                recovery.close()
            }
        }
        hasRecovery = true
    }

    suspend fun applyBackup(action: BackupAction): String {
        val current = snapshot ?: return "Ledger is not loaded."
        if (busy || isLocked) return "Unlock the ledger and wait for other changes to finish."
        busy = true
        try {
            val next = when (action) {
                BackupAction.DeleteRecovery -> {
                    val deleted = withContext(Dispatchers.IO) {
                        getApplication<Application>().deleteDatabase(RECOVERY_DATABASE)
                    }
                    if (!deleted) return "Could not delete the recovery copy."
                    hasRecovery = false
                    return "Recovery copy deleted."
                }
                BackupAction.Recover -> withContext(Dispatchers.IO) {
                    val recovery = openLedgerDatabase(getApplication(), RECOVERY_DATABASE)
                    try {
                        recovery.readLedger().also { check(!it.isEmptyForImport()) }
                    } finally {
                        recovery.close()
                    }
                }
                BackupAction.Erase -> LedgerSnapshot(emptyList(), emptyList())
                is BackupAction.Import -> {
                    val incoming = withContext(Dispatchers.Default) { parseV1BackupJson(action.json) }
                        ?: return "Invalid or unsupported backup. No data was changed."
                    if (action.merge) {
                        try {
                            mergeSnapshots(current, incoming)
                        } catch (e: IllegalArgumentException) {
                            return e.message ?: "Incompatible accounts."
                        }
                    } else incoming
                }
            }
            if (next.balances == null) return "A balance is outside the supported range."
            if (isLocked) return "Unlock the ledger and retry."
            if (action == BackupAction.Erase || (action is BackupAction.Import && !action.merge)) {
                saveRecovery(current)
            }
            if (isLocked) return "Unlock the ledger and retry."
            withContext(kotlinx.coroutines.NonCancellable) {
                database.withTransaction {
                    database.ledger().clearAllData()
                    database.ledger().insertBackup(next)
                }
                snapshot = next
                dismissUndo()
                dismissScheduleUndo()
            }
            return when {
                action == BackupAction.Erase -> "Ledger erased. A recovery copy was saved."
                action is BackupAction.Import && action.merge ->
                    "Merged ${next.accounts.size - current.accounts.size} new accounts and ${next.entries.size - current.entries.size} new entries."
                else -> "Restored ${next.accounts.size} accounts, ${next.entries.size} entries and ${next.receipts.size} receipts."
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return "Could not complete the operation. The original ledger was kept."
        } finally {
            busy = false
        }
    }

    fun addCategory(name: String, parentId: String?, includeInTotals: Boolean) {
        saveCategory(null, name, parentId, includeInTotals, "tag")
    }

    fun saveCategory(existingId: String?, name: String, parentId: String?, includeInTotals: Boolean, systemImage: String) {
        val current = snapshot ?: return
        val trimmed = LedgerStoreReducers.normalizeCategoryName(name)
        if (busy || trimmed.isEmpty()) return
        val categoryId = existingId ?: UUID.randomUUID().toString()
        val categoryNodes = current.categories.map(LedgerCategoryEntity::toCategoryNode)
        if (!LedgerStoreReducers.validateCategoryParent(categoryId, parentId, categoryNodes.associateBy { it.id })) {
            error = "Choose a valid parent category without a cycle."
            return
        }
        if (LedgerStoreReducers.hasDuplicateCategorySiblingName(categoryId, parentId, trimmed, categoryNodes)) {
            error = "A category with this name already exists here."
            return
        }
        if (existingId != null) {
            val existing = current.categories.firstOrNull { it.id == existingId } ?: return
            val updated = existing.copy(name = trimmed, parentId = parentId, includeInTotals = includeInTotals, systemImage = systemImage)
            commit(current.copy(categories = current.categories.map { if (it.id == existing.id) updated else it })) {
                database.ledger().update(updated)
            }
        } else {
            val item = LedgerCategoryEntity(categoryId, trimmed, parentId, includeInTotals, false, systemImage)
            commit(current.copy(categories = current.categories + item)) { database.ledger().insert(item) }
        }
    }

    fun setCategoryArchived(category: LedgerCategoryEntity, archived: Boolean) {
        val current = snapshot ?: return
        if (busy) return
        val existing = current.categories.firstOrNull { it.id == category.id } ?: return
        val updated = existing.copy(isArchived = archived)
        commit(current.copy(categories = current.categories.map { if (it.id == updated.id) updated else it })) {
            database.ledger().update(updated)
        }
    }

    fun toggleAccountIncludeInTotals(account: LedgerAccount) {
        val current = snapshot ?: return
        if (busy) return
        val updated = account.copy(includeInTotals = !account.includeInTotals)
        val accounts = current.accounts.map { if (it.id == account.id) updated else it }
        commit(current.copy(accounts = accounts)) { database.ledger().update(updated) }
    }

    fun adjustAccountBalance(
        account: LedgerAccount,
        targetMinor: Long,
        countAsTransaction: Boolean = true,
        note: String = "Balance adjustment",
    ) {
        val current = snapshot ?: return
        val currentBalance = current.balances?.get(account.id) ?: account.openingMinor
        val delta = try {
            Math.subtractExact(targetMinor, currentBalance)
        } catch (_: ArithmeticException) {
            null
        }
        if (delta == null || delta == Long.MIN_VALUE) {
            error = "This adjustment exceeds the supported range."
            return
        }
        if (busy || delta == 0L) return
        if (!countAsTransaction) {
            val newOpening = try {
                Math.addExact(account.openingMinor, delta)
            } catch (_: ArithmeticException) {
                error = "This adjustment exceeds the supported range."
                return
            }
            val updated = account.copy(openingMinor = newOpening)
            commit(current.copy(accounts = current.accounts.map { if (it.id == updated.id) updated else it })) {
                database.ledger().update(updated)
            }
            return
        }
        val existing = current.categories.find { it.id.equals(LedgerCategories.BALANCE_ADJUSTMENT_ID, ignoreCase = true) }
        val adjustment = existing ?: LedgerCategoryEntity(
            LedgerCategories.BALANCE_ADJUSTMENT_ID, "Modified Bal.", includeInTotals = false,
        )
        val entry = LedgerEntry(
            id = UUID.randomUUID().toString(),
            accountId = account.id,
            amountMinor = abs(delta),
            isExpense = delta < 0L,
            note = note.ifBlank { "Balance adjustment" },
            createdAt = System.currentTimeMillis(),
            isTransfer = false,
            categoryId = adjustment.id,
        )
        val categories = if (existing == null) current.categories + adjustment else current.categories
        commit(current.copy(entries = listOf(entry) + current.entries, categories = categories)) {
            if (existing == null) database.ledger().insert(adjustment)
            database.ledger().insert(entry)
        }
    }

    fun toggleCategoryInclude(item: CategoryUiItem) {
        val current = snapshot ?: return
        val existing = current.categories.firstOrNull { it.id == item.id } ?: return
        val updated = existing.copy(includeInTotals = !existing.includeInTotals)
        commit(current.copy(categories = current.categories.map { if (it.id == updated.id) updated else it })) {
            database.ledger().update(updated)
        }
    }

    fun deleteCategory(item: CategoryUiItem) {
        val current = snapshot ?: return
        val existing = current.categories.firstOrNull { it.id == item.id } ?: return
        if (current.categories.any { it.parentId == item.id } || current.entries.any { it.categoryId == item.id } ||
            current.budgets.any { it.categoryId == item.id }) {
            error = "This category is still used by a subcategory, transaction or budget."
            return
        }
        commit(current.copy(categories = current.categories.filterNot { it.id == existing.id })) {
            database.ledger().delete(existing)
        }
    }

    fun addBudget(categoryId: String, currency: String, limitMinor: Long, month: Int, rollover: Boolean) {
        val current = snapshot ?: return
        if (busy) return
        val existing = current.budgets.find {
            it.categoryId == categoryId && it.currency == currency && it.activeIn(month)
        }
        if (existing != null) {
            if (rollover && !PocketLedgerTierPolicy.canUseRollover(existing.rollover, pro.hasProAccess)) {
                pro.requestUpgrade(ProFeature.BUDGET_ROLLOVER)
                error = "Budget rollover requires Pocket Ledger Pro."
                return
            }
            val validLimitChange = LedgerStoreReducers.validateBudgetLimitChange(
                limitMinorUnits = limitMinor,
                budgetCurrency = existing.currency,
                limitCurrency = currency,
                budgetExists = existing.activeIn(month),
                dateNotFuture = month <= currentMonthKey(),
                budgetStartedBeforeMonthEnd = existing.startMonth <= month,
                monthAlreadyArchived = current.budgetHistory.any { it.budgetId == existing.id && it.month == month },
            )
            if (!validLimitChange) {
                error = "This budget limit cannot be changed for that month."
                return
            }
            val limit = LedgerBudgetLimitEntity(existing.id, month, limitMinor)
            val changes = current.budgetLimits.filterNot { it.budgetId == existing.id && it.month == month } + limit
            val updatedBudget = if (existing.rollover != rollover) existing.copy(rollover = rollover) else existing
            val nextBudgets = if (updatedBudget !== existing) {
                current.budgets.map { if (it.id == existing.id) updatedBudget else it }
            } else current.budgets
            commit(current.copy(budgets = nextBudgets, budgetLimits = changes)) {
                if (updatedBudget !== existing) database.ledger().update(updatedBudget)
                database.ledger().insert(limit)
            }
        } else {
            val activeBudgets = current.budgets.count { it.endMonth == null }
            if (!PocketLedgerTierPolicy.canCreateBudget(activeBudgets, pro.hasProAccess)) {
                pro.requestUpgrade(ProFeature.BUDGETS)
                error = "Free plan supports up to ${PocketLedgerTierPolicy.FREE_BUDGET_LIMIT} budgets. Upgrade to Pro for unlimited budgets."
                return
            }
            if (rollover && !PocketLedgerTierPolicy.canUseRollover(false, pro.hasProAccess)) {
                pro.requestUpgrade(ProFeature.BUDGET_ROLLOVER)
                error = "Budget rollover requires Pocket Ledger Pro."
                return
            }
            val categoryExists = current.categories.any { it.id == categoryId && !it.isArchived }
            if (!LedgerStoreReducers.validateBudgetInput(categoryExists, limitMinor, currency, currency)) {
                error = "Choose an active category and enter a positive budget limit."
                return
            }
            if (month != currentMonthKey()) {
                error = "New budgets start in the current month."
                return
            }
            val item = LedgerBudgetEntity(UUID.randomUUID().toString(), categoryId, currency, limitMinor, rollover, month)
            commit(current.copy(budgets = current.budgets + item)) { database.ledger().insert(item) }
        }
    }

    fun deleteBudget(item: BudgetUiItem) {
        val current = snapshot ?: return
        if (busy) return
        val existing = current.budgets.firstOrNull { it.id == item.id } ?: return
        val archived = existing.copy(endMonth = currentMonthKey())
        commit(current.copy(budgets = current.budgets.map { if (it.id == existing.id) archived else it })) {
            database.ledger().update(archived)
        }
    }

    fun saveLoan(request: LoanSaveRequest) {
        val current = snapshot ?: return
        if (busy || request.personName.isBlank() || request.principalMinor <= 0L) return
        if (request.existingId != null) {
            val existing = current.loans.firstOrNull { it.id == request.existingId } ?: return
            val updated = existing.copy(
                personName = request.personName.trim(),
                contactId = request.contactId,
                hiddenFromPeople = false,
                dueDate = request.dueDate,
                note = request.note,
            )
            commit(current.copy(loans = current.loans.map { if (it.id == updated.id) updated else it })) {
                database.ledger().update(updated)
            }
            return
        }
        val loanId = UUID.randomUUID().toString()
        val txId = UUID.randomUUID().toString()
        val fundingEntry = if (request.fundingMode == "cashMovement" && request.fundingAccountId != null) {
            val account = current.accounts.firstOrNull { it.id == request.fundingAccountId && it.isCashOrBank() } ?: return
            val converted = convertWithSavedRates(request.principalMinor, request.currency, account.currency, current.exchangeRates)
                ?: run {
                    error = "Add an exchange rate for ${request.currency}/${account.currency} first."
                    return
                }
            LedgerEntry(
                id = UUID.randomUUID().toString(),
                accountId = account.id,
                amountMinor = converted.first,
                isExpense = request.isLent,
                note = request.note?.takeIf { it.isNotBlank() } ?: "Loan funding · ${request.personName.trim()}",
                createdAt = request.startedAt,
                isTransfer = true,
                transactionId = txId,
                loanId = loanId,
            )
        } else null
        val item = LedgerLoanEntity(
            id = loanId,
            personName = request.personName.trim(),
            currency = request.currency,
            isLent = request.isLent,
            principalMinor = request.principalMinor,
            settledMinor = 0L,
            contactId = request.contactId,
            hiddenFromPeople = false,
            note = request.note,
            startedAt = request.startedAt,
            dueDate = request.dueDate,
            fundingMode = request.fundingMode,
            fundingAccountId = fundingEntry?.accountId,
            fundingTransactionId = if (fundingEntry != null || request.fundingMode == "expensePaidForBorrower") txId else null,
        )
        commit(current.copy(loans = current.loans + item, entries = listOfNotNull(fundingEntry) + current.entries)) {
            database.ledger().insert(item)
            if (fundingEntry != null) database.ledger().insert(fundingEntry)
        }
    }

    fun recordLoanPayment(
        loan: LedgerLoanEntity,
        loanAmountMinor: Long,
        accountAmountMinor: Long,
        accountId: String,
        dateMillis: Long,
    ) {
        val current = snapshot ?: return
        if (busy) return
        val existing = current.loans.firstOrNull { it.id == loan.id } ?: return
        val account = current.accounts.firstOrNull { it.id == accountId && it.isCashOrBank() } ?: return
        val allowed = LedgerStoreReducers.canRecordLoanPayment(
            existing.principalMinor,
            existing.settledMinor,
            loanAmountMinor,
        )
        val total = LedgerLoans.settledAfterPayment(existing.principalMinor, existing.settledMinor, loanAmountMinor)
        if (!allowed || total == null || accountAmountMinor <= 0L) {
            error = "Enter a positive payment no larger than the outstanding loan."
            return
        }
        val txId = UUID.randomUUID().toString()
        val payEntity = LedgerLoanPaymentEntity(
            id = UUID.randomUUID().toString(),
            loanId = existing.id,
            date = dateMillis,
            amountMinor = loanAmountMinor,
            transactionId = txId,
        )
        val entry = LedgerEntry(
            id = UUID.randomUUID().toString(),
            accountId = account.id,
            amountMinor = accountAmountMinor,
            isExpense = !existing.isLent,
            note = "Loan settlement · ${existing.personName}",
            createdAt = dateMillis,
            isTransfer = true,
            transactionId = txId,
            loanId = existing.id,
        )
        val updated = existing.copy(settledMinor = total)
        commit(
            current.copy(
                loans = current.loans.map { if (it.id == updated.id) updated else it },
                loanPayments = listOf(payEntity) + current.loanPayments,
                entries = listOf(entry) + current.entries,
            ),
        ) {
            database.ledger().update(updated)
            database.ledger().insert(payEntity)
            database.ledger().insert(entry)
        }
    }

    fun removeLoanPayment(loan: LedgerLoanEntity, payment: LedgerLoanPaymentEntity) {
        val current = snapshot ?: return
        if (busy) return
        val existing = current.loans.firstOrNull { it.id == loan.id } ?: return
        val updatedLoan = existing.copy(settledMinor = maxOf(0L, existing.settledMinor - payment.amountMinor))
        val linkedEntries = current.entries.filter { payment.transactionId != null && (it.transactionId == payment.transactionId || it.id == payment.transactionId) }
        commit(
            current.copy(
                loans = current.loans.map { if (it.id == updatedLoan.id) updatedLoan else it },
                loanPayments = current.loanPayments.filterNot { it.id == payment.id },
                entries = current.entries.filterNot { e -> linkedEntries.any { it.id == e.id } },
            ),
        ) {
            database.ledger().update(updatedLoan)
            database.ledger().delete(payment)
            linkedEntries.forEach { database.ledger().delete(it) }
        }
    }

    fun settlePersonLoans(group: LoanPersonGroup, currency: String, accountId: String, dateMillis: Long) {
        val current = snapshot ?: return
        if (busy) return
        val openLoans = group.loans.filter { it.currency == currency && !it.isClosed() }
            .sortedBy { it.startedAt }
        if (openLoans.isEmpty()) return
        val settlementId = UUID.randomUUID().toString()
        val lentLoans = openLoans.filter { it.isLent }.toMutableList()
        val borrowedLoans = openLoans.filter { !it.isLent }.toMutableList()
        val remaining = openLoans.associate { it.id to it.outstandingMinor() }.toMutableMap()
        val newPayments = mutableListOf<LedgerLoanPaymentEntity>()
        val newEntries = mutableListOf<LedgerEntry>()

        // 1. Offset reciprocal loans first (no cash movement).
        var li = 0
        var bi = 0
        while (li < lentLoans.size && bi < borrowedLoans.size) {
            val lLoan = lentLoans[li]
            val bLoan = borrowedLoans[bi]
            val lRem = remaining.getValue(lLoan.id)
            val bRem = remaining.getValue(bLoan.id)
            val offset = minOf(lRem, bRem)
            if (offset > 0L) {
                newPayments.add(LedgerLoanPaymentEntity(UUID.randomUUID().toString(), lLoan.id, dateMillis, offset, null, settlementId))
                newPayments.add(LedgerLoanPaymentEntity(UUID.randomUUID().toString(), bLoan.id, dateMillis, offset, null, settlementId))
                remaining[lLoan.id] = lRem - offset
                remaining[bLoan.id] = bRem - offset
            }
            if (remaining.getValue(lLoan.id) == 0L) li++
            if (remaining.getValue(bLoan.id) == 0L) bi++
        }

        // 2. Settle remaining open loans via selected cash/bank account.
        val leftover = openLoans.filter { remaining.getValue(it.id) > 0L }
        if (leftover.isNotEmpty()) {
            val account = current.accounts.firstOrNull { it.id == accountId && it.isCashOrBank() } ?: return
            for (loan in leftover) {
                val rem = remaining.getValue(loan.id)
                val converted = convertWithSavedRates(rem, currency, account.currency, current.exchangeRates)
                    ?: run {
                        error = "Add an exchange rate for $currency/${account.currency} first."
                        return
                    }
                val txId = UUID.randomUUID().toString()
                newPayments.add(LedgerLoanPaymentEntity(UUID.randomUUID().toString(), loan.id, dateMillis, rem, txId, settlementId))
                newEntries.add(
                    LedgerEntry(
                        id = UUID.randomUUID().toString(),
                        accountId = account.id,
                        amountMinor = converted.first,
                        isExpense = !loan.isLent,
                        note = "Person settlement · ${group.name}",
                        createdAt = dateMillis,
                        isTransfer = true,
                        transactionId = txId,
                        loanId = loan.id,
                    ),
                )
                remaining[loan.id] = 0L
            }
        }

        val addedByLoan = newPayments.groupBy { it.loanId }.mapValues { (_, list) -> list.sumOf { it.amountMinor } }
        val updatedLoans = current.loans.map { loan ->
            val added = addedByLoan[loan.id] ?: 0L
            if (added > 0L) loan.copy(settledMinor = minOf(loan.principalMinor, loan.settledMinor + added)) else loan
        }
        commit(
            current.copy(
                loans = updatedLoans,
                loanPayments = newPayments + current.loanPayments,
                entries = newEntries + current.entries,
            ),
        ) {
            updatedLoans.filter { it.id in addedByLoan }.forEach { database.ledger().update(it) }
            newPayments.forEach { database.ledger().insert(it) }
            if (newEntries.isNotEmpty()) database.ledger().insertAll(newEntries)
        }
    }

    fun undoLoanSettlement(settlementId: String) {
        val current = snapshot ?: return
        if (busy) return
        val toRemove = current.loanPayments.filter { it.settlementId == settlementId }
        if (toRemove.isEmpty()) return
        val txIds = toRemove.mapNotNull { it.transactionId }.toSet()
        val removedByLoan = toRemove.groupBy { it.loanId }.mapValues { (_, list) -> list.sumOf { it.amountMinor } }
        val updatedLoans = current.loans.map { loan ->
            val dec = removedByLoan[loan.id] ?: 0L
            if (dec > 0L) loan.copy(settledMinor = maxOf(0L, loan.settledMinor - dec)) else loan
        }
        val entriesToRemove = current.entries.filter { (it.transactionId != null && it.transactionId in txIds) || it.id in txIds }
        commit(
            current.copy(
                loans = updatedLoans,
                loanPayments = current.loanPayments.filterNot { it.settlementId == settlementId },
                entries = current.entries.filterNot { e -> entriesToRemove.any { it.id == e.id } },
            ),
        ) {
            updatedLoans.filter { it.id in removedByLoan }.forEach { database.ledger().update(it) }
            database.ledger().deleteLoanPaymentsBySettlement(settlementId)
            entriesToRemove.forEach { database.ledger().delete(it) }
        }
    }

    fun resolveLoanWithoutPayment(loan: LedgerLoanEntity) {
        val current = snapshot ?: return
        if (busy) return
        val existing = current.loans.firstOrNull { it.id == loan.id } ?: return
        if (!LedgerStoreReducers.canResolveLoans(listOf(existing.principalMinor), listOf(existing.settledMinor), 1)) return
        val updated = existing.copy(settledMinor = existing.principalMinor, resolvedAt = System.currentTimeMillis())
        commit(current.copy(loans = current.loans.map { if (it.id == updated.id) updated else it })) {
            database.ledger().update(updated)
        }
    }

    fun resolvePersonLoansWithoutPayment(group: LoanPersonGroup, currency: String) {
        val current = snapshot ?: return
        if (busy) return
        val now = System.currentTimeMillis()
        val targets = group.loans.filter { it.currency == currency && !it.isClosed() }
        if (!LedgerStoreReducers.canResolveLoans(targets.map { it.principalMinor }, targets.map { it.settledMinor }, targets.size)) return
        val targetIds = targets.map { it.id }.toSet()
        if (targetIds.isEmpty()) return
        val updatedLoans = current.loans.map { loan ->
            if (loan.id in targetIds) loan.copy(settledMinor = loan.principalMinor, resolvedAt = now) else loan
        }
        commit(current.copy(loans = updatedLoans)) {
            updatedLoans.filter { it.id in targetIds }.forEach { database.ledger().update(it) }
        }
    }

    fun deleteLoan(loan: LedgerLoanEntity) {
        val current = snapshot ?: return
        val existing = current.loans.firstOrNull { it.id == loan.id } ?: return
        if (current.entries.any { it.loanId == loan.id } || current.loanPayments.any { it.loanId == loan.id }) {
            error = "Loans with linked transactions or payments cannot be deleted."
            return
        }
        commit(current.copy(loans = current.loans.filterNot { it.id == existing.id })) {
            database.ledger().delete(existing)
        }
    }

    fun saveExchangeRate(base: String, quote: String, rateText: String) {
        val current = snapshot ?: return
        if (busy) return
        val normalizedRate = LedgerStoreReducers.normalizeExchangeRateText(rateText)
        if (!LedgerStoreReducers.validateExchangeRate(base, quote, normalizedRate)) {
            error = "Enter a valid positive exchange rate for two currencies."
            return
        }
        val existing = current.exchangeRates.firstOrNull {
            LedgerStoreReducers.isSameExchangeRatePair(base, quote, it.baseCurrency, it.quoteCurrency)
        }
        val id = existing?.id ?: "$base-$quote"
        val item = LedgerExchangeRateEntity(id, base, quote, normalizedRate)
        val duplicates = current.exchangeRates.filter {
            LedgerStoreReducers.isSameExchangeRatePair(base, quote, it.baseCurrency, it.quoteCurrency)
        }.filterNot { it.id == id }
        val updated = current.exchangeRates.filterNot { it.id == id || it in duplicates } + item
        commit(current.copy(exchangeRates = updated)) {
            duplicates.forEach { database.ledger().delete(it) }
            database.ledger().upsert(item)
        }
    }

    fun deleteExchangeRate(item: ExchangeRateUiItem) {
        val current = snapshot ?: return
        val existing = current.exchangeRates.firstOrNull { it.id == item.id } ?: return
        commit(current.copy(exchangeRates = current.exchangeRates.filterNot { it.id == existing.id })) {
            database.ledger().delete(existing)
        }
    }

    fun saveSavingsGoal(
        existingId: String?,
        name: String,
        currency: String,
        targetMinor: Long,
        targetDate: Long?,
        initialSavedMinor: Long = 0L,
    ) {
        val current = snapshot ?: return
        if (busy) return
        val existing = existingId?.let { id -> current.savingsGoals.firstOrNull { it.id == id } }
        val normalizedName = LedgerStoreReducers.normalizeSavingsGoalName(name)
        val targetCurrency = existing?.currency ?: currency
        val savedMinor = existing?.savedMinor ?: initialSavedMinor.coerceAtLeast(0L)
        if (!LedgerStoreReducers.validateSavingsGoalInput(
                normalizedName,
                targetMinor,
                targetCurrency,
                savedMinor,
                existing?.currency ?: targetCurrency,
                existing?.savedMinor,
                existing?.currency,
            )
        ) {
            error = "Enter a name and positive savings goal in one currency."
            return
        }
        if (existing != null) {
            val updated = existing.copy(name = normalizedName, targetMinor = targetMinor, targetDate = targetDate)
            commit(current.copy(savingsGoals = current.savingsGoals.map { if (it.id == updated.id) updated else it })) {
                database.ledger().update(updated)
            }
        } else {
            val goal = LedgerSavingsGoalEntity(UUID.randomUUID().toString(), normalizedName, targetCurrency, targetMinor, 0L, targetDate)
            commit(current.copy(savingsGoals = current.savingsGoals + goal)) { database.ledger().insert(goal) }
        }
    }

    fun contributeSavingsGoal(item: SavingsGoalUiItem, amountMinor: Long, accountId: String?) {
        val current = snapshot ?: return
        if (busy) return
        val existing = current.savingsGoals.firstOrNull { it.id == item.id } ?: return
        val saved = LedgerSavings.balanceAfterChange(existing.savedMinor, amountMinor)
        if (saved == null) {
            error = "This change would put your savings outside the supported range."
            return
        }
        val updated = existing.copy(savedMinor = saved)
        val payment = accountId?.let { id ->
            val account = current.accounts.find { it.id == id && it.canSettle(existing.currency) } ?: return
            LedgerEntry(
                UUID.randomUUID().toString(), account.id, kotlin.math.abs(amountMinor), amountMinor > 0,
                "Savings · ${existing.name}", System.currentTimeMillis(), isTransfer = true, savingsGoalId = existing.id,
            )
        }
        val goals = current.savingsGoals.map { if (it.id == updated.id) updated else it }
        commit(current.copy(savingsGoals = goals, entries = listOfNotNull(payment) + current.entries)) {
            database.ledger().update(updated)
            if (payment != null) database.ledger().insert(payment)
        }
    }

    fun deleteSavingsGoal(item: SavingsGoalUiItem) {
        val current = snapshot ?: return
        val existing = current.savingsGoals.firstOrNull { it.id == item.id } ?: return
        if (current.entries.any { it.savingsGoalId == item.id }) {
            error = "Goals with linked transactions cannot be deleted."
            return
        }
        commit(current.copy(savingsGoals = current.savingsGoals.filterNot { it.id == existing.id })) {
            database.ledger().delete(existing)
        }
    }

    fun saveSchedule(item: LedgerScheduleEntity) {
        val current = snapshot ?: return
        if (busy || item.amountMinor <= 0L) return
        val existingItem = current.schedules.firstOrNull { it.id == item.id }
        val enabledCount = current.schedules.count { it.isEnabled }
        if (!PocketLedgerTierPolicy.canActivateSchedule(
                isEnabled = item.isEnabled,
                isAlreadyEnabled = existingItem?.isEnabled == true,
                enabledCount = enabledCount,
                hasPro = pro.hasProAccess,
            )
        ) {
            pro.requestUpgrade(ProFeature.SCHEDULES)
            error = "Free plan supports up to ${PocketLedgerTierPolicy.FREE_ENABLED_SCHEDULE_LIMIT} active schedules. Upgrade to Pro for more."
            return
        }
        val existing = existingItem != null
        val schedules = if (existing) current.schedules.map { if (it.id == item.id) item else it }
            else current.schedules + item
        commit(current.copy(schedules = schedules)) {
            if (existing) database.ledger().update(item) else database.ledger().insert(item)
        }
    }

    fun toggleSchedule(item: ScheduledUiItem) {
        val current = snapshot ?: return
        val existing = current.schedules.firstOrNull { it.id == item.id } ?: return
        val nextEnabled = !existing.isEnabled
        if (!PocketLedgerTierPolicy.canActivateSchedule(
                isEnabled = nextEnabled,
                isAlreadyEnabled = existing.isEnabled,
                enabledCount = current.schedules.count { it.isEnabled },
                hasPro = pro.hasProAccess,
            )
        ) {
            pro.requestUpgrade(ProFeature.SCHEDULES)
            error = "Free plan supports up to ${PocketLedgerTierPolicy.FREE_ENABLED_SCHEDULE_LIMIT} active schedules. Upgrade to Pro for more."
            return
        }
        val updated = existing.copy(isEnabled = nextEnabled)
        commit(current.copy(schedules = current.schedules.map { if (it.id == updated.id) updated else it })) {
            database.ledger().update(updated)
        }
    }

    private var scheduledUndo by mutableStateOf<ScheduleRecord?>(null)

    fun recordDueSchedules() {
        val current = snapshot ?: return
        if (busy || isLocked || error != null || editor != null) return
        val records = dueScheduleRecords(current.schedules, System.currentTimeMillis())
        if (records.isEmpty()) return
        val updates = records.associateBy { it.before.id }
        commit(current.copy(
            entries = (records.flatMap { it.entries } + current.entries).sortedByDescending { it.createdAt },
            schedules = current.schedules.map { updates[it.id]?.after ?: it },
        ), onSuccess = {
            updates.values.forEach { getApplication<Application>().notifyRecorded(it.before) }
        }) {
            records.forEach { record -> record.entries.forEach { database.ledger().insert(it) } }
            updates.values.forEach { database.ledger().update(it.after) }
        }
    }

    fun canUndoSchedule(current: LedgerSnapshot): Boolean {
        val record = scheduledUndo ?: return false
        return record.after in current.schedules && current.entries.containsAll(record.entries) &&
            current.receipts.none { receipt -> record.entries.any { it.id == receipt.entryId } }
    }

    fun dismissScheduleUndo() { scheduledUndo = null }

    fun undoSchedule() {
        val current = snapshot ?: return
        val record = scheduledUndo ?: return
        if (!canUndoSchedule(current)) return
        commit(current.copy(
            entries = current.entries - record.entries.toSet(),
            schedules = current.schedules.map { if (it == record.after) record.before else it },
        ), onSuccess = ::dismissScheduleUndo) {
            record.entries.forEach { database.ledger().delete(it) }
            database.ledger().update(record.before)
        }
    }

    fun toggleScheduleEntity(schedule: LedgerScheduleEntity) {
        val current = snapshot ?: return
        val existing = current.schedules.firstOrNull { it.id == schedule.id } ?: return
        val nextEnabled = !existing.isEnabled
        if (!PocketLedgerTierPolicy.canActivateSchedule(
                isEnabled = nextEnabled,
                isAlreadyEnabled = existing.isEnabled,
                enabledCount = current.schedules.count { it.isEnabled },
                hasPro = pro.hasProAccess,
            )
        ) {
            pro.requestUpgrade(ProFeature.SCHEDULES)
            error = "Free plan supports up to ${PocketLedgerTierPolicy.FREE_ENABLED_SCHEDULE_LIMIT} active schedules. Upgrade to Pro for more."
            return
        }
        val updated = existing.copy(isEnabled = nextEnabled)
        commit(current.copy(schedules = current.schedules.map { if (it.id == updated.id) updated else it })) {
            database.ledger().update(updated)
        }
    }

    fun runScheduleEntity(schedule: LedgerScheduleEntity) {
        val current = snapshot ?: return
        if (busy || !schedule.isEnabled || schedule !in current.schedules) return
        val record = schedule.recordOccurrence(System.currentTimeMillis())
        commit(current.copy(
            entries = (record.entries + current.entries).sortedByDescending { it.createdAt },
            schedules = current.schedules.map { if (it == schedule) record.after else it },
        ), onSuccess = { scheduledUndo = record }) {
            record.entries.forEach { database.ledger().insert(it) }
            database.ledger().update(record.after)
        }
    }

    fun skipScheduleNext(schedule: LedgerScheduleEntity) {
        val current = snapshot ?: return
        val existing = current.schedules.firstOrNull { it.id == schedule.id } ?: return
        if (busy) return
        val now = System.currentTimeMillis()
        val next = existing.nextOccurrence()
        val updated = if (next == null) existing.copy(isEnabled = false, lastSkippedDate = now)
        else existing.copy(nextYear = next.year, nextMonth = next.month, nextDay = next.day, lastSkippedDate = now)
        commit(current.copy(schedules = current.schedules.map { if (it.id == updated.id) updated else it })) {
            database.ledger().update(updated)
        }
    }

    fun deleteScheduleEntity(schedule: LedgerScheduleEntity) {
        val current = snapshot ?: return
        val existing = current.schedules.firstOrNull { it.id == schedule.id } ?: return
        commit(current.copy(schedules = current.schedules.filterNot { it.id == existing.id })) {
            database.ledger().delete(existing)
        }
    }

    fun deleteSchedule(item: ScheduledUiItem) {
        val current = snapshot ?: return
        val existing = current.schedules.firstOrNull { it.id == item.id } ?: return
        commit(current.copy(schedules = current.schedules.filterNot { it.id == existing.id })) {
            database.ledger().delete(existing)
        }
    }

    fun saveTemplate(item: LedgerTemplateEntity) {
        val current = snapshot ?: return
        if (busy || item.name.isBlank() || item.amountMinor <= 0L) return
        val existing = current.templates.any { it.id == item.id }
        val templates = if (existing) current.templates.map { if (it.id == item.id) item else it }
            else current.templates + item
        commit(current.copy(templates = templates), keepEditor = true) {
            if (existing) database.ledger().update(item) else database.ledger().insert(item)
        }
    }

    fun useTemplate(item: TemplateUiItem) {
        val current = snapshot ?: return
        val account = current.accounts.firstOrNull { it.id == item.accountId } ?: return
        val prefill = LedgerEntry(
            id = "",
            accountId = account.id,
            amountMinor = item.amountMinor,
            isExpense = item.isExpense,
            note = item.note.ifBlank { item.name },
            createdAt = System.currentTimeMillis(),
            categoryId = item.categoryId,
        )
        if (item.movementsJson != null) {
            val entries = prefill.copy(id = java.util.UUID.randomUUID().toString()).withDraftMovements(item.movementsJson)
            commit(current.copy(entries = entries + current.entries)) {
                entries.forEach { database.ledger().insert(it) }
            }
        } else {
            show(Editor(if (item.isExpense) EditorMode.EXPENSE else EditorMode.INCOME, account, prefill))
        }
    }

    fun deleteTemplate(item: TemplateUiItem) {
        val current = snapshot ?: return
        val existing = current.templates.firstOrNull { it.id == item.id } ?: return
        commit(current.copy(templates = current.templates.filterNot { it.id == existing.id })) {
            database.ledger().delete(existing)
        }
    }

    private fun commit(next: LedgerSnapshot, keepEditor: Boolean = false, onSuccess: () -> Unit = {}, write: suspend () -> Unit) {
        if (!canCommitSnapshot(next)) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                val history = withContext(Dispatchers.Default) {
                    snapshot?.completedBudgetMonths(java.time.YearMonth.now()).orEmpty()
                }
                database.withTransaction {
                    history.forEach { database.ledger().insert(it) }
                    write()
                }
                snapshot = if (history.isEmpty()) next else next.copy(budgetHistory = next.budgetHistory + history)
                if (!keepEditor) editor = null
                onSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Could not save. Check device storage and try again."
            } finally {
                busy = false
            }
        }
    }

    private fun canCommitSnapshot(next: LedgerSnapshot): Boolean {
        if (busy || isLocked) return false
        if (next.balances == null) {
            error = "This amount would put the balance outside the supported range."
            return false
        }
        val validationError = snapshot?.let { changedTransactionValidationError(it, next) }
        if (validationError != null) {
            error = "Transaction validation failed: ${validationError.name.lowercase().replace('_', ' ')}."
            return false
        }
        return true
    }

    override fun onCleared() {
        pro.endConnection()
        database.close()
    }
}

val LocalLedgerLocked = compositionLocalOf { false }

class MainActivity : FragmentActivity() {
    private var command by mutableStateOf<String?>(null)
    private val model by viewModels<LedgerModel>()
    private var reminderTarget by mutableStateOf<String?>(null)

    override fun onStop() {
        if (!isChangingConfigurations) model.relock()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reminderTarget = intent.getStringExtra(REMINDER_TARGET)
        command = intent.getStringExtra(LEDGER_COMMAND)?.take(256)
        addOnNewIntentListener { incoming ->
            incoming.getStringExtra(LEDGER_COMMAND)?.let { command = it.take(256) }
            incoming.getStringExtra(REMINDER_TARGET)?.let {
                setIntent(incoming)
                reminderTarget = it
            }
        }
        enableEdgeToEdge()
        installLedgerShortcuts()
        setContent {
            val receiptInput = rememberReceiptInput()
            PocketLedgerTheme(appearanceMode = model.appearanceMode) {
                var voice by androidx.compose.runtime.remember { mutableStateOf(false) }
                VoiceCommandDialog(voice && !model.isLocked, { voice = false }) { command = it }
                androidx.compose.runtime.SideEffect {
                    val secure = android.view.WindowManager.LayoutParams.FLAG_SECURE
                    if (model.appLockEnabled) window.addFlags(secure) else window.clearFlags(secure)
                }
                val ledger = model.snapshot
                androidx.compose.runtime.LaunchedEffect(ledger?.schedules, model.isLocked, model.editor == null) {
                    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                        while (true) {
                            model.recordDueSchedules()
                            kotlinx.coroutines.delay(60_000L)
                        }
                    }
                }
                if (ledger?.balances == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (model.busy) CircularProgressIndicator()
                        else AlertDialog(
                            onDismissRequest = {},
                            text = { Text(model.error.orEmpty()) },
                            confirmButton = { TextButton(onClick = model::load) { Text("Retry") } },
                        )
                    }
                } else {
                    CompositionLocalProvider(LocalLedgerLocked provides model.isLocked) {
                        if (!model.isLocked && model.editor == null && model.error != null) {
                            AlertDialog(
                                onDismissRequest = model::clearError,
                                text = { Text(model.error.orEmpty()) },
                                confirmButton = { TextButton(onClick = model::clearError) { Text("OK") } },
                            )
                        }
                        var showManagePeopleFromEditor by androidx.compose.runtime.remember { mutableStateOf(false) }
                        val loanActions = LoanActions(
                            onOpenAddLoan = { model.show(Editor(EditorMode.LOAN)) },
                            onEditLoan = { loan -> model.show(Editor(EditorMode.LOAN, loan = loan)) },
                            onAddPerson = model::addLoanContact,
                            onRenamePerson = model::renameLoanPerson,
                            onMergePerson = model::mergeLoanPerson,
                            onDeletePerson = model::deleteLoanPerson,
                            onRecordPayment = model::recordLoanPayment,
                            onRemovePayment = model::removeLoanPayment,
                            onSettlePerson = model::settlePersonLoans,
                            onUndoSettlement = model::undoLoanSettlement,
                            onResolveLoan = model::resolveLoanWithoutPayment,
                            onResolvePersonAll = model::resolvePersonLoansWithoutPayment,
                            onDeleteLoan = model::deleteLoan,
                        )
                        val assetActions = AssetActions(
                            onAddMetalPurchase = model::addMetalPurchase,
                            onRecordMetalSale = model::recordMetalSale,
                            onUpdateMetalPrice = model::updateMetalPrice,
                            onRefreshMetalPrices = model::refreshAutomaticMetalPrices,
                            onUpdateInvestmentUnrealized = model::updateInvestmentUnrealized,
                            onRealizeInvestmentGainLoss = model::realizeInvestmentGainLoss,
                            onRecordOtherAssetSale = model::recordOtherAssetSale,
                        )
                        var showSetupGuide by androidx.compose.runtime.remember { mutableStateOf(false) }
                        androidx.activity.compose.BackHandler(enabled = showSetupGuide) {
                            showSetupGuide = false
                        }
                        if (!model.isLocked && (showSetupGuide || LedgerSetupLogic.shouldShowSetupWizard(ledger, model.setupCompleted))) {
                            SetupWizardScreen(
                                onCreateFirstLedger = { draft ->
                                    showSetupGuide = false
                                    model.createFirstLedgerFromSetup(draft)
                                },
                                onOpenImportBackup = {
                                    showSetupGuide = false
                                    model.completeSetupWizard()
                                },
                                onSkip = {
                                    showSetupGuide = false
                                    model.completeSetupWizard()
                                },
                            )
                        } else {
                        LedgerScreen(
                            reminderTarget = reminderTarget.takeUnless { model.isLocked || model.editor != null },
                            onReminderHandled = { reminderTarget = null; intent.removeExtra(REMINDER_TARGET) },
                            receiptInput = receiptInput,
                            command = command,
                            onCommandHandled = { command = null; intent.removeExtra(LEDGER_COMMAND) },
                            onVoice = { voice = true },
                            snapshot = ledger,
                            balances = ledger.balances,
                            balancesHidden = model.balancesHidden,
                            appearanceMode = model.appearanceMode,
                            appLockEnabled = model.appLockEnabled,
                            enabledHomeWidgets = model.enabledHomeWidgets,
                            deletedForUndo = model.deletedForUndo,
                            onTogglePrivacy = {
                                if (model.balancesHidden) {
                                    requestRevealAuthentication(this@MainActivity, model::toggleBalancesHidden)
                                } else {
                                    model.toggleBalancesHidden()
                                }
                            },
                            onSetAppearance = model::setAppearance,
                            onSetAppLockPin = model::updateAppLockPin,
                            onVerifyCurrentPin = model::verifyPin,
                            onUpdateHomeWidgets = model::updateHomeWidgets,
                            loanActions = loanActions,
                            hasRecovery = model.hasRecovery,
                            onBackup = model::applyBackup,
                            onImportStatementRows = model::importStatementRows,
                            onSaveScannedBill = { account, amount, note, category, receipt ->
                                model.saveEntry(null, account, true, amount, note, category, pendingReceipts = listOfNotNull(receipt))
                            },
                            onUndoDelete = model::undoDelete,
                            onDismissUndo = model::dismissUndo,
                            onOpenEditor = model::show,
                            onAdjustBalance = model::adjustAccountBalance,
                            onAssetTrade = model::recordAssetTrade,
                            assetActions = assetActions,
                            onToggleAccountInclude = model::toggleAccountIncludeInTotals,
                            onAddCategory = model::addCategory,
                            onSaveCategory = model::saveCategory,
                            onSetCategoryArchived = model::setCategoryArchived,
                            onToggleCategoryInclude = model::toggleCategoryInclude,
                            onDeleteCategory = model::deleteCategory,
                            onAddBudget = model::addBudget,
                            onDeleteBudget = model::deleteBudget,
                            onSaveExchangeRate = model::saveExchangeRate,
                            onDeleteExchangeRate = model::deleteExchangeRate,
                            onAddSavingsGoal = model::saveSavingsGoal,
                            onContributeSavingsGoal = model::contributeSavingsGoal,
                            onDeleteSavingsGoal = model::deleteSavingsGoal,
                            onAddSchedule = model::saveSchedule,
                            onToggleSchedule = model::toggleScheduleEntity,
                            onRunScheduleNow = model::runScheduleEntity,
                            canUndoSchedule = model.canUndoSchedule(ledger),
                            onUndoSchedule = model::undoSchedule,
                            onDismissScheduleUndo = model::dismissScheduleUndo,
                            onSkipScheduleNext = model::skipScheduleNext,
                            onDeleteSchedule = model::deleteScheduleEntity,
                            onAddTemplate = model::saveTemplate,
                            onUseTemplate = model::useTemplate,
                            onDeleteTemplate = model::deleteTemplate,
                            onBulkDeleteEntries = model::bulkDeleteEntries,
                            onBulkSetCategory = model::bulkSetCategory,
                            onBulkSetAccount = model::bulkSetAccount,
                            onOpenSetupGuide = { showSetupGuide = true },
                            pro = model.pro,
                        )
                        }
                        if (model.pro.showUpgradeDialog && !model.isLocked) {
                            ProUpgradeDialog(
                                pro = model.pro,
                                activity = this@MainActivity,
                                onDismiss = model.pro::dismissUpgrade,
                            )
                        }
                        model.editor?.let { form ->
                            when (form.mode) {
                                EditorMode.ACCOUNT, EditorMode.EDIT_ACCOUNT, EditorMode.PHYSICAL_ASSET -> {
                                    AccountEditorSheet(
                                        existing = form.account?.takeIf { it.id.isNotEmpty() },
                                        initialType = if (form.mode == EditorMode.PHYSICAL_ASSET) "physicalAsset" else form.account?.type ?: "cash",
                                        initialMetalType = form.account?.metalType,
                                        initialMetalUnit = form.account?.metalUnit,
                                        initialMetalQuantity = form.account?.metalQuantity,
                                        initialMetalSpotMinor = form.account?.metalSpotMinor,
                                        busy = model.busy,
                                        error = model.error,
                                        dismiss = { model.show(null) },
                                        onSave = model::saveAccount,
                                    )
                                }
                                EditorMode.LOAN -> {
                                    val people = buildLoanPeople(ledger.loanContacts, ledger.loans)
                                    LoanEditorSheet(
                                        existing = form.loan,
                                        accounts = ledger.accounts,
                                        loanPeople = people,
                                        exchangeRates = ledger.exchangeRates,
                                        busy = model.busy,
                                        error = model.error,
                                        dismiss = { model.show(null) },
                                        onOpenManagePeople = { showManagePeopleFromEditor = true },
                                        onSaveLoan = model::saveLoan,
                                    )
                                    if (showManagePeopleFromEditor) {
                                        ManageLoanPeopleSheet(
                                            people = people,
                                            onDismiss = { showManagePeopleFromEditor = false },
                                            onAddPerson = model::addLoanContact,
                                            onRenamePerson = model::renameLoanPerson,
                                            onMergePerson = model::mergeLoanPerson,
                                            onDeletePerson = model::deleteLoanPerson,
                                        )
                                    }
                                }
                                EditorMode.INVESTMENT_PURCHASE -> {
                                    InvestmentPurchaseSheet(
                                        accounts = ledger.accounts,
                                        busy = model.busy,
                                        error = model.error,
                                        dismiss = { model.show(null) },
                                        onCreateInvestmentAccount = {
                                            model.show(Editor(EditorMode.ACCOUNT, LedgerAccount("", "", "USD", 0L, "investment")))
                                        },
                                        onSavePurchase = { from, investment, amountMinor, note, createdAt ->
                                            model.saveTransfer(from, investment, amountMinor, amountMinor, note, createdAt)
                                        },
                                    )
                                }
                                else -> {
                                    TransactionEditorSheet(
                                        form = form,
                                        accounts = ledger.accounts,
                                        entries = ledger.entries,
                                        categories = ledger.categories,
                                        exchangeRates = ledger.exchangeRates,
                                        loanPeople = buildLoanPeople(ledger.loanContacts, ledger.loans),
                                        balancesHidden = model.balancesHidden,
                                        onRevealBalances = {
                                            requestRevealAuthentication(this@MainActivity, model::toggleBalancesHidden)
                                        },
                                        onSwitchEditorMode = { nextMode -> model.show(Editor(nextMode, form.account)) },
                                        busy = model.busy,
                                        error = model.error,
                                        dismiss = { model.show(null) },
                                        onSaveEntry = model::saveEntry,
                                        onSaveSplitTransaction = model::saveSplitTransaction,
                                        onUpdateSplitTransaction = model::updateSplitTransaction,
                                        onDuplicateEntry = model::duplicateEntry,
                                        onSaveAsTemplate = model::saveTemplate,
                                        onDeleteEntry = model::deleteEntry,
                                        receipts = ledger.receipts,
                                        onAddReceipt = model::addReceipt,
                                        onRemoveReceipt = model::removeReceipt,
                                        onSaveTransfer = model::saveTransfer,
                                        onUpdateTransfer = model::updateTransfer,
                                        onSaveSchedule = { account, isExpense, amountMinor, note, frequency, categoryId, next, minute, timing, movementsJson ->
                                            model.saveSchedule(LedgerScheduleEntity(
                                                UUID.randomUUID().toString(), account.id, amountMinor, isExpense, note,
                                                frequency, next.year, next.monthValue, next.dayOfMonth, true, categoryId, next.dayOfMonth, "dayOfMonth",
                                                minuteOfDay = minute, reminderTiming = timing, movementsJson = movementsJson,
                                            ))
                                        },
                                    )
                                }
                            }
                        }
                        if (model.isLocked) {
                            Dialog(
                                onDismissRequest = {},
                                properties = DialogProperties(
                                    dismissOnBackPress = false,
                                    dismissOnClickOutside = false,
                                    usePlatformDefaultWidth = false,
                                    securePolicy = SecureFlagPolicy.SecureOn,
                                    decorFitsSystemWindows = false,
                                ),
                            ) {
                                AppLockOverlay(
                                    verify = model::unlockWithPin,
                                    onBiometricUnlock = model::unlockWithBiometrics,
                                    remainingLockoutSeconds = model::remainingLockoutSeconds,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
