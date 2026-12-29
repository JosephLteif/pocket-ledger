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
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.josephlteif.pocketledger.shared.CalendarDate
import com.josephlteif.pocketledger.shared.LedgerBalances
import com.josephlteif.pocketledger.shared.LedgerCategories
import com.josephlteif.pocketledger.shared.LedgerSchedules
import com.josephlteif.pocketledger.shared.RecurrenceFrequency
import com.josephlteif.pocketledger.shared.TransferLeg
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

enum class EditorMode { ACCOUNT, EDIT_ACCOUNT, PHYSICAL_ASSET, LOAN, EXPENSE, INCOME, TRANSFER, EDIT_ENTRY }

data class Editor(
    val mode: EditorMode = EditorMode.ACCOUNT,
    val account: LedgerAccount? = null,
    val entry: LedgerEntry? = null,
)

internal fun openLedgerDatabase(context: Context) = Room.databaseBuilder(context, LedgerDatabase::class.java, "ledger.db")
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
        .build()

class LedgerModel(application: Application) : AndroidViewModel(application) {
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
    var deletedForUndo by mutableStateOf<LedgerEntry?>(null)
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

    init { load() }

    private fun loadHomeWidgets(): List<HomeWidget> {
        val raw = prefs.getString("home_widgets_v2", null) ?: return DefaultHomeWidgets
        val parsed = raw.split(",").mapNotNull { name -> HomeWidget.entries.firstOrNull { it.name == name } }
        return if (parsed.isEmpty()) DefaultHomeWidgets else parsed
    }

    fun updateHomeWidgets(widgets: List<HomeWidget>) {
        enabledHomeWidgets = widgets
        prefs.edit().putString("home_widgets_v2", widgets.joinToString(",") { it.name }).apply()
    }

    fun clearError() { error = null }

    fun relock() { isLocked = appLockEnabled }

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
                val dao = database.ledger()
                snapshot = LedgerSnapshot(
                    accounts = dao.accounts(),
                    entries = dao.entries(),
                    categories = dao.categories(),
                    budgets = dao.budgets(),
                    loans = dao.loans(),
                    exchangeRates = dao.exchangeRates(),
                    savingsGoals = dao.savingsGoals(),
                    schedules = dao.schedules(),
                    templates = dao.templates(),
                    loanContacts = dao.loanContacts(),
                    receipts = dao.receipts(),
                    archive = dao.archive(),
                    budgetLimits = dao.budgetLimits(),
                    budgetHistory = dao.budgetHistory(),
                )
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
            it.id != existing?.id && it.currency == request.currency && it.name.equals(request.name, ignoreCase = true)
        }
        if (duplicate) {
            error = "An account with this name and currency already exists."
            return
        }
        if (existing == null) {
            val added = LedgerAccount(
                id = UUID.randomUUID().toString(),
                name = request.name,
                currency = request.currency,
                openingMinor = request.openingMinor,
                type = request.type,
                includeInTotals = request.includeInTotals,
                isArchived = request.isArchived,
                metalType = request.metalType,
                metalUnit = request.metalUnit,
                metalQuantity = request.metalQuantity,
                metalSpotMinor = request.metalSpotMinor,
            )
            commit(current.copy(accounts = current.accounts + added)) { database.ledger().insert(added) }
        } else {
            val updated = existing.copy(
                name = request.name,
                openingMinor = request.openingMinor,
                type = request.type,
                includeInTotals = request.includeInTotals,
                isArchived = request.isArchived,
                metalType = request.metalType,
                metalUnit = request.metalUnit,
                metalQuantity = request.metalQuantity,
                metalSpotMinor = request.metalSpotMinor,
            )
            val accounts = current.accounts.map { if (it.id == existing.id) updated else it }
            commit(current.copy(accounts = accounts)) { database.ledger().update(updated) }
        }
    }

    fun addLoanContact(name: String) {
        val current = snapshot ?: return
        val trimmed = name.trim()
        if (busy || trimmed.isEmpty()) return
        if (current.loanContacts.any { it.name.equals(trimmed, ignoreCase = true) }) return
        val contact = LedgerLoanContactEntity(UUID.randomUUID().toString(), trimmed)
        viewModelScope.launch {
            try {
                database.ledger().insert(contact)
                snapshot = snapshot?.copy(loanContacts = (snapshot?.loanContacts.orEmpty()) + contact)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Could not save person."
            }
        }
    }

    fun deleteLoanContact(item: LoanContactUiItem) {
        val current = snapshot ?: return
        val existing = current.loanContacts.firstOrNull { it.id == item.id } ?: return
        commit(current.copy(loanContacts = current.loanContacts.filterNot { it.id == existing.id })) {
            database.ledger().delete(existing)
        }
    }

    fun saveEntry(
        existing: LedgerEntry?,
        account: LedgerAccount,
        isExpense: Boolean,
        amountMinor: Long,
        note: String,
        categoryId: String?,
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
            val entry = LedgerEntry(
                UUID.randomUUID().toString(),
                account.id,
                amountMinor,
                isExpense,
                note,
                System.currentTimeMillis(),
                isTransfer = false,
                categoryId = categoryId,
            )
            commit(current.copy(entries = listOf(entry) + current.entries)) { database.ledger().insert(entry) }
        } else {
            val updated = existing.copy(
                accountId = account.id,
                amountMinor = amountMinor,
                isExpense = isExpense,
                note = note,
                categoryId = categoryId,
            )
            val entries = current.entries.map { if (it.id == existing.id) updated else it }
            commit(current.copy(entries = entries)) { database.ledger().update(updated) }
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
            deletedForUndo = entry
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

    fun saveTransfer(from: LedgerAccount, to: LedgerAccount, fromMinor: Long, toMinor: Long, note: String) {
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
        val now = System.currentTimeMillis()
        val transactionId = UUID.randomUUID().toString()
        val labelOut = note.ifBlank { "Transfer to ${to.name}" }
        val labelIn = note.ifBlank { "Transfer from ${from.name}" }
        val entries = listOf(
            LedgerEntry(UUID.randomUUID().toString(), from.id, fromMinor, true, labelOut, now, isTransfer = true, transactionId = transactionId),
            LedgerEntry(UUID.randomUUID().toString(), to.id, toMinor, false, labelIn, now, isTransfer = true, transactionId = transactionId),
        )
        commit(current.copy(entries = entries.asReversed() + current.entries)) {
            database.ledger().insertAll(entries)
        }
    }

    suspend fun importBackupJson(json: String): String {
        val current = snapshot ?: return "Ledger is not loaded."
        if (busy || isLocked) return "Unlock the ledger and wait for other changes to finish."
        if (!current.isEmptyForImport()) return "Restore requires an empty ledger. No data was changed."
        busy = true
        try {
            val next = withContext(Dispatchers.Default) { parseV1BackupJson(json) }
                ?: return "Invalid or unsupported backup. No data was changed."
            if (next.balances == null) return "A balance is outside the supported range."
            if (isLocked) return "Unlock the ledger and retry."
            withContext(kotlinx.coroutines.NonCancellable) {
                database.withTransaction { database.ledger().insertBackup(next) }
                snapshot = next
                dismissUndo()
            }
            return "Restored ${next.accounts.size} accounts, ${next.entries.size} entries and ${next.receipts.size} receipts."
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return "Restore failed. The original ledger was kept."
        } finally {
            busy = false
        }
    }

    fun addCategory(name: String, parentId: String?, includeInTotals: Boolean) {
        val current = snapshot ?: return
        if (busy || name.isBlank()) return
        val item = LedgerCategoryEntity(UUID.randomUUID().toString(), name.trim(), parentId, includeInTotals, false)
        commit(current.copy(categories = current.categories + item)) { database.ledger().insert(item) }
    }

    fun toggleAccountIncludeInTotals(account: LedgerAccount) {
        val current = snapshot ?: return
        if (busy) return
        val updated = account.copy(includeInTotals = !account.includeInTotals)
        val accounts = current.accounts.map { if (it.id == account.id) updated else it }
        commit(current.copy(accounts = accounts)) { database.ledger().update(updated) }
    }

    fun adjustAccountBalance(account: LedgerAccount, targetMinor: Long) {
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
        val existing = current.categories.find { it.id.equals(LedgerCategories.BALANCE_ADJUSTMENT_ID, ignoreCase = true) }
        val adjustment = existing ?: LedgerCategoryEntity(
            LedgerCategories.BALANCE_ADJUSTMENT_ID, "Modified Bal.", includeInTotals = false,
        )
        val entry = LedgerEntry(
            id = UUID.randomUUID().toString(),
            accountId = account.id,
            amountMinor = abs(delta),
            isExpense = delta < 0L,
            note = "Balance adjustment",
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
        if (busy || limitMinor <= 0L) return
        val existing = current.budgets.find {
            it.categoryId == categoryId && it.currency == currency && it.activeIn(month)
        }
        if (existing != null) {
            val limit = LedgerBudgetLimitEntity(existing.id, month, limitMinor)
            val changes = current.budgetLimits.filterNot { it.budgetId == existing.id && it.month == month } + limit
            commit(current.copy(budgetLimits = changes)) { database.ledger().insert(limit) }
        } else {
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

    fun addLoan(personName: String, currency: String, isLent: Boolean, principalMinor: Long, accountId: String?) {
        val current = snapshot ?: return
        if (busy || personName.isBlank() || principalMinor <= 0L) return
        val item = LedgerLoanEntity(UUID.randomUUID().toString(), personName.trim(), currency, isLent, principalMinor, 0L)
        val funding = accountId?.let { id ->
            val account = current.accounts.find { it.id == id && it.canSettle(currency) } ?: return
            LedgerEntry(
                UUID.randomUUID().toString(), account.id, principalMinor, isLent,
                "Loan funding - ${item.personName}", System.currentTimeMillis(), isTransfer = true, loanId = item.id,
            )
        }
        commit(current.copy(loans = current.loans + item, entries = listOfNotNull(funding) + current.entries)) {
            database.ledger().insert(item)
            if (funding != null) database.ledger().insert(funding)
        }
    }

    fun recordLoanPayment(item: LoanUiItem, amountMinor: Long, accountId: String) {
        val current = snapshot ?: return
        if (busy) return
        val existing = current.loans.firstOrNull { it.id == item.id } ?: return
        val account = current.accounts.find { it.id == accountId && it.canSettle(existing.currency) } ?: return
        val total = LedgerLoans.settledAfterPayment(existing.principalMinor, existing.settledMinor, amountMinor)
        if (total == null) {
            error = "Enter a positive payment no larger than the outstanding loan."
            return
        }
        val updated = existing.copy(settledMinor = total)
        val payment = LedgerEntry(
            UUID.randomUUID().toString(), account.id, amountMinor, !existing.isLent,
            "Loan settlement · ${existing.personName}", System.currentTimeMillis(), isTransfer = true, loanId = existing.id,
        )
        val loans = current.loans.map { if (it.id == updated.id) updated else it }
        commit(current.copy(loans = loans, entries = listOf(payment) + current.entries)) {
            database.ledger().update(updated)
            database.ledger().insert(payment)
        }
    }

    fun deleteLoan(item: LoanUiItem) {
        val current = snapshot ?: return
        val existing = current.loans.firstOrNull { it.id == item.id } ?: return
        if (current.entries.any { it.loanId == item.id }) {
            error = "Loans with linked transactions cannot be deleted."
            return
        }
        commit(current.copy(loans = current.loans.filterNot { it.id == existing.id })) {
            database.ledger().delete(existing)
        }
    }

    fun saveExchangeRate(base: String, quote: String, rateText: String) {
        val current = snapshot ?: return
        if (busy || base == quote || rateText.isBlank()) return
        val id = "$base-$quote"
        val item = LedgerExchangeRateEntity(id, base, quote, rateText.trim())
        val updated = current.exchangeRates.filterNot { it.id == id } + item
        commit(current.copy(exchangeRates = updated)) { database.ledger().upsert(item) }
    }

    fun deleteExchangeRate(item: ExchangeRateUiItem) {
        val current = snapshot ?: return
        val existing = current.exchangeRates.firstOrNull { it.id == item.id } ?: return
        commit(current.copy(exchangeRates = current.exchangeRates.filterNot { it.id == existing.id })) {
            database.ledger().delete(existing)
        }
    }

    fun addSavingsGoal(name: String, currency: String, targetMinor: Long) {
        val current = snapshot ?: return
        if (busy || name.isBlank() || targetMinor <= 0L) return
        val goal = LedgerSavingsGoalEntity(UUID.randomUUID().toString(), name.trim(), currency, targetMinor, 0L)
        commit(current.copy(savingsGoals = current.savingsGoals + goal)) { database.ledger().insert(goal) }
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
        val existing = current.schedules.any { it.id == item.id }
        val schedules = if (existing) current.schedules.map { if (it.id == item.id) item else it }
            else current.schedules + item
        commit(current.copy(schedules = schedules)) {
            if (existing) database.ledger().update(item) else database.ledger().insert(item)
        }
    }

    fun toggleSchedule(item: ScheduledUiItem) {
        val current = snapshot ?: return
        val existing = current.schedules.firstOrNull { it.id == item.id } ?: return
        val updated = existing.copy(isEnabled = !existing.isEnabled)
        commit(current.copy(schedules = current.schedules.map { if (it.id == updated.id) updated else it })) {
            database.ledger().update(updated)
        }
    }

    fun runScheduleNow(item: ScheduledUiItem) {
        val current = snapshot ?: return
        val existing = current.schedules.firstOrNull { it.id == item.id } ?: return
        if (busy) return
        val entry = LedgerEntry(
            UUID.randomUUID().toString(), existing.accountId, existing.amountMinor, existing.isExpense,
            existing.note.ifBlank { "Scheduled" }, System.currentTimeMillis(),
        )
        val freq = RecurrenceFrequency.entries.firstOrNull { it.name == existing.frequency } ?: RecurrenceFrequency.MONTHLY
        val next = LedgerSchedules.nextDate(CalendarDate(existing.nextYear, existing.nextMonth, existing.nextDay), freq)
        val updated = if (next == null) existing.copy(isEnabled = false)
            else existing.copy(nextYear = next.year, nextMonth = next.month, nextDay = next.day)
        val nextSnapshot = current.copy(
            entries = listOf(entry) + current.entries,
            schedules = current.schedules.map { if (it.id == updated.id) updated else it },
        )
        commit(nextSnapshot) {
            database.ledger().insert(entry)
            database.ledger().update(updated)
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
        commit(current.copy(templates = templates)) {
            if (existing) database.ledger().update(item) else database.ledger().insert(item)
        }
    }

    fun useTemplate(item: TemplateUiItem) {
        val current = snapshot ?: return
        val account = current.accounts.firstOrNull { it.id == item.accountId } ?: return
        saveEntry(null, account, item.isExpense, item.amountMinor, item.note.ifBlank { item.name }, null)
    }

    fun deleteTemplate(item: TemplateUiItem) {
        val current = snapshot ?: return
        val existing = current.templates.firstOrNull { it.id == item.id } ?: return
        commit(current.copy(templates = current.templates.filterNot { it.id == existing.id })) {
            database.ledger().delete(existing)
        }
    }

    private fun commit(next: LedgerSnapshot, keepEditor: Boolean = false, onSuccess: () -> Unit = {}, write: suspend () -> Unit) {
        if (busy || isLocked) return
        if (next.balances == null) {
            error = "This amount would put the balance outside the supported range."
            return
        }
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

    override fun onCleared() { database.close() }
}

val LocalLedgerLocked = compositionLocalOf { false }

class MainActivity : FragmentActivity() {
    private val model by viewModels<LedgerModel>()

    override fun onStop() {
        if (!isChangingConfigurations) model.relock()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PocketLedgerTheme(appearanceMode = model.appearanceMode) {
                androidx.compose.runtime.SideEffect {
                    val secure = android.view.WindowManager.LayoutParams.FLAG_SECURE
                    if (model.appLockEnabled) window.addFlags(secure) else window.clearFlags(secure)
                }
                val ledger = model.snapshot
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
                        LedgerScreen(
                            snapshot = ledger,
                            balances = ledger.balances,
                            balancesHidden = model.balancesHidden,
                            appearanceMode = model.appearanceMode,
                            appLockEnabled = model.appLockEnabled,
                            enabledHomeWidgets = model.enabledHomeWidgets,
                            deletedForUndo = model.deletedForUndo,
                            onTogglePrivacy = model::toggleBalancesHidden,
                            onSetAppearance = model::setAppearance,
                            onSetAppLockPin = model::updateAppLockPin,
                            onUpdateHomeWidgets = model::updateHomeWidgets,
                            onAddLoanContact = model::addLoanContact,
                            onDeleteLoanContact = model::deleteLoanContact,
                            onImportBackupJson = model::importBackupJson,
                            onUndoDelete = model::undoDelete,
                            onDismissUndo = model::dismissUndo,
                            onOpenEditor = model::show,
                            onAdjustBalance = model::adjustAccountBalance,
                            onAssetTrade = model::recordAssetTrade,
                            onToggleAccountInclude = model::toggleAccountIncludeInTotals,
                            onAddCategory = model::addCategory,
                            onToggleCategoryInclude = model::toggleCategoryInclude,
                            onDeleteCategory = model::deleteCategory,
                            onAddBudget = model::addBudget,
                            onDeleteBudget = model::deleteBudget,
                            onRecordLoanPayment = model::recordLoanPayment,
                            onDeleteLoan = model::deleteLoan,
                            onSaveExchangeRate = model::saveExchangeRate,
                            onDeleteExchangeRate = model::deleteExchangeRate,
                            onAddSavingsGoal = model::addSavingsGoal,
                            onContributeSavingsGoal = model::contributeSavingsGoal,
                            onDeleteSavingsGoal = model::deleteSavingsGoal,
                            onAddSchedule = model::saveSchedule,
                            onToggleSchedule = model::toggleSchedule,
                            onRunScheduleNow = model::runScheduleNow,
                            onDeleteSchedule = model::deleteSchedule,
                            onAddTemplate = model::saveTemplate,
                            onUseTemplate = model::useTemplate,
                            onDeleteTemplate = model::deleteTemplate,
                        )
                        model.editor?.let { form ->
                            when (form.mode) {
                                EditorMode.ACCOUNT, EditorMode.EDIT_ACCOUNT, EditorMode.PHYSICAL_ASSET -> {
                                    AccountEditorSheet(
                                        existing = form.account,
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
                                    LoanEditorSheet(
                                        accounts = ledger.accounts,
                                        contacts = ledger.loanContacts.map { LoanContactUiItem(it.id, it.name) },
                                        busy = model.busy,
                                        error = model.error,
                                        dismiss = { model.show(null) },
                                        onAddContact = model::addLoanContact,
                                        onSaveLoan = model::addLoan,
                                    )
                                }
                                else -> {
                                    TransactionEditorSheet(
                                        form = form,
                                        accounts = ledger.accounts,
                                        categories = ledger.categories,
                                        exchangeRates = ledger.exchangeRates,
                                        busy = model.busy,
                                        error = model.error,
                                        dismiss = { model.show(null) },
                                        onSaveEntry = model::saveEntry,
                                        onDeleteEntry = model::deleteEntry,
                                        receipts = ledger.receipts,
                                        onAddReceipt = model::addReceipt,
                                        onRemoveReceipt = model::removeReceipt,
                                        onSaveTransfer = model::saveTransfer,
                                        onSaveSchedule = { account, isExpense, amountMinor, note, frequency ->
                                            val today = LocalDate.now()
                                            val next = LedgerSchedules.nextDate(
                                                CalendarDate(today.year, today.monthValue, today.dayOfMonth),
                                                RecurrenceFrequency.valueOf(frequency),
                                            ) ?: return@TransactionEditorSheet
                                            model.saveSchedule(LedgerScheduleEntity(
                                                UUID.randomUUID().toString(), account.id, amountMinor, isExpense, note,
                                                frequency, next.year, next.month, next.day,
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
                                AppLockOverlay(model::unlockWithPin, model::unlockWithBiometrics)
                            }
                        }
                    }
                }
            }
        }
    }
}
