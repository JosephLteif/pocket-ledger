package com.josephlteif.pocketledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.josephlteif.pocketledger.shared.LedgerMoney
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import kotlin.math.abs

data class LoanContactUiItem(val id: String, val name: String)

private val LoanCurrencies = listOf("USD", "EUR", "LBP")

private enum class LoanDirection(val label: String, val isLent: Boolean) {
    BORROWED("Borrowed", false),
    LENT("Lent", true),
}

private enum class BorrowedFundingOption(val label: String, val mode: String) {
    MONEY_RECEIVED("Money received", "cashMovement"),
    EXPENSE_PAID_FOR_ME("Expense paid for me", "expensePaidForBorrower"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoanEditorSheet(
    existing: LedgerLoanEntity? = null,
    accounts: List<LedgerAccount>,
    loanPeople: List<LoanPersonEntry>,
    exchangeRates: List<LedgerExchangeRateEntity>,
    busy: Boolean,
    error: String?,
    dismiss: () -> Unit,
    onOpenManagePeople: () -> Unit,
    onSaveLoan: (LoanSaveRequest) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isEdit = existing != null
    val eligibleAccounts = remember(accounts) { accounts.filter { it.isCashOrBank() } }

    var direction by rememberSaveable {
        mutableStateOf(if (existing == null || !existing.isLent) LoanDirection.BORROWED else LoanDirection.LENT)
    }
    var fundingOption by rememberSaveable {
        mutableStateOf(
            if (existing?.fundingMode == "expensePaidForBorrower") BorrowedFundingOption.EXPENSE_PAID_FOR_ME
            else BorrowedFundingOption.MONEY_RECEIVED,
        )
    }
    var useNewCounterparty by rememberSaveable {
        mutableStateOf(
            existing == null && loanPeople.isEmpty() ||
                (existing != null && loanPeople.none { it.contactId == existing.contactId && it.name.equals(existing.personName, true) }),
        )
    }
    var selectedPersonKey by rememberSaveable {
        mutableStateOf(
            existing?.let { ex ->
                loanPeople.firstOrNull { (ex.contactId != null && it.contactId == ex.contactId) || it.name.equals(ex.personName, true) }?.key
            } ?: loanPeople.firstOrNull()?.key.orEmpty(),
        )
    }
    var newCounterpartyName by rememberSaveable { mutableStateOf(if (useNewCounterparty) existing?.personName.orEmpty() else "") }
    var currency by rememberSaveable { mutableStateOf(existing?.currency ?: LoanCurrencies.first()) }
    var amount by rememberSaveable {
        mutableStateOf(existing?.let { formatAmount(it.principalMinor, it.currency).replace(",", "") }.orEmpty())
    }
    var accountId by rememberSaveable {
        mutableStateOf(
            existing?.fundingAccountId
                ?: eligibleAccounts.firstOrNull { it.currency == currency }?.id
                ?: eligibleAccounts.firstOrNull()?.id,
        )
    }
    var startDate by remember {
        mutableStateOf(
            existing?.startedAt?.takeIf { it > 0L }?.let { epochMillisToLocalDate(it) } ?: LocalDate.now(),
        )
    }
    var hasDueDate by rememberSaveable { mutableStateOf(existing?.dueDate != null) }
    var dueDate by remember {
        mutableStateOf(
            existing?.dueDate?.let { epochMillisToLocalDate(it) } ?: LocalDate.now().plusDays(14),
        )
    }
    var note by rememberSaveable { mutableStateOf(existing?.note.orEmpty()) }

    val selectedPerson = loanPeople.firstOrNull { it.key == selectedPersonKey }
    val resolvedName = if (useNewCounterparty || selectedPerson == null) newCounterpartyName.trim() else selectedPerson.name
    val resolvedContactId = if (useNewCounterparty || selectedPerson == null) null else selectedPerson.contactId
    val separator = DecimalFormatSymbols.getInstance().decimalSeparator
    val minor = if (isEdit) existing!!.principalMinor else parseLoanAmount(amount, currency, separator)
    val amountError = if (isEdit) null else validateLoanAmount(amount, currency, minor)

    val needsCashAccount = !isEdit && (direction.isLent || fundingOption == BorrowedFundingOption.MONEY_RECEIVED)
    val chosenAccount = eligibleAccounts.firstOrNull { it.id == accountId }
    val conversion = remember(minor, currency, chosenAccount, exchangeRates) {
        if (minor != null && minor > 0L && chosenAccount != null) {
            convertWithSavedRates(minor, currency, chosenAccount.currency, exchangeRates)
        } else null
    }
    val missingRate = needsCashAccount && chosenAccount != null && chosenAccount.currency != currency && conversion == null

    val amountLabel = when {
        direction.isLent -> "Total amount given"
        fundingOption == BorrowedFundingOption.EXPENSE_PAID_FOR_ME -> "Total paid for you"
        else -> "Total amount received"
    }
    val partyLabel = if (direction.isLent) "Borrower" else "Lender"
    val canSave = !busy && resolvedName.isNotBlank() && minor != null && minor > 0L && amountError == null &&
        (!needsCashAccount || (chosenAccount != null && !missingRate))

    ModalBottomSheet(
        onDismissRequest = dismiss,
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
            LoanSheetHeaderRow(
                title = if (isEdit) "Edit loan" else "New loan",
                canSave = canSave,
                busy = busy,
                onCancel = dismiss,
                onSave = {
                    val mode = when {
                        isEdit -> existing!!.fundingMode
                        direction.isLent -> "cashMovement"
                        else -> fundingOption.mode
                    }
                    onSaveLoan(
                        LoanSaveRequest(
                            existingId = existing?.id,
                            personName = resolvedName,
                            contactId = resolvedContactId,
                            currency = currency,
                            isLent = direction.isLent,
                            principalMinor = requireNotNull(minor),
                            fundingMode = mode,
                            fundingAccountId = if (needsCashAccount) chosenAccount?.id else existing?.fundingAccountId,
                            startedAt = localDateToEpochMillis(startDate),
                            dueDate = if (hasDueDate) localDateToEpochMillis(dueDate) else null,
                            note = note.trim().ifBlank { null },
                        ),
                    )
                },
            )
            if (!isEdit) {
                LoanDirectionSelector(selected = direction, onSelect = { direction = it })
            }
            LoanCounterpartyCard(
                label = partyLabel,
                people = loanPeople,
                selectedKey = selectedPersonKey,
                useNew = useNewCounterparty,
                newName = newCounterpartyName,
                busy = busy,
                onSelectPerson = { key ->
                    selectedPersonKey = key
                    useNewCounterparty = false
                },
                onSelectNew = { useNewCounterparty = true },
                onNewNameChange = { newCounterpartyName = it },
                onManagePeople = onOpenManagePeople,
            )
            if (!isEdit && !direction.isLent) {
                LoanFundingModeCard(selected = fundingOption, onSelect = { fundingOption = it })
            }
            if (!isEdit) {
                LoanAmountCurrencyCard(
                    label = amountLabel,
                    currency = currency,
                    amount = amount,
                    separator = separator,
                    amountError = amountError,
                    onSelectCurrency = { currency = it },
                    onAmountChange = { amount = it },
                )
            }
            if (needsCashAccount) {
                LoanFundingAccountCard(
                    title = if (direction.isLent) "Money given from" else "Money received into",
                    accounts = eligibleAccounts,
                    selectedAccountId = chosenAccount?.id,
                    loanCurrency = currency,
                    conversion = conversion,
                    missingRate = missingRate,
                    onSelectAccount = { accountId = it },
                )
            }
            LedgerCard {
                if (!isEdit) {
                    LedgerDatePickerRow(
                        label = "Started",
                        date = startDate,
                        maxDate = LocalDate.now(),
                        onDateSelected = { startDate = it },
                    )
                    Spacer(Modifier.height(10.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Add due date", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Switch(checked = hasDueDate, onCheckedChange = { hasDueDate = it })
                }
                if (hasDueDate) {
                    Spacer(Modifier.height(8.dp))
                    LedgerDatePickerRow(
                        label = "Due date",
                        date = dueDate,
                        onDateSelected = { dueDate = it },
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Description (optional)") },
                    minLines = 2,
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (error != null) {
                Text(error, color = colors.expense, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManageLoanPeopleSheet(
    people: List<LoanPersonEntry>,
    onDismiss: () -> Unit,
    onAddPerson: (String) -> Unit,
    onRenamePerson: (LoanPersonEntry, String) -> Unit,
    onMergePerson: (source: LoanPersonEntry, target: LoanPersonEntry) -> Unit,
    onDeletePerson: (LoanPersonEntry) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var showAdd by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<LoanPersonEntry?>(null) }
    var mergeSource by remember { mutableStateOf<LoanPersonEntry?>(null) }
    var mergeConfirm by remember { mutableStateOf<Pair<LoanPersonEntry, LoanPersonEntry>?>(null) }
    var deleteTarget by remember { mutableStateOf<LoanPersonEntry?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) { Text("Done", color = colors.accent, fontWeight = FontWeight.SemiBold) }
                Text("Manage people", color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { showAdd = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = colors.accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            }
            if (people.isEmpty()) {
                LedgerEmptyState(
                    icon = Icons.Filled.Person,
                    title = "No people yet",
                    body = "Save lenders and borrowers here to keep loans grouped and easy to settle.",
                    actionLabel = "Add person",
                    onAction = { showAdd = true },
                )
            } else {
                LedgerCard {
                    people.forEachIndexed { index, person ->
                        if (index > 0) HorizontalDivider(color = colors.divider)
                        ManagePersonRow(
                            person = person,
                            canMerge = people.size > 1,
                            onRename = { renameTarget = person },
                            onMerge = { mergeSource = person },
                            onDelete = { deleteTarget = person },
                        )
                    }
                }
            }
        }
    }

    if (showAdd) {
        PersonNameDialog(
            title = "New person",
            initialName = "",
            existingNames = people.map { it.name },
            onDismiss = { showAdd = false },
            onConfirm = { name ->
                onAddPerson(name)
                showAdd = false
            },
        )
    }
    renameTarget?.let { target ->
        PersonNameDialog(
            title = "Rename person",
            initialName = target.name,
            existingNames = people.filter { it.key != target.key }.map { it.name },
            onDismiss = { renameTarget = null },
            onConfirm = { nextName ->
                onRenamePerson(target, nextName)
                renameTarget = null
            },
        )
    }
    mergeSource?.let { source ->
        val candidates = people.filter { it.key != source.key }
        AlertDialog(
            onDismissRequest = { mergeSource = null },
            containerColor = colors.surface,
            title = { Text("Merge ${source.name} into…", color = colors.textPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    candidates.forEach { candidate ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    mergeConfirm = source to candidate
                                    mergeSource = null
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Filled.Person, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                            Text(candidate.name, color = colors.textPrimary, fontSize = 14.sp)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { mergeSource = null }) { Text("Cancel") } },
        )
    }
    mergeConfirm?.let { (source, target) ->
        LedgerConfirmDialog(
            title = "Merge people?",
            body = "Move all loans for ${source.name} to ${target.name}? Payments stay intact. This cannot be undone.",
            confirmLabel = "Merge",
            onConfirm = {
                onMergePerson(source, target)
                mergeConfirm = null
            },
            onDismiss = { mergeConfirm = null },
        )
    }
    deleteTarget?.let { target ->
        LedgerConfirmDialog(
            title = "Delete ${target.name}?",
            body = "Related loans and payment history will remain in history with this name. Only the saved person will be removed.",
            confirmLabel = "Delete person",
            destructive = true,
            onConfirm = {
                onDeletePerson(target)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null },
        )
    }
}

@Composable
private fun ManagePersonRow(
    person: LoanPersonEntry,
    canMerge: Boolean,
    onRename: () -> Unit,
    onMerge: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onRename).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(shape = CircleShape, color = colors.accent.copy(alpha = 0.12f)) {
            Icon(Icons.Filled.Person, contentDescription = null, tint = colors.accent, modifier = Modifier.padding(8.dp).size(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(person.name, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!person.isSavedContact) {
                Text("From loan history", color = colors.textSecondary, fontSize = 11.sp)
            }
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Options for ${person.name}", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Rename") },
                    leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { menuOpen = false; onRename() },
                )
                if (canMerge) {
                    DropdownMenuItem(
                        text = { Text("Merge into…") },
                        onClick = { menuOpen = false; onMerge() },
                    )
                }
                DropdownMenuItem(
                    text = { Text("Delete person", color = colors.expense) },
                    leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = colors.expense, modifier = Modifier.size(18.dp)) },
                    onClick = { menuOpen = false; onDelete() },
                )
            }
        }
    }
}

@Composable
private fun PersonNameDialog(
    title: String,
    initialName: String,
    existingNames: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var name by remember { mutableStateOf(initialName) }
    val trimmed = name.trim()
    val duplicate = trimmed.isNotEmpty() && existingNames.any { it.equals(trimmed, ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text(title, color = colors.textPrimary, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    isError = duplicate,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (duplicate) {
                    Text("A person with this name already exists.", color = colors.expense, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = trimmed.isNotEmpty() && !duplicate, onClick = { onConfirm(trimmed) }) {
                Text("Save", color = colors.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoanPaymentSheet(
    loan: LedgerLoanEntity,
    accounts: List<LedgerAccount>,
    exchangeRates: List<LedgerExchangeRateEntity>,
    onDismiss: () -> Unit,
    onConfirm: (loanAmountMinor: Long, accountAmountMinor: Long, accountId: String, dateMillis: Long) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val eligibleAccounts = remember(accounts) { accounts.filter { it.isCashOrBank() } }
    var selectedAccountId by remember {
        mutableStateOf(
            loan.fundingAccountId?.takeIf { id -> eligibleAccounts.any { it.id == id } }
                ?: eligibleAccounts.firstOrNull { it.currency == loan.currency }?.id
                ?: eligibleAccounts.firstOrNull()?.id,
        )
    }
    val selectedAccount = eligibleAccounts.firstOrNull { it.id == selectedAccountId }
    val inputCurrency = selectedAccount?.currency ?: loan.currency
    var amountText by remember { mutableStateOf("") }
    var paymentDate by remember { mutableStateOf(LocalDate.now()) }
    val separator = DecimalFormatSymbols.getInstance().decimalSeparator
    val accountMinor = parseLoanAmount(amountText, inputCurrency, separator)
    val conversion = remember(accountMinor, inputCurrency, loan.currency, exchangeRates) {
        if (accountMinor != null && accountMinor > 0L) {
            convertWithSavedRates(accountMinor, inputCurrency, loan.currency, exchangeRates)
        } else null
    }
    val appliedToLoan = conversion?.first
    val outstanding = loan.outstandingMinor()
    val missingRate = selectedAccount != null && inputCurrency != loan.currency && conversion == null
    val overLimit = appliedToLoan != null && appliedToLoan > outstanding
    val canSave = selectedAccount != null && accountMinor != null && accountMinor > 0L &&
        appliedToLoan != null && appliedToLoan in 1L..outstanding

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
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
            LoanSheetHeaderRow(
                title = if (loan.isLent) "Record collection" else "Record repayment",
                canSave = canSave,
                busy = false,
                onCancel = onDismiss,
                onSave = {
                    onConfirm(
                        requireNotNull(appliedToLoan),
                        requireNotNull(accountMinor),
                        requireNotNull(selectedAccount).id,
                        localDateToEpochMillis(paymentDate),
                    )
                },
            )
            LoanFundingAccountCard(
                title = if (loan.isLent) "Deposit into" else "Pay from",
                accounts = eligibleAccounts,
                selectedAccountId = selectedAccount?.id,
                loanCurrency = loan.currency,
                conversion = null,
                missingRate = false,
                onSelectAccount = { selectedAccountId = it },
            )
            LedgerCard {
                Text("Amount ($inputCurrency)", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    modifier = Modifier.fillMaxWidth(),
                    prefix = { Text("$inputCurrency ", color = colors.textSecondary) },
                    placeholder = { Text(if (inputCurrency == "LBP") "0" else "0${separator}00") },
                    singleLine = true,
                    isError = overLimit || missingRate,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Spacer(Modifier.height(10.dp))
                LedgerDatePickerRow(
                    label = "Date",
                    date = paymentDate,
                    maxDate = LocalDate.now(),
                    onDateSelected = { paymentDate = it },
                )
            }
            LedgerCard {
                Text("Loan balance", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Outstanding", color = colors.textSecondary, fontSize = 13.sp)
                    TabularAmountText(formatCurrencyAmount(outstanding, loan.currency), colors.textPrimary, fontSize = 14.sp)
                }
                if (appliedToLoan != null) {
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Applied to loan", color = colors.textSecondary, fontSize = 13.sp)
                        TabularAmountText(
                            formatCurrencyAmount(appliedToLoan, loan.currency),
                            if (overLimit) colors.expense else colors.positive,
                            fontSize = 14.sp,
                        )
                    }
                }
                if (missingRate) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Add an exchange rate in More → Exchange Rates to convert $inputCurrency to ${loan.currency}.",
                        color = colors.expense,
                        fontSize = 12.sp,
                    )
                } else if (overLimit) {
                    Spacer(Modifier.height(6.dp))
                    Text("Amount exceeds the outstanding loan balance.", color = colors.expense, fontSize = 12.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoanPersonSettlementSheet(
    personName: String,
    currency: String,
    netMinor: Long,
    accounts: List<LedgerAccount>,
    exchangeRates: List<LedgerExchangeRateEntity>,
    onDismiss: () -> Unit,
    onConfirm: (accountId: String, dateMillis: Long) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val eligibleAccounts = remember(accounts) { accounts.filter { it.isCashOrBank() } }
    var selectedAccountId by remember {
        mutableStateOf(
            eligibleAccounts.firstOrNull { it.currency == currency }?.id ?: eligibleAccounts.firstOrNull()?.id,
        )
    }
    var date by remember { mutableStateOf(LocalDate.now()) }
    val selectedAccount = eligibleAccounts.firstOrNull { it.id == selectedAccountId }
    val netAbs = abs(netMinor)
    val conversion = remember(netAbs, currency, selectedAccount, exchangeRates) {
        if (netAbs > 0L && selectedAccount != null) {
            convertWithSavedRates(netAbs, currency, selectedAccount.currency, exchangeRates)
        } else null
    }
    val missingRate = netAbs > 0L && selectedAccount != null && selectedAccount.currency != currency && conversion == null
    val canSave = netAbs == 0L || (selectedAccount != null && !missingRate)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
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
            LoanSheetHeaderRow(
                title = if (netAbs == 0L) "Close balanced loans" else "Settle with accounts",
                canSave = canSave,
                busy = false,
                onCancel = onDismiss,
                onSave = { onConfirm(selectedAccount?.id.orEmpty(), localDateToEpochMillis(date)) },
            )
            LedgerCard {
                Text(
                    text = when {
                        netMinor > 0L -> "Collect from $personName"
                        netMinor < 0L -> "Pay $personName"
                        else -> "Reciprocal loans balance to zero"
                    },
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                TabularAmountText(
                    text = formatCurrencyAmount(netAbs, currency),
                    color = if (netMinor >= 0L) colors.positive else colors.expense,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (netAbs > 0L) {
                LoanFundingAccountCard(
                    title = if (netMinor > 0L) "Deposit into" else "Pay from",
                    accounts = eligibleAccounts,
                    selectedAccountId = selectedAccount?.id,
                    loanCurrency = currency,
                    conversion = conversion,
                    missingRate = missingRate,
                    onSelectAccount = { selectedAccountId = it },
                )
            }
            LedgerCard {
                LedgerDatePickerRow(
                    label = "Settlement date",
                    date = date,
                    maxDate = LocalDate.now(),
                    onDateSelected = { date = it },
                )
            }
        }
    }
}

@Composable
private fun LoanSheetHeaderRow(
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
private fun LoanDirectionSelector(
    selected: LoanDirection,
    onSelect: (LoanDirection) -> Unit,
) {
    val colors = LocalLedgerColors.current
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        LoanDirection.entries.forEachIndexed { index, option ->
            SegmentedButton(
                selected = selected == option,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = LoanDirection.entries.size),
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoanCounterpartyCard(
    label: String,
    people: List<LoanPersonEntry>,
    selectedKey: String,
    useNew: Boolean,
    newName: String,
    busy: Boolean,
    onSelectPerson: (String) -> Unit,
    onSelectNew: () -> Unit,
    onNewNameChange: (String) -> Unit,
    onManagePeople: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val selectedName = if (useNew) "New counterparty" else people.firstOrNull { it.key == selectedKey }?.name ?: "New counterparty"

    LedgerCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            TextButton(enabled = !busy, onClick = onManagePeople) {
                Text("Manage people", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { if (!busy) expanded = it },
        ) {
            OutlinedTextField(
                value = selectedName,
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null, tint = colors.accent) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem(
                    text = { Text("New counterparty", fontWeight = FontWeight.Medium) },
                    trailingIcon = if (useNew) ({ Icon(Icons.Filled.Check, contentDescription = null, tint = colors.accent) }) else null,
                    onClick = { onSelectNew(); expanded = false },
                )
                people.forEach { person ->
                    DropdownMenuItem(
                        text = { Text(person.name) },
                        trailingIcon = if (!useNew && person.key == selectedKey) {
                            { Icon(Icons.Filled.Check, contentDescription = null, tint = colors.accent) }
                        } else null,
                        onClick = { onSelectPerson(person.key); expanded = false },
                    )
                }
            }
        }
        if (useNew || people.isEmpty()) {
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = newName,
                onValueChange = onNewNameChange,
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
                label = { Text("$label name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoanFundingModeCard(
    selected: BorrowedFundingOption,
    onSelect: (BorrowedFundingOption) -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Text("How did you get it?", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            BorrowedFundingOption.entries.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = selected == option,
                    onClick = { onSelect(option) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = BorrowedFundingOption.entries.size),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = colors.accent.copy(alpha = 0.16f),
                        activeContentColor = colors.accent,
                        activeBorderColor = colors.accent,
                        inactiveContainerColor = colors.surface,
                        inactiveContentColor = colors.textPrimary,
                        inactiveBorderColor = colors.divider,
                    ),
                    label = { Text(option.label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (selected == BorrowedFundingOption.MONEY_RECEIVED) {
                "Deposits the borrowed funds into one of your cash or bank accounts."
            } else {
                "Records what you owe without changing any of your account balances."
            },
            color = colors.textSecondary,
            fontSize = 12.sp,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoanFundingAccountCard(
    title: String,
    accounts: List<LedgerAccount>,
    selectedAccountId: String?,
    loanCurrency: String,
    conversion: Pair<Long, LedgerExchangeRateEntity?>?,
    missingRate: Boolean,
    onSelectAccount: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var expanded by remember { mutableStateOf(false) }
    val selected = accounts.firstOrNull { it.id == selectedAccountId }

    LedgerCard {
        Text(title, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        if (accounts.isEmpty()) {
            Text("Add a cash or bank account first to fund this loan.", color = colors.expense, fontSize = 13.sp)
        } else {
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                OutlinedTextField(
                    value = selected?.let { "${it.name} (${it.currency})" } ?: "Select account",
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    accounts.forEach { account ->
                        DropdownMenuItem(
                            text = { Text("${account.name} · ${account.currency}") },
                            onClick = { onSelectAccount(account.id); expanded = false },
                        )
                    }
                }
            }
            if (selected != null && selected.currency != loanCurrency) {
                Spacer(Modifier.height(8.dp))
                if (missingRate) {
                    Text(
                        "Add an exchange rate in More → Exchange Rates to convert $loanCurrency to ${selected.currency}.",
                        color = colors.expense,
                        fontSize = 12.sp,
                    )
                } else if (conversion != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Cash movement", color = colors.textSecondary, fontSize = 12.sp)
                        TabularAmountText(formatCurrencyAmount(conversion.first, selected.currency), colors.textPrimary, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun LoanAmountCurrencyCard(
    label: String,
    currency: String,
    amount: String,
    separator: Char,
    amountError: String?,
    onSelectCurrency: (String) -> Unit,
    onAmountChange: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Text("Currency", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LoanCurrencies.forEach { code ->
                FilterChip(
                    selected = currency == code,
                    onClick = { onSelectCurrency(code) },
                    label = { Text(code) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.accent.copy(alpha = 0.16f),
                        selectedLabelColor = colors.accent,
                    ),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(label, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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

private fun parseLoanAmount(amount: String, currency: String, separator: Char): Long? {
    if (amount.isBlank()) return null
    return LedgerMoney.parseMinorUnits(amount.replace(separator, '.'), currency)
}

private fun validateLoanAmount(amount: String, currency: String, minor: Long?): String? = when {
    amount.isBlank() -> null
    minor == null && currency == "LBP" -> "Enter a whole number in LBP."
    minor == null -> "Enter an amount with up to two decimal places."
    minor <= 0L -> "Enter an amount above zero."
    else -> null
}
