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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionEditorSheet(
    form: Editor,
    accounts: List<LedgerAccount>,
    categories: List<LedgerCategoryEntity>,
    exchangeRates: List<LedgerExchangeRateEntity>,
    busy: Boolean,
    error: String?,
    dismiss: () -> Unit,
    onSaveEntry: (existing: LedgerEntry?, account: LedgerAccount, isExpense: Boolean, amountMinor: Long, note: String, categoryId: String?, createdAt: Long, pendingReceipts: List<LedgerReceiptEntity>) -> Unit,
    onSaveSplitTransaction: (legs: List<SplitLegInput>, note: String, createdAt: Long, pendingReceipts: List<LedgerReceiptEntity>) -> Unit,
    onDuplicateEntry: (LedgerEntry) -> Unit,
    onSaveAsTemplate: (LedgerTemplateEntity) -> Unit,
    onDeleteEntry: (LedgerEntry) -> Unit,
    receipts: List<LedgerReceiptEntity>,
    onAddReceipt: (LedgerReceiptEntity) -> Unit,
    onRemoveReceipt: (LedgerReceiptEntity) -> Unit,
    onSaveTransfer: (from: LedgerAccount, to: LedgerAccount, fromMinor: Long, toMinor: Long, note: String, createdAt: Long) -> Unit,
    onSaveSchedule: (account: LedgerAccount, isExpense: Boolean, amountMinor: Long, note: String, frequency: String, categoryId: String?) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val editingEntry = form.entry.takeIf { form.mode == EditorMode.EDIT_ENTRY }
    val isEditing = editingEntry != null
    val activeAccounts = accounts.filter { !it.isArchived }
    val selectableAccounts = if (isEditing) accounts else activeAccounts
    val hasTransferPair = activeAccounts.size >= 2
    val initialAccount = resolveInitialAccount(form, accounts, activeAccounts)
    val initialAmountStr = remember(form.mode, form.entry?.id, initialAccount?.currency) {
        form.entry?.let { formatRawMinorInput(it.amountMinor, initialAccount?.currency ?: "USD") }.orEmpty()
    }
    val initialDate = remember(form.mode, form.entry?.id) {
        form.entry?.createdAt?.takeIf { it > 0L }?.let { epochMillisToLocalDate(it) } ?: java.time.LocalDate.now()
    }

    var kind by rememberSaveable(form.mode, form.entry?.id) { mutableStateOf(initialTxKind(form)) }
    var isScheduled by rememberSaveable(form.mode, form.entry?.id) { mutableStateOf(false) }
    var frequency by rememberSaveable(form.mode, form.entry?.id) { mutableStateOf(ScheduleFrequency.MONTHLY) }
    var fromId by rememberSaveable(form.mode, form.entry?.id, form.account?.id) { mutableStateOf(initialAccount?.id.orEmpty()) }
    var amount by rememberSaveable(form.mode, form.entry?.id) { mutableStateOf(initialAmountStr) }
    var categoryId by rememberSaveable(form.mode, form.entry?.id) { mutableStateOf(form.entry?.categoryId) }
    var note by rememberSaveable(form.mode, form.entry?.id) { mutableStateOf(form.entry?.note.orEmpty()) }
    var selectedDate by remember(form.mode, form.entry?.id) { mutableStateOf(initialDate) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var showSaveTemplateDialog by remember { mutableStateOf(false) }
    var templateSavedNotice by remember { mutableStateOf(false) }

    val newEntryId = remember(form.mode, form.entry?.id) { UUID.randomUUID().toString() }
    var pendingReceipts by remember(form.mode, form.entry?.id) { mutableStateOf<List<LedgerReceiptEntity>>(emptyList()) }

    var isSplit by rememberSaveable(form.mode, form.entry?.id) { mutableStateOf(false) }
    var splitLegs by remember(form.mode, form.entry?.id) {
        val firstAcc = initialAccount?.id.orEmpty()
        val secondAcc = activeAccounts.firstOrNull { it.id != firstAcc }?.id ?: firstAcc
        mutableStateOf(
            listOf(
                SplitLegDraft(UUID.randomUUID().toString(), firstAcc, "", null),
                SplitLegDraft(UUID.randomUUID().toString(), secondAcc, "", null),
            ),
        )
    }
    var hasReturnedChange by rememberSaveable(form.mode, form.entry?.id) { mutableStateOf(false) }
    var returnAccountId by rememberSaveable(form.mode, form.entry?.id) { mutableStateOf(initialAccount?.id.orEmpty()) }
    var returnAmountText by rememberSaveable(form.mode, form.entry?.id) { mutableStateOf("") }

    val fromAccount = selectableAccounts.firstOrNull { it.id == fromId } ?: initialAccount
    val returnAccount = activeAccounts.firstOrNull { it.id == returnAccountId } ?: fromAccount
    val transferPeers = activeAccounts.filter { fromAccount != null && it.id != fromAccount.id }
    var toId by rememberSaveable(fromAccount?.id) { mutableStateOf(transferPeers.firstOrNull()?.id.orEmpty()) }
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
    var rateText by rememberSaveable(fromAccount?.currency, toAccount?.currency) {
        mutableStateOf(prefillExchangeRate(fromAccount?.currency, toAccount?.currency, exchangeRates))
    }

    val currency = fromAccount?.currency ?: "USD"
    val separator = DecimalFormatSymbols.getInstance().decimalSeparator
    val minor = parseSheetAmount(amount, currency, separator)
    val amountError = validateSheetAmount(amount, currency, minor)
    val returnMinor = if (hasReturnedChange && returnAccount != null) {
        parseSheetAmount(returnAmountText, returnAccount.currency, separator)
    } else null
    val parsedSplitLegs = if (isSplit) {
        splitLegs.mapNotNull { leg ->
            val acc = activeAccounts.firstOrNull { it.id == leg.accountId } ?: return@mapNotNull null
            val legMinor = parseSheetAmount(leg.amountText, acc.currency, separator) ?: return@mapNotNull null
            if (legMinor <= 0L) return@mapNotNull null
            SplitLegInput(acc, legMinor, kind == TxKind.EXPENSE, leg.categoryId ?: categoryId)
        }
    } else emptyList()
    val convertedToMinor = crossCurrencyPair?.let { (fromCur, toCur) ->
        computeConvertedToMinor(minor, fromCur, toCur, rateText, separator)
    }
    val hasValidRate = crossCurrencyPair?.let { (fromCur, toCur) ->
        isValidExchangeRate(fromCur, toCur, rateText, separator)
    } ?: true
    val valid = if (isSplit && !isEditing && !isScheduled && kind != TxKind.TRANSFER) {
        parsedSplitLegs.size == splitLegs.size && parsedSplitLegs.size >= 2
    } else {
        val baseValid = isSheetValid(kind, minor, amountError, fromAccount, toAccount, convertedToMinor)
        if (hasReturnedChange && !isEditing && !isScheduled && kind == TxKind.EXPENSE) {
            baseValid && returnAccount != null && returnMinor != null && returnMinor > 0L
        } else {
            baseValid
        }
    }
    val isDirty = amount != initialAmountStr ||
        note != form.entry?.note.orEmpty() ||
        categoryId != form.entry?.categoryId ||
        fromId != initialAccount?.id.orEmpty() ||
        selectedDate != initialDate ||
        isSplit ||
        hasReturnedChange ||
        pendingReceipts.isNotEmpty()

    val requestClose: () -> Unit = {
        if (isDirty && !busy) confirmDiscard = true else dismiss()
    }

    ModalBottomSheet(
        onDismissRequest = requestClose,
        sheetState = sheetState,
        containerColor = colors.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SheetHeaderRow(
                title = if (isEditing) "Edit transaction" else "New transaction",
                canSave = valid && !busy,
                busy = busy,
                onCancel = requestClose,
                onSave = {
                    val trimmedNote = note.trim()
                    val dateMillis = if (editingEntry != null && selectedDate == epochMillisToLocalDate(editingEntry.createdAt)) {
                        editingEntry.createdAt
                    } else if (selectedDate == java.time.LocalDate.now()) {
                        System.currentTimeMillis()
                    } else {
                        localDateToEpochMillis(selectedDate)
                    }
                    when {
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
                        kind == TxKind.TRANSFER -> {
                            val value = requireNotNull(minor)
                            val source = requireNotNull(fromAccount)
                            val destination = requireNotNull(toAccount)
                            val toMinor = if (source.currency == destination.currency) value else requireNotNull(convertedToMinor)
                            onSaveTransfer(source, destination, value, toMinor, trimmedNote, dateMillis)
                        }
                        isScheduled -> onSaveSchedule(requireNotNull(fromAccount), kind == TxKind.EXPENSE, requireNotNull(minor), trimmedNote, frequency.code, categoryId)
                        isSplit -> onSaveSplitTransaction(parsedSplitLegs, trimmedNote, dateMillis, pendingReceipts)
                        hasReturnedChange && kind == TxKind.EXPENSE && returnAccount != null && returnMinor != null && returnMinor > 0L -> {
                            val legs = listOf(
                                SplitLegInput(requireNotNull(fromAccount), requireNotNull(minor), true, categoryId),
                                SplitLegInput(returnAccount, returnMinor, false, categoryId),
                            )
                            onSaveSplitTransaction(legs, trimmedNote.ifBlank { "Purchase with change" }, dateMillis, pendingReceipts)
                        }
                        else -> onSaveEntry(null, requireNotNull(fromAccount), kind == TxKind.EXPENSE, requireNotNull(minor), trimmedNote, categoryId, dateMillis, pendingReceipts)
                    }
                },
            )
            TypeSelectorRow(
                isEditing = isEditing,
                selected = kind,
                transferEnabled = hasTransferPair,
                onSelect = { next ->
                    kind = next
                    if (next == TxKind.TRANSFER) {
                        isScheduled = false
                        isSplit = false
                        hasReturnedChange = false
                        if (fromAccount == null || fromAccount.isArchived) {
                            activeAccounts.firstOrNull()?.let { fromId = it.id }
                        }
                    } else if (next != TxKind.EXPENSE) {
                        hasReturnedChange = false
                    }
                },
            )
            if (!isEditing && kind != TxKind.TRANSFER) {
                TimingSelectorSection(
                    isScheduled = isScheduled,
                    frequency = frequency,
                    onTimingChange = {
                        isScheduled = it
                        if (it) {
                            isSplit = false
                            hasReturnedChange = false
                        }
                    },
                    onFrequencyChange = { frequency = it },
                )
            }
            if (!isEditing && !isScheduled && kind != TxKind.TRANSFER) {
                SplitAndChangeToggleCard(
                    isExpense = kind == TxKind.EXPENSE,
                    isSplit = isSplit,
                    hasReturnedChange = hasReturnedChange,
                    onSplitChange = {
                        isSplit = it
                        if (it) hasReturnedChange = false
                    },
                    onReturnedChangeToggle = {
                        hasReturnedChange = it
                        if (it) isSplit = false
                    },
                )
            }
            if (isSplit && !isEditing && !isScheduled && kind != TxKind.TRANSFER) {
                SplitLegsEditorCard(
                    legs = splitLegs,
                    accounts = activeAccounts,
                    categories = categories,
                    separator = separator,
                    onUpdateLeg = { updated -> splitLegs = splitLegs.map { if (it.id == updated.id) updated else it } },
                    onRemoveLeg = { id -> if (splitLegs.size > 2) splitLegs = splitLegs.filterNot { it.id == id } },
                    onAddLeg = {
                        val nextAcc = activeAccounts.firstOrNull()?.id.orEmpty()
                        splitLegs = splitLegs + SplitLegDraft(UUID.randomUUID().toString(), nextAcc, "", null)
                    },
                )
            } else {
                AmountInputCard(
                    amount = amount,
                    currency = currency,
                    separator = separator,
                    amountError = amountError,
                    onAmountChange = { amount = it },
                )
                AccountsSectionCard(
                    isTransfer = kind == TxKind.TRANSFER,
                    accounts = selectableAccounts,
                    selectedFromId = fromAccount?.id,
                    peers = transferPeers,
                    selectedToId = toAccount?.id,
                    onSelectFrom = { fromId = it },
                    onSelectTo = { toId = it },
                )
            }
            if (hasReturnedChange && !isSplit && !isEditing && !isScheduled && kind == TxKind.EXPENSE) {
                ReturnedChangeCard(
                    accounts = activeAccounts,
                    selectedAccountId = returnAccount?.id,
                    amountText = returnAmountText,
                    currency = returnAccount?.currency ?: "USD",
                    separator = separator,
                    onSelectAccount = { returnAccountId = it },
                    onAmountChange = { returnAmountText = it },
                )
            }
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
                showCategories = kind != TxKind.TRANSFER,
                showDate = !isScheduled,
                selectedDate = selectedDate,
                categories = categories,
                selectedCategoryId = categoryId,
                note = note,
                onDateSelected = { selectedDate = it },
                onSelectCategory = { categoryId = it },
                onNoteChange = { note = it },
            )
            if (!isEditing && !isScheduled && kind != TxKind.TRANSFER) {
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
            if (kind != TxKind.TRANSFER && !isSplit && minor != null && minor > 0L && fromAccount != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        enabled = !busy,
                        onClick = { showSaveTemplateDialog = true },
                    ) {
                        Text(if (templateSavedNotice) "Saved as template" else "Save as template")
                    }
                    if (editingEntry != null && !editingEntry.isTransfer && editingEntry.loanId == null && editingEntry.savingsGoalId == null && editingEntry.assetTradeId == null) {
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            enabled = !busy,
                            onClick = { onDuplicateEntry(editingEntry) },
                        ) {
                            Text("Duplicate")
                        }
                    }
                }
            }
            if (error != null) {
                Text(error, color = colors.expense, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp))
            }
            if (editingEntry != null) {
                ReceiptAttachments(editingEntry, receipts.filter { it.entryId == editingEntry.id }, onAddReceipt, onRemoveReceipt)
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
    if (confirmDiscard) {
        LedgerConfirmDialog(
            title = "Discard changes?",
            body = "Your unsaved changes will be lost.",
            confirmLabel = "Discard",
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
                                isExpense = kind == TxKind.EXPENSE,
                                note = note.trim(),
                                categoryId = categoryId,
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
private fun SplitAndChangeToggleCard(
    isExpense: Boolean,
    isSplit: Boolean,
    hasReturnedChange: Boolean,
    onSplitChange: (Boolean) -> Unit,
    onReturnedChangeToggle: (Boolean) -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Split payment", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("Pay or receive across multiple accounts", color = colors.textSecondary, fontSize = 12.sp)
            }
            Switch(checked = isSplit, onCheckedChange = onSplitChange)
        }
        if (isExpense) {
            HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 8.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Returned money / change", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("Record change returned to an account", color = colors.textSecondary, fontSize = 12.sp)
                }
                Switch(checked = hasReturnedChange, onCheckedChange = onReturnedChangeToggle)
            }
        }
    }
}

@Composable
private fun SplitLegsEditorCard(
    legs: List<SplitLegDraft>,
    accounts: List<LedgerAccount>,
    categories: List<LedgerCategoryEntity>,
    separator: Char,
    onUpdateLeg: (SplitLegDraft) -> Unit,
    onRemoveLeg: (String) -> Unit,
    onAddLeg: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Text("Split legs", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        legs.forEachIndexed { index, leg ->
            if (index > 0) HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 10.dp))
            val acc = accounts.firstOrNull { it.id == leg.accountId }
            val cur = acc?.currency ?: "USD"
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Leg ${index + 1}", color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                if (legs.size > 2) {
                    TextButton(onClick = { onRemoveLeg(leg.id) }) { Text("Remove", color = colors.expense, fontSize = 12.sp) }
                }
            }
            AccountDropdownField(
                label = "Account",
                accounts = accounts,
                selectedId = leg.accountId,
                onSelect = { onUpdateLeg(leg.copy(accountId = it)) },
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = leg.amountText,
                onValueChange = { onUpdateLeg(leg.copy(amountText = it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Amount ($cur)") },
                placeholder = { Text(if (cur == "LBP") "0" else "0${separator}00") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            Spacer(Modifier.height(8.dp))
            CategoryBreadcrumbPickerField(
                label = "Leg category (optional)",
                categories = categories,
                selectedCategoryId = leg.categoryId,
                allowNone = true,
                onSelect = { onUpdateLeg(leg.copy(categoryId = it)) },
            )
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onAddLeg, modifier = Modifier.fillMaxWidth()) {
            Text("+ Add leg")
        }
    }
}

@Composable
private fun ReturnedChangeCard(
    accounts: List<LedgerAccount>,
    selectedAccountId: String?,
    amountText: String,
    currency: String,
    separator: Char,
    onSelectAccount: (String) -> Unit,
    onAmountChange: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Text("Returned money / change", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        AccountDropdownField(
            label = "Returned to account",
            accounts = accounts,
            selectedId = selectedAccountId,
            onSelect = onSelectAccount,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = amountText,
            onValueChange = onAmountChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Change amount ($currency)") },
            placeholder = { Text(if (currency == "LBP") "0" else "0${separator}00") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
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
) {
    val colors = LocalLedgerColors.current
    val options = if (isEditing) listOf(TxKind.EXPENSE, TxKind.INCOME) else TxKind.entries
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
            label = { Text("Note (optional)") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            minLines = 2,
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
    EditorMode.EDIT_ENTRY -> if (form.entry?.isExpense == false) TxKind.INCOME else TxKind.EXPENSE
    else -> TxKind.EXPENSE
}

private fun parseSheetAmount(amount: String, currency: String, separator: Char): Long? {
    if (amount.isBlank()) return null
    return LedgerMoney.parseMinorUnits(amount.replace(separator, '.'), currency)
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
