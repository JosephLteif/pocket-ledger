package com.josephlteif.pocketledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import java.util.UUID
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.josephlteif.pocketledger.shared.ExchangeRateSpec
import com.josephlteif.pocketledger.shared.LedgerConversion
import com.josephlteif.pocketledger.shared.LedgerMoney
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormatSymbols
import kotlin.math.abs

private enum class TxKind(val label: String) {
    EXPENSE("Expense"),
    INCOME("Income"),
    TRANSFER("Transfer"),
}

private enum class ScheduleFrequency(val code: String, val label: String) {
    ONCE("ONCE", "Once"),
    DAILY("DAILY", "Daily"),
    WEEKLY("WEEKLY", "Weekly"),
    MONTHLY("MONTHLY", "Monthly"),
    YEARLY("YEARLY", "Yearly"),
}

data class SplitLegInput(
    val account: LedgerAccount,
    val amountMinor: Long,
    val isExpense: Boolean,
    val categoryId: String?,
)

private data class SplitLegDraft(
    val id: String,
    val accountId: String,
    val amountText: String,
    val categoryId: String?,
)

data class ExpenseLoanInput(
    val borrowerName: String,
    val contactId: String?,
    val amountMinor: Long,
)

private data class ExpenseLoanDraft(
    val id: String,
    val selectedPersonName: String? = null,
    val customBorrower: String = "",
    val amountText: String = "",
)

fun computeExpenseSplitRemainderMinor(
    paymentMinor: Long,
    returnedMinor: Long,
    loanMinors: List<Long>,
): Long? {
    if (paymentMinor <= 0L || returnedMinor < 0L || loanMinors.any { it <= 0L }) return null
    val loanTotal = loanMinors.fold(0L) { acc, v ->
        try {
            Math.addExact(acc, v)
        } catch (_: ArithmeticException) {
            return null
        }
    }
    if (loanTotal > paymentMinor) return null
    val afterLoans = paymentMinor - loanTotal
    if (returnedMinor > afterLoans) return null
    return afterLoans - returnedMinor
}

private data class ReturnedLegDraft(
    val id: String,
    val accountId: String,
    val amountText: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionEditorSheet(
    form: Editor,
    accounts: List<LedgerAccount>,
    entries: List<LedgerEntry> = emptyList(),
    categories: List<LedgerCategoryEntity>,
    exchangeRates: List<LedgerExchangeRateEntity>,
    loanPeople: List<LoanPersonEntry> = emptyList(),
    balancesHidden: Boolean = false,
    onRevealBalances: () -> Unit = {},
    onSwitchEditorMode: (EditorMode) -> Unit = {},
    busy: Boolean,
    error: String?,
    dismiss: () -> Unit,
    onSaveEntry: (existing: LedgerEntry?, account: LedgerAccount, isExpense: Boolean, amountMinor: Long, note: String, categoryId: String?, createdAt: Long, pendingReceipts: List<LedgerReceiptEntity>) -> Unit,
    onSaveSplitTransaction: (legs: List<SplitLegInput>, note: String, createdAt: Long, pendingReceipts: List<LedgerReceiptEntity>, expenseLoans: List<ExpenseLoanInput>) -> Unit,
    onUpdateSplitTransaction: (existing: LedgerEntry, legs: List<SplitLegInput>, note: String, createdAt: Long) -> Unit = { _, _, _, _ -> },
    onDuplicateEntry: (LedgerEntry) -> Unit,
    onSaveAsTemplate: (LedgerTemplateEntity) -> Unit,
    onDeleteEntry: (LedgerEntry) -> Unit,
    receipts: List<LedgerReceiptEntity>,
    onAddReceipt: (LedgerReceiptEntity) -> Unit,
    onRemoveReceipt: (LedgerReceiptEntity) -> Unit,
    onSaveTransfer: (from: LedgerAccount, to: LedgerAccount, fromMinor: Long, toMinor: Long, note: String, createdAt: Long) -> Unit,
    onUpdateTransfer: (existing: LedgerEntry, from: LedgerAccount, to: LedgerAccount, fromMinor: Long, toMinor: Long, note: String, createdAt: Long) -> Unit = { _, _, _, _, _, _, _ -> },
    onSaveSchedule: (account: LedgerAccount, isExpense: Boolean, amountMinor: Long, note: String, frequency: String, categoryId: String?, scheduledDate: java.time.LocalDate, minuteOfDay: Int, reminderTiming: String?, movementsJson: String?) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val sheetState = rememberExpandedSheetState()
    val editingEntry = form.entry.takeIf { form.mode == EditorMode.EDIT_ENTRY }
    val isEditing = editingEntry != null
    val editingGroup = remember(editingEntry?.id, editingEntry?.transactionId, entries) {
        when {
            editingEntry == null -> emptyList()
            editingEntry.transactionId != null -> entries.filter { it.transactionId == editingEntry.transactionId }
            else -> listOf(editingEntry)
        }
    }
    val isLinkedEdit = editingGroup.any { it.loanId != null || it.savingsGoalId != null || it.assetTradeId != null }
    val editingTransferOut = remember(editingGroup) {
        editingGroup.firstOrNull { it.isTransfer && it.isExpense }
    }
    val editingTransferIn = remember(editingGroup) {
        editingGroup.firstOrNull { it.isTransfer && !it.isExpense }
    }
    val editingIsTransfer = editingEntry?.isTransfer == true && editingTransferOut != null && editingTransferIn != null
    val editingPrimary = remember(editingEntry, editingGroup, editingTransferOut) {
        when {
            editingTransferOut != null -> editingTransferOut
            editingEntry != null && editingGroup.size > 1 -> {
                val hasOutflow = editingGroup.any { it.isExpense }
                editingGroup.firstOrNull { it.isExpense == hasOutflow } ?: editingEntry
            }
            else -> editingEntry
        }
    }
    val activeAccounts = accounts.filter { !it.isArchived }
    val selectableAccounts = if (isEditing) accounts else activeAccounts
    val hasTransferPair = activeAccounts.size >= 2
    val initialAccount = remember(form.mode, editingPrimary?.id, form.account?.id, accounts) {
        editingPrimary?.let { e -> accounts.firstOrNull { it.id == e.accountId } }
            ?: resolveInitialAccount(form, accounts, activeAccounts)
    }
    val initialAmountStr = remember(form.mode, editingPrimary?.id, initialAccount?.currency) {
        editingPrimary?.let { formatRawMinorInput(it.amountMinor, initialAccount?.currency ?: "USD") } ?: form.draftAmount
    }
    val initialDate = remember(form.mode, editingPrimary?.id) {
        editingPrimary?.createdAt?.takeIf { it > 0L }?.let { epochMillisToLocalDate(it) } ?: java.time.LocalDate.now()
    }
    val initialExtraLegs = remember(editingPrimary?.id, editingGroup, accounts) {
        if (editingPrimary == null || editingIsTransfer || editingGroup.size <= 1) emptyList()
        else editingGroup
            .filter { it.id != editingPrimary.id && it.isExpense == editingPrimary.isExpense }
            .map { leg ->
                val accCur = accounts.firstOrNull { it.id == leg.accountId }?.currency ?: "USD"
                SplitLegDraft(leg.id, leg.accountId, formatRawMinorInput(leg.amountMinor, accCur), leg.categoryId)
            }
    }
    val initialReturnedLegs = remember(editingPrimary?.id, editingGroup, accounts) {
        if (editingPrimary == null || editingIsTransfer || !editingPrimary.isExpense || editingGroup.size <= 1) emptyList()
        else editingGroup
            .filter { !it.isExpense }
            .map { leg ->
                val accCur = accounts.firstOrNull { it.id == leg.accountId }?.currency ?: "USD"
                ReturnedLegDraft(leg.id, leg.accountId, formatRawMinorInput(leg.amountMinor, accCur))
            }
    }

    var kind by rememberSaveable(form.mode, editingPrimary?.id) {
        mutableStateOf(
            when {
                editingIsTransfer -> TxKind.TRANSFER
                editingPrimary != null -> if (editingPrimary.isExpense) TxKind.EXPENSE else TxKind.INCOME
                else -> initialTxKind(form)
            },
        )
    }
    var isScheduled by rememberSaveable(form.mode, form.entry?.id) { mutableStateOf(false) }
    var scheduledDate by rememberSaveable { mutableStateOf(java.time.LocalDate.now().plusDays(1)) }
    var minuteOfDay by rememberSaveable { mutableStateOf(540) }
    var reminderTiming by rememberSaveable { mutableStateOf<String?>(null) }
    var frequency by rememberSaveable(form.mode, form.entry?.id) { mutableStateOf(ScheduleFrequency.MONTHLY) }
    var showsExpenseOptions by rememberSaveable(form.mode, form.entry?.id) { mutableStateOf(initialReturnedLegs.isNotEmpty()) }
    var fromId by rememberSaveable(form.mode, editingPrimary?.id, form.account?.id) { mutableStateOf(initialAccount?.id.orEmpty()) }
    var amount by rememberSaveable(form.mode, editingPrimary?.id) { mutableStateOf(initialAmountStr) }
    var categoryId by rememberSaveable(form.mode, editingPrimary?.id) { mutableStateOf(editingPrimary?.categoryId) }
    var note by rememberSaveable(form.mode, editingPrimary?.id) { mutableStateOf(editingPrimary?.note.orEmpty()) }
    var selectedDate by remember(form.mode, editingPrimary?.id) { mutableStateOf(initialDate) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var showSaveTemplateDialog by remember { mutableStateOf(false) }
    var templateSavedNotice by remember { mutableStateOf(false) }

    val newEntryId = remember(form.mode, form.entry?.id) { UUID.randomUUID().toString() }
    var pendingReceipts by remember(form.mode, form.entry?.id) { mutableStateOf<List<LedgerReceiptEntity>>(emptyList()) }

    // Additional payment legs added via inline "Split this payment" button (matching iOS)
    var extraLegs by remember(form.mode, editingPrimary?.id) { mutableStateOf(initialExtraLegs) }
    // Returned money legs added inside "More options" (matching iOS)
    var returnedLegs by remember(form.mode, editingPrimary?.id) { mutableStateOf(initialReturnedLegs) }
    // Part of this payment lent out (matching iOS expenseLoanSection)
    var expenseLoanDrafts by remember(form.mode, form.entry?.id) { mutableStateOf<List<ExpenseLoanDraft>>(emptyList()) }

    val fromAccount = selectableAccounts.firstOrNull { it.id == fromId } ?: initialAccount
    val transferPeers = selectableAccounts.filter { fromAccount != null && it.id != fromAccount.id }
    val initialToId = editingTransferIn?.accountId ?: transferPeers.firstOrNull()?.id.orEmpty()
    var toId by rememberSaveable(editingPrimary?.id, fromAccount?.id) { mutableStateOf(initialToId) }
    val toAccount = transferPeers.firstOrNull { it.id == toId } ?: transferPeers.firstOrNull()

    val crossCurrencyPair = if (
        kind == TxKind.TRANSFER &&
        fromAccount != null &&
        toAccount != null &&
        fromAccount.currency != toAccount.currency
    ) {
        fromAccount.currency to toAccount.currency
    } else {
        null
    }
    var rateText by rememberSaveable(editingPrimary?.id, fromAccount?.currency, toAccount?.currency) {
        mutableStateOf(
            if (editingTransferOut != null && editingTransferIn != null &&
                fromAccount?.id == editingTransferOut.accountId && toAccount?.id == editingTransferIn.accountId &&
                fromAccount.currency != toAccount.currency
            ) {
                impliedTransferRateText(editingTransferOut.amountMinor, fromAccount.currency, editingTransferIn.amountMinor, toAccount.currency)
                    .ifEmpty { prefillExchangeRate(fromAccount.currency, toAccount.currency, exchangeRates) }
            } else {
                prefillExchangeRate(fromAccount?.currency, toAccount?.currency, exchangeRates)
            },
        )
    }

    val currency = fromAccount?.currency ?: "USD"
    val separator = DecimalFormatSymbols.getInstance().decimalSeparator
    val minor = parseSheetAmount(amount, currency, separator)
    val amountError = validateSheetAmount(amount, currency, minor)
    val isSplit = extraLegs.isNotEmpty() && kind != TxKind.TRANSFER

    val parsedExtraLegs = extraLegs.mapNotNull { leg ->
        val acc = selectableAccounts.firstOrNull { it.id == leg.accountId } ?: return@mapNotNull null
        val legMinor = parseSheetAmount(leg.amountText, acc.currency, separator) ?: return@mapNotNull null
        if (legMinor <= 0L) return@mapNotNull null
        SplitLegInput(acc, legMinor, kind == TxKind.EXPENSE, leg.categoryId ?: categoryId)
    }
    val parsedReturnedLegs = returnedLegs.mapNotNull { leg ->
        val acc = selectableAccounts.firstOrNull { it.id == leg.accountId } ?: return@mapNotNull null
        val legMinor = parseSheetAmount(leg.amountText, acc.currency, separator) ?: return@mapNotNull null
        if (legMinor <= 0L) return@mapNotNull null
        SplitLegInput(acc, legMinor, false, categoryId)
    }
    val parsedExpenseLoans = expenseLoanDrafts.mapNotNull { draft ->
        val name = (draft.selectedPersonName ?: draft.customBorrower).trim()
        if (name.isEmpty()) return@mapNotNull null
        val loanMinor = parseSheetAmount(draft.amountText, currency, separator) ?: return@mapNotNull null
        if (loanMinor <= 0L) return@mapNotNull null
        val contactId = loanPeople.firstOrNull { it.name.equals(name, ignoreCase = true) }?.contactId
        ExpenseLoanInput(name, contactId, loanMinor)
    }
    val returnedInPaymentCurrencyMinor = parsedReturnedLegs
        .filter { it.account.currency == currency }
        .sumOf { it.amountMinor }
    val expenseRemainderAfterLoans = if (minor != null && minor > 0L && expenseLoanDrafts.isNotEmpty() && parsedExpenseLoans.size == expenseLoanDrafts.size) {
        computeExpenseSplitRemainderMinor(minor, returnedInPaymentCurrencyMinor, parsedExpenseLoans.map { it.amountMinor })
    } else null
    val expenseLoansValid = expenseLoanDrafts.isEmpty() || (
        !isSplit &&
            fromAccount?.isCashOrBank() == true &&
            parsedExpenseLoans.size == expenseLoanDrafts.size &&
            expenseRemainderAfterLoans != null
        )

    val convertedToMinor = crossCurrencyPair?.let { (fromCur, toCur) ->
        computeConvertedToMinor(minor, fromCur, toCur, rateText, separator)
    }
    val hasValidRate = crossCurrencyPair?.let { (fromCur, toCur) ->
        isValidExchangeRate(fromCur, toCur, rateText, separator)
    } ?: true
    val baseValid = isSheetValid(kind, minor, amountError, fromAccount, toAccount, convertedToMinor)
    val valid = baseValid &&
        (!isScheduled || pendingReceipts.isEmpty()) &&
        (!isSplit || parsedExtraLegs.size == extraLegs.size) &&
        (returnedLegs.isEmpty() || parsedReturnedLegs.size == returnedLegs.size) &&
        expenseLoansValid

    val isDirty = amount != initialAmountStr ||
        note != editingPrimary?.note.orEmpty() ||
        categoryId != editingPrimary?.categoryId ||
        fromId != initialAccount?.id.orEmpty() ||
        toId != initialToId ||
        selectedDate != initialDate ||
        extraLegs != initialExtraLegs ||
        returnedLegs != initialReturnedLegs ||
        expenseLoanDrafts.isNotEmpty() ||
        pendingReceipts.isNotEmpty()

    val requestClose: () -> Unit = {
        if (isDirty && !busy) confirmDiscard = true else dismiss()
    }

    fun draftMovements(): String? = if (kind == TxKind.TRANSFER) {
        listOf(DraftMovement(requireNotNull(toAccount).id, convertedToMinor ?: requireNotNull(minor), false, null, true)).encodeMovements()
    } else {
        (parsedExtraLegs + parsedReturnedLegs).map {
            DraftMovement(it.account.id, it.amountMinor, it.isExpense, it.categoryId, false)
        }.encodeMovements()
    }

    val performSave: () -> Unit = {
        val trimmedNote = note.trim()
        val dateMillis = if (editingPrimary != null && selectedDate == epochMillisToLocalDate(editingPrimary.createdAt)) {
            editingPrimary.createdAt
        } else if (selectedDate == java.time.LocalDate.now()) {
            System.currentTimeMillis()
        } else {
            localDateToEpochMillis(selectedDate)
        }
        when {
            editingEntry != null && editingIsTransfer -> {
                val value = requireNotNull(minor)
                val source = requireNotNull(fromAccount)
                val destination = requireNotNull(toAccount)
                val toMinor = if (source.currency == destination.currency) value else requireNotNull(convertedToMinor)
                onUpdateTransfer(editingEntry, source, destination, value, toMinor, trimmedNote, dateMillis)
            }
            editingEntry != null && (editingGroup.size > 1 || extraLegs.isNotEmpty() || parsedReturnedLegs.isNotEmpty()) -> {
                val mainLeg = SplitLegInput(requireNotNull(fromAccount), requireNotNull(minor), kind == TxKind.EXPENSE, categoryId)
                val allLegs = listOf(mainLeg) + parsedExtraLegs + parsedReturnedLegs
                onUpdateSplitTransaction(editingEntry, allLegs, trimmedNote, dateMillis)
            }
            editingEntry != null -> onSaveEntry(
                editingEntry,
                requireNotNull(fromAccount),
                kind == TxKind.EXPENSE,
                requireNotNull(minor),
                trimmedNote,
                categoryId,
                dateMillis,
                emptyList(),
            )
            isScheduled -> onSaveSchedule(requireNotNull(fromAccount), kind != TxKind.INCOME, requireNotNull(minor),
                trimmedNote, frequency.code, categoryId.takeIf { kind == TxKind.EXPENSE }, scheduledDate, minuteOfDay, reminderTiming, draftMovements())
            kind == TxKind.TRANSFER -> {
                val value = requireNotNull(minor)
                val source = requireNotNull(fromAccount)
                val destination = requireNotNull(toAccount)
                val toMinor = if (source.currency == destination.currency) value else requireNotNull(convertedToMinor)
                onSaveTransfer(source, destination, value, toMinor, trimmedNote, dateMillis)
            }
            isSplit || parsedReturnedLegs.isNotEmpty() || parsedExpenseLoans.isNotEmpty() -> {
                val mainLeg = SplitLegInput(requireNotNull(fromAccount), requireNotNull(minor), kind == TxKind.EXPENSE, categoryId)
                val allLegs = listOf(mainLeg) + parsedExtraLegs + parsedReturnedLegs
                onSaveSplitTransaction(
                    allLegs,
                    trimmedNote.ifBlank { if (parsedReturnedLegs.isNotEmpty()) "Purchase with change" else "" },
                    dateMillis,
                    pendingReceipts,
                    parsedExpenseLoans,
                )
            }
            else -> onSaveEntry(null, requireNotNull(fromAccount), kind == TxKind.EXPENSE, requireNotNull(minor), trimmedNote, categoryId, dateMillis, pendingReceipts)
        }
    }

    ModalBottomSheet(
        onDismissRequest = requestClose,
        sheetState = sheetState,
        containerColor = colors.background,
    ) {
        if (isEditing && balancesHidden) {
            LedgerPrivacyGate(
                onReveal = onRevealBalances,
                onClose = dismiss,
            )
            return@ModalBottomSheet
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                SheetHeaderRow(
                    title = if (isEditing) "Edit transaction" else "New transaction",
                    canSave = valid && !busy,
                    busy = busy,
                    onCancel = requestClose,
                    onSave = performSave,
                )
            }
            HorizontalDivider(color = colors.divider)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
            TypeSelectorRow(
                isEditing = isEditing,
                selected = kind,
                transferEnabled = hasTransferPair,
                onSelect = { next ->
                    kind = next
                    if (next == TxKind.TRANSFER) {
                        isScheduled = false
                        extraLegs = emptyList()
                        returnedLegs = emptyList()
                        expenseLoanDrafts = emptyList()
                        if (fromAccount == null || fromAccount.isArchived) {
                            activeAccounts.firstOrNull()?.let { fromId = it.id }
                        }
                    } else if (next != TxKind.EXPENSE) {
                        returnedLegs = emptyList()
                    }
                },
                onSwitchEditorMode = onSwitchEditorMode,
            )

            // Match iOS: Income shows Timing near top; Expense puts Timing inside "More options"
            if (!isEditing && kind != TxKind.EXPENSE) {
                TimingSelectorSection(
                    isScheduled = isScheduled,
                    frequency = frequency,
                    onTimingChange = {
                        isScheduled = it
                    },
                    onFrequencyChange = { frequency = it },
                )
            }

            if (kind == TxKind.TRANSFER) {
                AmountInputCard(
                    amount = amount,
                    currency = currency,
                    separator = separator,
                    amountError = amountError,
                    onAmountChange = { amount = it },
                )
                AccountsSectionCard(
                    isTransfer = true,
                    accounts = selectableAccounts,
                    selectedFromId = fromAccount?.id,
                    peers = transferPeers,
                    selectedToId = toAccount?.id,
                    onSelectFrom = { fromId = it },
                    onSelectTo = { toId = it },
                )
                if (crossCurrencyPair != null) {
                    val savedRate = remember(crossCurrencyPair, exchangeRates) {
                        prefillExchangeRate(crossCurrencyPair.first, crossCurrencyPair.second, exchangeRates)
                    }
                    ExchangeRateSectionCard(
                        fromCurrency = crossCurrencyPair.first,
                        toCurrency = crossCurrencyPair.second,
                        rateText = rateText,
                        savedRate = savedRate,
                        convertedToMinor = convertedToMinor,
                        hasValidRate = hasValidRate,
                        hasAmount = minor != null && minor > 0L,
                        onRateChange = { rateText = it },
                    )
                }
                DetailsSectionCard(
                    showCategories = false,
                    showDate = !isScheduled,
                    selectedDate = selectedDate,
                    categories = categories,
                    selectedCategoryId = null,
                    note = note,
                    onDateSelected = { selectedDate = it },
                    onSelectCategory = {},
                    onNoteChange = { note = it },
                )
            } else {
                // iOS-style Payment section: Amount + Account + Category + inline "Split this payment"
                PaymentBreakdownCard(
                    isExpense = kind == TxKind.EXPENSE,
                    allowSplit = !isLinkedEdit,
                    amount = amount,
                    currency = currency,
                    separator = separator,
                    amountError = amountError,
                    accounts = selectableAccounts,
                    selectedAccountId = fromAccount?.id,
                    categories = categories,
                    selectedCategoryId = categoryId,
                    extraLegs = extraLegs,
                    activeAccounts = selectableAccounts,
                    onAmountChange = { amount = it },
                    onSelectAccount = { fromId = it },
                    onSelectCategory = { categoryId = it },
                    onAddExtraLeg = {
                        val nextAcc = activeAccounts.firstOrNull { it.id != fromAccount?.id }?.id ?: fromAccount?.id.orEmpty()
                        extraLegs = extraLegs + SplitLegDraft(UUID.randomUUID().toString(), nextAcc, "", categoryId)
                    },
                    onUpdateExtraLeg = { updated ->
                        extraLegs = extraLegs.map { if (it.id == updated.id) updated else it }
                    },
                    onRemoveExtraLeg = { id ->
                        extraLegs = extraLegs.filterNot { it.id == id }
                    },
                )

                // Date & Note section (matching iOS: Date + "What was this for?")
                DetailsSectionCard(
                    showCategories = false,
                    showDate = !isScheduled,
                    selectedDate = selectedDate,
                    categories = categories,
                    selectedCategoryId = categoryId,
                    note = note,
                    onDateSelected = { selectedDate = it },
                    onSelectCategory = { categoryId = it },
                    onNoteChange = { note = it },
                )

                // Receipts section
                if (editingEntry != null) {
                    LedgerCard {
                        ReceiptAttachments(editingEntry, receipts.filter { it.entryId == editingEntry.id }, onAddReceipt, onRemoveReceipt)
                    }
                } else if (!isScheduled) {
                    LedgerCard {
                        ReceiptAttachments(
                            entryId = newEntryId,
                            receipts = pendingReceipts,
                            onAdd = { pendingReceipts = pendingReceipts + it },
                            onRemove = { r -> pendingReceipts = pendingReceipts.filterNot { it.id == r.id } },
                            subtitle = "Receipts · Saved with transaction",
                        )
                    }
                }

                // Returned money section when editing an expense
                if (isEditing && !isLinkedEdit && kind == TxKind.EXPENSE && (returnedLegs.isNotEmpty() || showsExpenseOptions)) {
                    ReturnedMoneySectionCard(
                        legs = returnedLegs,
                        accounts = selectableAccounts,
                        separator = separator,
                        onAddLeg = {
                            val defaultAcc = fromAccount?.id ?: selectableAccounts.firstOrNull()?.id.orEmpty()
                            returnedLegs = returnedLegs + ReturnedLegDraft(UUID.randomUUID().toString(), defaultAcc, "")
                        },
                        onUpdateLeg = { updated ->
                            returnedLegs = returnedLegs.map { if (it.id == updated.id) updated else it }
                        },
                        onRemoveLeg = { id ->
                            returnedLegs = returnedLegs.filterNot { it.id == id }
                        },
                    )
                } else if (isEditing && !isLinkedEdit && kind == TxKind.EXPENSE) {
                    LedgerCard {
                        TextButton(
                            onClick = { showsExpenseOptions = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Record returned money", color = colors.accent, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // iOS-style "More options" disclosure for Expense (Schedule, Returned money & Loan)
                if (!isEditing && kind == TxKind.EXPENSE) {
                    if (showsExpenseOptions || isScheduled || returnedLegs.isNotEmpty() || expenseLoanDrafts.isNotEmpty()) {
                        TimingSelectorSection(
                            isScheduled = isScheduled,
                            frequency = frequency,
                            onTimingChange = {
                                isScheduled = it
                                if (it) {
                                    expenseLoanDrafts = emptyList()
                                }
                            },
                            onFrequencyChange = { frequency = it },
                        )
                        if (!isScheduled) {
                            ReturnedMoneySectionCard(
                                legs = returnedLegs,
                                accounts = activeAccounts,
                                separator = separator,
                                onAddLeg = {
                                    val defaultAcc = fromAccount?.id ?: activeAccounts.firstOrNull()?.id.orEmpty()
                                    returnedLegs = returnedLegs + ReturnedLegDraft(UUID.randomUUID().toString(), defaultAcc, "")
                                },
                                onUpdateLeg = { updated ->
                                    returnedLegs = returnedLegs.map { if (it.id == updated.id) updated else it }
                                },
                                onRemoveLeg = { id ->
                                    returnedLegs = returnedLegs.filterNot { it.id == id }
                                },
                            )
                            ExpenseLoanSectionCard(
                                currency = currency,
                                separator = separator,
                                loanPeople = loanPeople,
                                drafts = expenseLoanDrafts,
                                canAttachLoan = !isSplit && fromAccount?.isCashOrBank() == true,
                                remainderMinor = expenseRemainderAfterLoans,
                                hasInvalidTotal = expenseLoanDrafts.isNotEmpty() && parsedExpenseLoans.size == expenseLoanDrafts.size && minor != null && minor > 0L && expenseRemainderAfterLoans == null,
                                onToggle = { enabled ->
                                    expenseLoanDrafts = if (enabled) listOf(ExpenseLoanDraft(UUID.randomUUID().toString())) else emptyList()
                                },
                                onAddDraft = {
                                    expenseLoanDrafts = expenseLoanDrafts + ExpenseLoanDraft(UUID.randomUUID().toString())
                                },
                                onUpdateDraft = { updated ->
                                    expenseLoanDrafts = expenseLoanDrafts.map { if (it.id == updated.id) updated else it }
                                },
                                onRemoveDraft = { id ->
                                    expenseLoanDrafts = expenseLoanDrafts.filterNot { it.id == id }
                                },
                            )
                        }
                    } else {
                        LedgerCard {
                            TextButton(
                                onClick = { showsExpenseOptions = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("More options", color = colors.accent, fontWeight = FontWeight.SemiBold)
                            }
                            Text(
                                "Schedule, record returned money or track a loan.",
                                color = colors.textSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
            }

            if (isScheduled) {
                LedgerDatePickerRow(label = "First run", date = scheduledDate, onDateSelected = { scheduledDate = it })
                if (pendingReceipts.isNotEmpty()) Text("Switch back to Now to remove receipts before scheduling.", color = colors.expense)
                ScheduleTimeFields(minuteOfDay, { minuteOfDay = it }, reminderTiming) { reminderTiming = it }
            }
            if (error != null) {
                Text(error, color = colors.expense, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp))
            }
            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = valid && !busy,
                onClick = performSave,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Text(
                    when {
                        busy -> "Saving…"
                        isScheduled -> "Save schedule"
                        isEditing -> "Save changes"
                        else -> "Save"
                    },
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (valid && !isScheduled && expenseLoanDrafts.isEmpty() && editingEntry?.isTransfer != true &&
                editingEntry?.loanId == null && editingEntry?.savingsGoalId == null && editingEntry?.assetTradeId == null &&
                minor != null && minor > 0L && fromAccount != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        enabled = !busy,
                        onClick = { showSaveTemplateDialog = true },
                    ) {
                        Text(if (templateSavedNotice) "Saved as template" else "Save as template")
                    }
                    if (editingEntry != null) OutlinedButton(
                        modifier = Modifier.weight(1f),
                        enabled = !busy,
                        onClick = { onDuplicateEntry(editingEntry) },
                    ) {
                        Text("Duplicate")
                    }
                }
            }
            if (editingEntry != null) {
                TextButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    onClick = { confirmDelete = true },
                ) {
                    Text("Delete transaction", color = colors.expense, fontWeight = FontWeight.SemiBold)
                }
            }
            }
        }
    }
    if (confirmDiscard) {
        LedgerConfirmDialog(
            title = "Discard changes?",
            body = "Your transaction and receipt changes have not been saved.",
            confirmLabel = "Discard changes",
            destructive = true,
            onConfirm = {
                confirmDiscard = false
                dismiss()
            },
            onDismiss = { confirmDiscard = false },
        )
    }
    if (showSaveTemplateDialog && fromAccount != null && minor != null && minor > 0L) {
        var templateName by remember { mutableStateOf(note.trim().ifBlank { fromAccount.name }) }
        AlertDialog(
            onDismissRequest = { showSaveTemplateDialog = false },
            title = { Text("Save as template") },
            text = {
                OutlinedTextField(
                    value = templateName,
                    onValueChange = { templateName = it },
                    label = { Text("Template name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    enabled = templateName.trim().isNotEmpty(),
                    onClick = {
                        onSaveAsTemplate(
                            LedgerTemplateEntity(
                                id = UUID.randomUUID().toString(),
                                name = templateName.trim(),
                                accountId = fromAccount.id,
                                amountMinor = minor,
                                isExpense = kind != TxKind.INCOME,
                                movementsJson = draftMovements(),
                                note = note.trim(),
                                categoryId = categoryId.takeIf { kind == TxKind.EXPENSE },
                            ),
                        )
                        templateSavedNotice = true
                        showSaveTemplateDialog = false
                    },
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showSaveTemplateDialog = false }) { Text("Cancel") } },
        )
    }
    if (confirmDelete && editingEntry != null) {
        LedgerConfirmDialog(
            title = "Delete transaction?",
            body = "You can undo this immediately from the banner.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = {
                confirmDelete = false
                onDeleteEntry(editingEntry)
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun PaymentBreakdownCard(
    isExpense: Boolean,
    allowSplit: Boolean,
    amount: String,
    currency: String,
    separator: Char,
    amountError: String?,
    accounts: List<LedgerAccount>,
    selectedAccountId: String?,
    categories: List<LedgerCategoryEntity>,
    selectedCategoryId: String?,
    extraLegs: List<SplitLegDraft>,
    activeAccounts: List<LedgerAccount>,
    onAmountChange: (String) -> Unit,
    onSelectAccount: (String) -> Unit,
    onSelectCategory: (String?) -> Unit,
    onAddExtraLeg: () -> Unit,
    onUpdateExtraLeg: (SplitLegDraft) -> Unit,
    onRemoveExtraLeg: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val hasSplit = extraLegs.isNotEmpty()
    LedgerCard {
        if (hasSplit) {
            Text(
                if (isExpense) "Payment breakdown" else "Income breakdown",
                color = colors.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(if (isExpense) "Main payment" else "Main income", color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
        }
        OutlinedTextField(
            value = amount,
            onValueChange = onAmountChange,
            modifier = Modifier.fillMaxWidth(),
            textStyle = LocalTextStyle.current.copy(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
            prefix = {
                Text(
                    "$currency ",
                    color = colors.textSecondary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                )
            },
            placeholder = {
                Text(
                    if (currency == "LBP") "0" else "0${separator}00",
                    fontSize = 26.sp,
                    color = colors.textSecondary.copy(alpha = 0.5f),
                )
            },
            isError = amountError != null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        if (amountError != null) {
            Spacer(Modifier.height(4.dp))
            Text(amountError, color = colors.expense, fontSize = 12.sp)
        }
        Spacer(Modifier.height(10.dp))
        AccountDropdownField(
            label = "Account",
            accounts = accounts,
            selectedId = selectedAccountId,
            onSelect = onSelectAccount,
        )
        Spacer(Modifier.height(10.dp))
        CategoryBreadcrumbPickerField(
            label = "Category",
            categories = categories,
            selectedCategoryId = selectedCategoryId,
            allowNone = true,
            onSelect = onSelectCategory,
        )
        extraLegs.forEachIndexed { idx, leg ->
            HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 12.dp))
            val acc = activeAccounts.firstOrNull { it.id == leg.accountId }
            val legCur = acc?.currency ?: "USD"
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Additional payment ${idx + 2}", color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { onRemoveExtraLeg(leg.id) }) {
                    Text("Remove", color = colors.expense, fontSize = 12.sp)
                }
            }
            OutlinedTextField(
                value = leg.amountText,
                onValueChange = { onUpdateExtraLeg(leg.copy(amountText = it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Amount for this payment ($legCur)") },
                placeholder = { Text(if (legCur == "LBP") "0" else "0${separator}00") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            Spacer(Modifier.height(8.dp))
            AccountDropdownField(
                label = "Account",
                accounts = activeAccounts,
                selectedId = leg.accountId,
                onSelect = { onUpdateExtraLeg(leg.copy(accountId = it)) },
            )
            Spacer(Modifier.height(8.dp))
            CategoryBreadcrumbPickerField(
                label = "Category",
                categories = categories,
                selectedCategoryId = leg.categoryId,
                allowNone = true,
                onSelect = { onUpdateExtraLeg(leg.copy(categoryId = it)) },
            )
        }
        if (allowSplit) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onAddExtraLeg) {
                Text(
                    if (hasSplit) "Add another payment" else if (isExpense) "Split this payment" else "Split this income",
                    color = colors.accent,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (hasSplit) {
                Text(
                    "Each part can use a different account, category or currency.",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun ReturnedMoneySectionCard(
    legs: List<ReturnedLegDraft>,
    accounts: List<LedgerAccount>,
    separator: Char,
    onAddLeg: () -> Unit,
    onUpdateLeg: (ReturnedLegDraft) -> Unit,
    onRemoveLeg: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Text("Returned money", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        legs.forEachIndexed { idx, leg ->
            HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 10.dp))
            val acc = accounts.firstOrNull { it.id == leg.accountId }
            val cur = acc?.currency ?: "USD"
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Return ${idx + 1}", color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { onRemoveLeg(leg.id) }) {
                    Text("Remove", color = colors.expense, fontSize = 12.sp)
                }
            }
            OutlinedTextField(
                value = leg.amountText,
                onValueChange = { onUpdateLeg(leg.copy(amountText = it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Amount returned ($cur)") },
                placeholder = { Text(if (cur == "LBP") "0" else "0${separator}00") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            Spacer(Modifier.height(8.dp))
            AccountDropdownField(
                label = "Account",
                accounts = accounts,
                selectedId = leg.accountId,
                onSelect = { onUpdateLeg(leg.copy(accountId = it)) },
            )
        }
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = onAddLeg) {
            Text(
                if (legs.isEmpty()) "Add returned money" else "Add another receiving account",
                color = colors.accent,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(
            "Returned money may go to a different account and currency than the payment.",
            color = colors.textSecondary,
            fontSize = 12.sp,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExpenseLoanSectionCard(
    currency: String,
    separator: Char,
    loanPeople: List<LoanPersonEntry>,
    drafts: List<ExpenseLoanDraft>,
    canAttachLoan: Boolean,
    remainderMinor: Long?,
    hasInvalidTotal: Boolean,
    onToggle: (Boolean) -> Unit,
    onAddDraft: () -> Unit,
    onUpdateDraft: (ExpenseLoanDraft) -> Unit,
    onRemoveDraft: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Part of this payment was lent out",
                color = colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = drafts.isNotEmpty(), onCheckedChange = onToggle)
        }
        if (drafts.isNotEmpty()) {
            if (!canAttachLoan) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Use one cash or bank payment to add a loan to this expense.",
                    color = colors.expense,
                    fontSize = 12.sp,
                )
            }
            drafts.forEachIndexed { idx, draft ->
                HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 10.dp))
                if (drafts.size > 1) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Loan ${idx + 1}", color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = { onRemoveDraft(draft.id) }) {
                            Text("Remove loan", color = colors.expense, fontSize = 12.sp)
                        }
                    }
                }
                if (loanPeople.isNotEmpty()) {
                    var expanded by remember(draft.id) { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded = expanded,
                        onExpandedChange = { expanded = it },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedTextField(
                            value = draft.selectedPersonName ?: "New borrower",
                            onValueChange = {},
                            readOnly = true,
                            singleLine = true,
                            label = { Text("Borrower") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true).fillMaxWidth(),
                        )
                        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            DropdownMenuItem(
                                text = { Text("New borrower") },
                                onClick = {
                                    onUpdateDraft(draft.copy(selectedPersonName = null))
                                    expanded = false
                                },
                            )
                            loanPeople.forEach { person ->
                                DropdownMenuItem(
                                    text = { Text(person.name) },
                                    onClick = {
                                        onUpdateDraft(draft.copy(selectedPersonName = person.name, customBorrower = ""))
                                        expanded = false
                                    },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (draft.selectedPersonName == null) {
                    OutlinedTextField(
                        value = draft.customBorrower,
                        onValueChange = { onUpdateDraft(draft.copy(customBorrower = it)) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Borrower name") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    )
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedTextField(
                    value = draft.amountText,
                    onValueChange = { onUpdateDraft(draft.copy(amountText = it)) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Loan amount ($currency)") },
                    placeholder = { Text(if (currency == "LBP") "0" else "0${separator}00") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onAddDraft) {
                Text("Add another loan", color = colors.accent, fontWeight = FontWeight.SemiBold)
            }
            if (remainderMinor != null) {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Expense portion", color = colors.textSecondary, fontSize = 13.sp)
                    Text(formatCurrencyAmount(remainderMinor, currency), color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            } else if (hasInvalidTotal) {
                Text(
                    "The loans cannot exceed the payment after returned money.",
                    color = colors.expense,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Enter the full payment above. Each loan portion is tracked under Loans.",
                color = colors.textSecondary,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun SheetHeaderRow(
    title: String,
    canSave: Boolean,
    busy: Boolean,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TextButton(enabled = !busy, onClick = onCancel) {
            Text("Cancel", color = colors.textSecondary)
        }
        Text(
            text = title,
            color = colors.textPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        Button(
            enabled = canSave,
            onClick = onSave,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Text(if (busy) "Saving…" else "Save", fontWeight = FontWeight.SemiBold)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TypeSelectorRow(
    isEditing: Boolean,
    selected: TxKind,
    transferEnabled: Boolean,
    onSelect: (TxKind) -> Unit,
    onSwitchEditorMode: (EditorMode) -> Unit = {},
) {
    val colors = LocalLedgerColors.current
    var expanded by remember { mutableStateOf(false) }
    val options = when {
        isEditing && selected == TxKind.TRANSFER -> listOf(TxKind.TRANSFER)
        isEditing -> listOf(TxKind.EXPENSE, TxKind.INCOME)
        else -> TxKind.entries
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!isEditing) {
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                OutlinedTextField(
                    value = selected.label,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Type") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    options.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.label, color = if (option == selected) colors.accent else colors.textPrimary) },
                            enabled = option != TxKind.TRANSFER || transferEnabled,
                            onClick = { onSelect(option); expanded = false },
                        )
                    }
                    HorizontalDivider(color = colors.divider)
                    DropdownMenuItem(
                        text = { Text("Loan", color = colors.textPrimary) },
                        onClick = { expanded = false; onSwitchEditorMode(EditorMode.LOAN) },
                    )
                    DropdownMenuItem(
                        text = { Text("Physical asset", color = colors.textPrimary) },
                        onClick = { expanded = false; onSwitchEditorMode(EditorMode.PHYSICAL_ASSET) },
                    )
                    DropdownMenuItem(
                        text = { Text("Investment", color = colors.textPrimary) },
                        onClick = { expanded = false; onSwitchEditorMode(EditorMode.INVESTMENT_PURCHASE) },
                    )
                }
            }
        } else {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                options.forEachIndexed { index, option ->
                    SegmentedButton(
                        selected = selected == option,
                        onClick = { onSelect(option) },
                        enabled = option != TxKind.TRANSFER || transferEnabled,
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = colors.accent.copy(alpha = 0.16f),
                            activeContentColor = colors.accent,
                            activeBorderColor = colors.accent,
                            inactiveContainerColor = colors.surface,
                            inactiveContentColor = colors.textPrimary,
                            inactiveBorderColor = colors.divider,
                        ),
                        label = { Text(option.label, fontSize = 13.sp, fontWeight = FontWeight.Medium) },
                    )
                }
            }
        }
        if (!isEditing && !transferEnabled) {
            Text(
                text = "Add at least two active accounts to enable transfers.",
                color = colors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimingSelectorSection(
    isScheduled: Boolean,
    frequency: ScheduleFrequency,
    onTimingChange: (Boolean) -> Unit,
    onFrequencyChange: (ScheduleFrequency) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val timings = listOf(false to "Now", true to "Schedule")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            timings.forEachIndexed { index, (scheduled, label) ->
                SegmentedButton(
                    selected = isScheduled == scheduled,
                    onClick = { onTimingChange(scheduled) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = timings.size),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = colors.accent.copy(alpha = 0.16f),
                        activeContentColor = colors.accent,
                        activeBorderColor = colors.accent,
                        inactiveContainerColor = colors.surface,
                        inactiveContentColor = colors.textPrimary,
                        inactiveBorderColor = colors.divider,
                    ),
                    label = { Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium) },
                )
            }
        }
        if (isScheduled) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ScheduleFrequency.entries, key = { it.code }) { option ->
                    FilterChip(
                        selected = frequency == option,
                        onClick = { onFrequencyChange(option) },
                        label = { Text(option.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.accent.copy(alpha = 0.16f),
                            selectedLabelColor = colors.accent,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun AmountInputCard(
    amount: String,
    currency: String,
    separator: Char,
    amountError: String?,
    onAmountChange: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Text("Amount", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = amount,
            onValueChange = onAmountChange,
            modifier = Modifier.fillMaxWidth(),
            textStyle = LocalTextStyle.current.copy(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
            prefix = {
                Text(
                    "$currency ",
                    color = colors.textSecondary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                )
            },
            placeholder = {
                Text(
                    if (currency == "LBP") "0" else "0${separator}00",
                    fontSize = 26.sp,
                    color = colors.textSecondary.copy(alpha = 0.5f),
                )
            },
            isError = amountError != null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        if (amountError != null) {
            Spacer(Modifier.height(6.dp))
            Text(amountError, color = colors.expense, fontSize = 12.sp)
        }
    }
}

@Composable
private fun AccountsSectionCard(
    isTransfer: Boolean,
    accounts: List<LedgerAccount>,
    selectedFromId: String?,
    peers: List<LedgerAccount>,
    selectedToId: String?,
    onSelectFrom: (String) -> Unit,
    onSelectTo: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        AccountDropdownField(
            label = if (isTransfer) "From account" else "Account",
            accounts = accounts,
            selectedId = selectedFromId,
            onSelect = onSelectFrom,
        )
        if (isTransfer) {
            Spacer(Modifier.height(12.dp))
            if (peers.isEmpty()) {
                Text(
                    "Add a second active account to transfer between accounts.",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                )
            } else {
                AccountDropdownField(
                    label = "To account",
                    accounts = peers,
                    selectedId = selectedToId,
                    onSelect = onSelectTo,
                )
            }
        }
    }
}

@Composable
private fun ExchangeRateSectionCard(
    fromCurrency: String,
    toCurrency: String,
    rateText: String,
    savedRate: String,
    convertedToMinor: Long?,
    hasValidRate: Boolean,
    hasAmount: Boolean,
    onRateChange: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val showError = (!hasValidRate && rateText.isNotBlank()) ||
        (hasAmount && (convertedToMinor == null || convertedToMinor <= 0L))
    LedgerCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Exchange rate", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            if (savedRate.isNotBlank() && savedRate != rateText) {
                TextButton(onClick = { onRateChange(savedRate) }) {
                    Text("Use saved rate", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = rateText,
            onValueChange = onRateChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("1 $fromCurrency = … $toCurrency") },
            isError = showError,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        Spacer(Modifier.height(6.dp))
        if (convertedToMinor != null && convertedToMinor > 0L) {
            Text(
                text = "Destination receives: ${formatCurrencyAmount(convertedToMinor, toCurrency)}",
                color = colors.positive,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
        } else {
            Text(
                text = "Enter a positive exchange rate.",
                color = if (showError) colors.expense else colors.textSecondary,
                fontSize = 12.sp,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountDropdownField(
    label: String,
    accounts: List<LedgerAccount>,
    selectedId: String?,
    onSelect: (String) -> Unit,
) {
    val selected = accounts.firstOrNull { it.id == selectedId }
    val displayText = selected?.let { "${it.name} (${it.currency})" }.orEmpty()
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (accounts.isNotEmpty()) expanded = it },
        modifier = Modifier.fillMaxWidth(),
    ) {
        OutlinedTextField(
            value = displayText,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            accounts.forEach { item ->
                DropdownMenuItem(
                    text = { Text("${item.name} (${item.currency})") },
                    onClick = {
                        onSelect(item.id)
                        expanded = false
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

@Composable
private fun DetailsSectionCard(
    showCategories: Boolean,
    showDate: Boolean,
    selectedDate: java.time.LocalDate,
    categories: List<LedgerCategoryEntity>,
    selectedCategoryId: String?,
    note: String,
    onDateSelected: (java.time.LocalDate) -> Unit,
    onSelectCategory: (String?) -> Unit,
    onNoteChange: (String) -> Unit,
) {
    LedgerCard {
        if (showDate) {
            LedgerDatePickerRow(
                label = "Date",
                date = selectedDate,
                onDateSelected = onDateSelected,
            )
            Spacer(Modifier.height(12.dp))
        }
        if (showCategories) {
            CategoryBreadcrumbPickerField(
                label = "Category",
                categories = categories,
                selectedCategoryId = selectedCategoryId,
                allowNone = true,
                onSelect = onSelectCategory,
            )
            Spacer(Modifier.height(12.dp))
        }
        OutlinedTextField(
            value = note,
            onValueChange = onNoteChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("What was this for?") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            minLines = 1,
            maxLines = 4,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryDropdownField(
    categories: List<LedgerCategoryEntity>,
    selectedId: String?,
    onSelect: (String?) -> Unit,
) {
    val selectedName = categories.firstOrNull { it.id == selectedId }?.name ?: "None"
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = Modifier.fillMaxWidth(),
    ) {
        OutlinedTextField(
            value = selectedName,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text("Category") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text("None") },
                onClick = {
                    onSelect(null)
                    expanded = false
                },
                contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
            )
            categories.forEach { category ->
                DropdownMenuItem(
                    text = { Text(category.name) },
                    onClick = {
                        onSelect(category.id)
                        expanded = false
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

private fun resolveInitialAccount(
    form: Editor,
    accounts: List<LedgerAccount>,
    activeAccounts: List<LedgerAccount>,
): LedgerAccount? = form.account
    ?: form.entry?.let { entry -> accounts.firstOrNull { it.id == entry.accountId } }
    ?: activeAccounts.firstOrNull()
    ?: accounts.firstOrNull()

private fun initialTxKind(form: Editor): TxKind = when (form.mode) {
    EditorMode.INCOME -> TxKind.INCOME
    EditorMode.TRANSFER -> TxKind.TRANSFER
    EditorMode.EDIT_ENTRY -> when {
        form.entry?.isTransfer == true -> TxKind.TRANSFER
        form.entry?.isExpense == false -> TxKind.INCOME
        else -> TxKind.EXPENSE
    }
    else -> TxKind.EXPENSE
}

internal fun impliedTransferRateText(
    fromMinor: Long,
    fromCurrency: String,
    toMinor: Long,
    toCurrency: String,
): String {
    if (fromMinor <= 0L || toMinor <= 0L || fromCurrency == toCurrency) return ""
    val fromDiv = if (fromCurrency == "LBP") BigDecimal.ONE else BigDecimal(100)
    val toDiv = if (toCurrency == "LBP") BigDecimal.ONE else BigDecimal(100)
    val fromMajor = BigDecimal(fromMinor).divide(fromDiv, MathContext(12, RoundingMode.HALF_UP))
    val toMajor = BigDecimal(toMinor).divide(toDiv, MathContext(12, RoundingMode.HALF_UP))
    if (fromMajor <= BigDecimal.ZERO) return ""
    return toMajor.divide(fromMajor, MathContext(6, RoundingMode.HALF_UP)).stripTrailingZeros().toPlainString()
}

internal fun parseLocalizedMinor(
    amount: String,
    currency: String,
    separator: Char = DecimalFormatSymbols.getInstance().decimalSeparator,
    grouping: Char = DecimalFormatSymbols.getInstance().groupingSeparator,
): Long? {
    val input = amount.trim().map { it.digitToIntOrNull()?.digitToChar() ?: it }.joinToString("")
    val normalized = input.replace(separator, '.')
    // Editors can also contain canonical decimal strings from a saved draft.
    if (grouping == separator || grouping !in input ||
        (grouping == '.' && separator !in input && input.count { it == '.' } == 1 &&
            input.substringAfter('.').length in 1..2)
    ) return LedgerMoney.parseMinorUnits(normalized, currency)

    val whole = input.substringBefore(separator).removePrefix("-").removePrefix("+")
    val groups = whole.split(grouping)
    if (groups.first().length !in 1..3 || groups.drop(1).any { it.length != 3 } ||
        grouping in input.substringAfter(separator, "")
    ) return null
    return LedgerMoney.parseMinorUnits(input.replace(grouping.toString(), "").replace(separator, '.'), currency)
}

private fun parseSheetAmount(amount: String, currency: String, separator: Char): Long? {
    if (amount.isBlank()) return null
    return parseLocalizedMinor(amount, currency, separator)
}

private fun validateSheetAmount(amount: String, currency: String, minor: Long?): String? = when {
    amount.isBlank() -> null
    minor == null && currency == "LBP" -> "Enter a whole number in LBP."
    minor == null -> "Enter an amount with up to two decimal places."
    minor <= 0L -> "Enter an amount above zero."
    else -> null
}

private fun prefillExchangeRate(
    fromCurrency: String?,
    toCurrency: String?,
    exchangeRates: List<LedgerExchangeRateEntity>,
): String {
    if (fromCurrency == null || toCurrency == null || fromCurrency == toCurrency) return ""
    val direct = exchangeRates.firstOrNull {
        it.baseCurrency == fromCurrency && it.quoteCurrency == toCurrency
    }
    if (direct != null) return direct.rateText.trim()
    val reverse = exchangeRates.firstOrNull {
        it.baseCurrency == toCurrency && it.quoteCurrency == fromCurrency
    } ?: return ""
    return invertRateText(reverse.rateText)
}

private fun invertRateText(raw: String): String {
    val parsed = runCatching { BigDecimal(raw.trim()) }.getOrNull() ?: return ""
    if (parsed <= BigDecimal.ZERO) return ""
    return BigDecimal.ONE
        .divide(parsed, MathContext(6, RoundingMode.HALF_UP))
        .stripTrailingZeros()
        .toPlainString()
}

private fun computeConvertedToMinor(
    minor: Long?,
    fromCurrency: String,
    toCurrency: String,
    rateText: String,
    separator: Char,
): Long? {
    if (minor == null || minor <= 0L) return null
    val normalizedRate = rateText.trim().replace(separator, '.')
    if (normalizedRate.isEmpty()) return null
    return LedgerConversion.convertMinorUnits(
        minorUnits = minor,
        fromCurrency = fromCurrency,
        toCurrency = toCurrency,
        exchangeRate = ExchangeRateSpec(fromCurrency, toCurrency, normalizedRate),
    )
}

private fun isValidExchangeRate(
    fromCurrency: String,
    toCurrency: String,
    rateText: String,
    separator: Char,
): Boolean {
    val normalizedRate = rateText.trim().replace(separator, '.')
    if (normalizedRate.isEmpty()) return false
    return LedgerConversion.convertMinorUnits(
        minorUnits = 0L,
        fromCurrency = fromCurrency,
        toCurrency = toCurrency,
        exchangeRate = ExchangeRateSpec(fromCurrency, toCurrency, normalizedRate),
    ) != null
}

private fun isSheetValid(
    kind: TxKind,
    minor: Long?,
    amountError: String?,
    from: LedgerAccount?,
    to: LedgerAccount?,
    convertedToMinor: Long?,
): Boolean {
    if (minor == null || minor <= 0L || amountError != null || from == null) return false
    if (kind != TxKind.TRANSFER) return true
    if (to == null || from.id == to.id) return false
    return from.currency == to.currency || (convertedToMinor != null && convertedToMinor > 0L)
}

internal fun formatRawMinorInput(minorUnits: Long, currency: String): String {
    if (currency == "LBP") return minorUnits.toString()
    val sign = if (minorUnits < 0L) "-" else ""
    val absVal = abs(minorUnits)
    val whole = absVal / 100L
    val frac = (absVal % 100L).toString().padStart(2, '0')
    return "$sign$whole.$frac"
}
