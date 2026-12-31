package com.josephlteif.pocketledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import java.time.LocalDate
import java.util.UUID
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.josephlteif.pocketledger.shared.RecurrenceFrequency
import kotlin.math.max
import kotlin.math.roundToInt

private val MoreSupportedCurrencies = listOf("USD", "LBP", "EUR")

data class SavingsGoalUiItem(
    val id: String,
    val name: String,
    val currency: String,
    val targetMinor: Long,
    val savedMinor: Long,
    val targetDate: Long? = null,
)

data class ScheduledUiItem(
    val id: String,
    val accountId: String,
    val accountName: String,
    val currency: String,
    val amountMinor: Long,
    val isExpense: Boolean,
    val note: String,
    val frequency: String,
    val nextDateText: String,
    val isEnabled: Boolean,
)

data class TemplateUiItem(
    val id: String,
    val name: String,
    val accountId: String,
    val accountName: String,
    val currency: String,
    val amountMinor: Long,
    val isExpense: Boolean,
    val note: String,
    val categoryId: String? = null,
    val categoryPath: String? = null,
    val movementsJson: String? = null,
)

@Composable
fun SavingsGoalsScreen(
    items: List<SavingsGoalUiItem>,
    snapshot: LedgerSnapshot,
    balancesHidden: Boolean,
    onSave: (existingId: String?, name: String, currency: String, targetMinor: Long, targetDate: Long?, initialSavedMinor: Long) -> Unit,
    onContribute: (SavingsGoalUiItem, Long, String?) -> Unit,
    onDelete: (SavingsGoalUiItem) -> Unit,
) {
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var editingGoal by remember { mutableStateOf<SavingsGoalUiItem?>(null) }
    var contributeTarget by remember { mutableStateOf<SavingsGoalUiItem?>(null) }
    var deleteTarget by remember { mutableStateOf<SavingsGoalUiItem?>(null) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        MoreFeatureHeaderRow(
            title = "Savings goals",
            subtitle = "Track savings targets without changing account balances.",
            actionLabel = "Add",
            onAction = { editingGoal = null; showAddDialog = true },
        )
        if (items.isEmpty()) {
            val colors = LocalLedgerColors.current
            LedgerCard {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(LedgerIcons.Tag, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(30.dp))
                    Text("No savings goals yet", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Choose a target and update your progress as you save.",
                        color = colors.textSecondary,
                        fontSize = 14.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = { editingGoal = null; showAddDialog = true },
                        shape = androidx.compose.foundation.shape.CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp),
                    ) {
                        Text("Create a goal", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        } else {
            for (goal in items) {
                SavingsGoalCard(
                    item = goal,
                    payments = snapshot.entries.filter { it.savingsGoalId == goal.id },
                    balancesHidden = balancesHidden,
                    onContribute = { contributeTarget = goal },
                    onEdit = { editingGoal = goal; showAddDialog = true },
                    onDelete = { deleteTarget = goal },
                )
            }
        }
    }

    if (showAddDialog) {
        AddSavingsGoalDialog(
            existing = editingGoal,
            onDismiss = { showAddDialog = false; editingGoal = null },
            onConfirm = { name, currency, targetMinor, targetDate, initialSavedMinor ->
                onSave(editingGoal?.id, name, currency, targetMinor, targetDate, initialSavedMinor)
                showAddDialog = false
                editingGoal = null
            },
        )
    }
    contributeTarget?.let { goal ->
        ContributeSavingsGoalDialog(
            goal = goal,
            accounts = snapshot.accounts.filter { it.canSettle(goal.currency) },
            onDismiss = { contributeTarget = null },
            onConfirm = { amountMinor, accountId ->
                onContribute(goal, amountMinor, accountId)
                contributeTarget = null
            },
        )
    }
    deleteTarget?.let { target ->
        LedgerConfirmDialog(
            title = "Delete ${target.name}?",
            body = "Removes this savings goal permanently.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = { onDelete(target); deleteTarget = null },
            onDismiss = { deleteTarget = null },
        )
    }
}

@Composable
private fun SavingsGoalCard(
    item: SavingsGoalUiItem,
    payments: List<LedgerEntry>,
    balancesHidden: Boolean,
    onContribute: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    val remaining = max(0L, item.targetMinor - item.savedMinor)
    val reached = item.targetMinor > 0L && item.savedMinor >= item.targetMinor
    val progress = if (item.targetMinor > 0L) {
        (item.savedMinor.toFloat() / item.targetMinor.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val percentLabel = if (reached) "Goal reached" else "${(progress * 100f).roundToInt()}% funded"
    val barColor = if (reached) colors.positive else colors.accent

    LedgerCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                item.name,
                color = colors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${(progress * 100f).roundToInt()}%",
                color = barColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(5.dp),
            color = barColor,
            trackColor = colors.surfaceElevated,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "${formatCurrencyAmount(item.savedMinor, item.currency, balancesHidden)} saved of ${formatCurrencyAmount(item.targetMinor, item.currency, balancesHidden)}",
            color = colors.textSecondary,
            fontSize = 14.sp,
        )
        PaymentHistory(payments, item.currency, balancesHidden)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                item.targetDate?.let { "Target ${formatEpochDate(it)}" } ?: if (reached) "Goal reached" else "No target date",
                color = colors.textSecondary,
                fontSize = 12.sp,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onContribute, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("Update", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                if (payments.isEmpty()) {
                    IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete savings goal", tint = colors.textSecondary, modifier = Modifier.size(19.dp))
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun AddSavingsGoalDialog(
    existing: SavingsGoalUiItem? = null,
    onDismiss: () -> Unit,
    onConfirm: (name: String, currency: String, targetMinor: Long, targetDate: Long?, initialSavedMinor: Long) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var currency by rememberSaveable(existing?.id) { mutableStateOf(existing?.currency ?: MoreSupportedCurrencies.first()) }
    var targetText by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.let { formatAmount(it.targetMinor, it.currency) }.orEmpty())
    }
    var savedText by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.let { formatAmount(it.savedMinor, it.currency) }.orEmpty())
    }
    var hasTargetDate by rememberSaveable(existing?.id) { mutableStateOf(existing?.targetDate != null) }
    var targetDate by remember(existing?.id) {
        mutableStateOf(existing?.targetDate?.let { epochMillisToLocalDate(it) } ?: LocalDate.now().plusMonths(6))
    }
    val trimmedName = name.trim()
    val targetMinor = remember(targetText, currency) { parseLocalizedMinor(targetText, currency) }
    val savedMinor = remember(savedText, currency) {
        if (savedText.isBlank()) 0L else parseLocalizedMinor(savedText, currency)
    }
    val canSave = trimmedName.isNotEmpty() && targetMinor != null && targetMinor > 0L && savedMinor != null && savedMinor >= 0L

    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberExpandedSheetState(),
        containerColor = colors.background,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("Cancel", color = colors.textSecondary) }
                Text(
                    if (existing != null) "Edit savings goal" else "New savings goal",
                    color = colors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
                Button(
                    onClick = {
                        targetMinor?.let { target ->
                            onConfirm(
                                trimmedName,
                                currency,
                                target,
                                if (hasTargetDate) localDateToEpochMillis(targetDate) else null,
                                savedMinor ?: 0L,
                            )
                        }
                    },
                    enabled = canSave,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = Color.White),
                ) { Text("Save", fontWeight = FontWeight.SemiBold) }
            }
            Text("Goal", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
            LedgerCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Goal name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (existing == null) {
                        MoreCurrencyChipRow(selected = currency, onSelect = { currency = it; targetText = ""; savedText = "" })
                    }
                    OutlinedTextField(
                        value = targetText,
                        onValueChange = { targetText = it },
                        label = { Text("Target amount ($currency)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (existing == null) {
                        OutlinedTextField(
                            value = savedText,
                            onValueChange = { savedText = it },
                            label = { Text("Saved so far ($currency, optional)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Set a target date", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Switch(checked = hasTargetDate, onCheckedChange = { hasTargetDate = it })
                    }
                    if (hasTargetDate) {
                        LedgerDatePickerRow("Target date", targetDate, { targetDate = it })
                    }
                }
            }
            Text(
                "Changing currency clears both amounts. Progress is tracked manually and does not change account balances.",
                color = colors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun ContributeSavingsGoalDialog(
    goal: SavingsGoalUiItem,
    accounts: List<LedgerAccount>,
    onDismiss: () -> Unit,
    onConfirm: (Long, String?) -> Unit,
) {
    var accountId by rememberSaveable { mutableStateOf<String?>(null) }
    var withdraw by rememberSaveable { mutableStateOf(false) }
    var amountText by rememberSaveable { mutableStateOf("") }
    val amountMinor = remember(amountText, goal.currency) { parseLocalizedMinor(amountText, goal.currency) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update savings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${goal.name} (${goal.currency})", fontSize = 13.sp, color = LocalLedgerColors.current.textSecondary)
                FilterChip(withdraw, { withdraw = !withdraw }, { Text("Withdraw from goal") })
                PaymentAccounts(accounts, accountId, { accountId = it }, optional = true)
                if (accountId != null) Text(if (withdraw) "Credits this account" else "Debits this account")
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount (${goal.currency})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { amountMinor?.let { onConfirm(if (withdraw) -it else it, accountId) } },
                enabled = amountMinor != null && amountMinor > 0L && (!withdraw || amountMinor <= goal.savedMinor),
            ) {
                Text(if (withdraw) "Withdraw" else "Contribute")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun ScheduledScreen(
    items: List<ScheduledUiItem>,
    accounts: List<LedgerAccount>,
    balancesHidden: Boolean,
    onAdd: (LedgerScheduleEntity) -> Unit,
    onToggleEnabled: (ScheduledUiItem) -> Unit,
    onRunNow: (ScheduledUiItem) -> Unit,
    onDelete: (ScheduledUiItem) -> Unit,
) {
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        MoreFeatureHeaderRow(
            title = "Scheduled & subscriptions",
            subtitle = "Recurring bills, income, and planned entries",
            actionLabel = "Add",
            onAction = { editId = null; showAddDialog = true },
        )
        ReminderSettings()
        if (items.isEmpty()) {
            MoreFeatureEmptyCard(
                title = "No scheduled items yet",
                body = "Add recurring subscriptions, bills, or salary entries and run them anytime.",
            )
        } else {
            for (item in items) {
                ScheduledItemCard(
                    item = item,
                    balancesHidden = balancesHidden,
                    onToggleEnabled = { onToggleEnabled(item) },
                    onRunNow = { onRunNow(item) },
                    onEdit = { editId = item.id; showAddDialog = true },
                    onDelete = { onDelete(item) },
                )
            }
        }
    }

    if (showAddDialog) {
        AddScheduledDialog(
            item = items.firstOrNull { it.id == editId },
            accounts = accounts,
            onDismiss = { showAddDialog = false },
            onConfirm = { item ->
                onAdd(item)
                showAddDialog = false
            },
        )
    }
}

@Composable
private fun ScheduledItemCard(
    item: ScheduledUiItem,
    balancesHidden: Boolean,
    onToggleEnabled: () -> Unit,
    onRunNow: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    val title = item.note.trim().ifEmpty { if (item.isExpense) "Scheduled expense" else "Scheduled income" }
    val tint = if (item.isExpense) colors.expense else colors.income
    val amountText = formatSignedAmount(item.amountMinor, item.currency, item.isExpense, balancesHidden)
    val meta = "${item.accountName} · ${formatFrequencyLabel(item.frequency)} · Next: ${item.nextDateText}"

    LedgerCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    color = if (item.isEnabled) colors.textPrimary else colors.textSecondary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(meta, color = colors.textSecondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.size(8.dp))
            Text(amountText, color = if (item.isEnabled) tint else colors.textSecondary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(checked = item.isEnabled, onCheckedChange = { onToggleEnabled() })
                Text(
                    if (item.isEnabled) "Active" else "Paused",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    onClick = onRunNow,
                    border = BorderStroke(1.dp, colors.divider),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("Run now", color = colors.accent, fontSize = 13.sp)
                }
                TextButton(onClick = onEdit) { Text("Edit") }
            IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete scheduled item", tint = colors.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun AddScheduledDialog(
    item: ScheduledUiItem?,
    accounts: List<LedgerAccount>,
    onDismiss: () -> Unit,
    onConfirm: (LedgerScheduleEntity) -> Unit,
) {
    val selectableAccounts = remember(accounts) { accounts.filter { !it.isArchived }.ifEmpty { accounts } }
    var selectedAccountId by rememberSaveable { mutableStateOf(item?.accountId ?: selectableAccounts.firstOrNull()?.id.orEmpty()) }
    var isExpense by rememberSaveable { mutableStateOf(item?.isExpense ?: true) }
    var frequency by rememberSaveable { mutableStateOf(item?.frequency ?: RecurrenceFrequency.MONTHLY.name) }
    var date by remember {
        mutableStateOf(
            item?.nextDateText?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now().plusMonths(1),
        )
    }
    var lastDayOfMonth by rememberSaveable { mutableStateOf(false) }
    var amountText by rememberSaveable { mutableStateOf(item?.let { formatRawMinorInput(it.amountMinor, it.currency) }.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(item?.note.orEmpty()) }

    val selectedAccount = selectableAccounts.firstOrNull { it.id == selectedAccountId }
    val currency = selectedAccount?.currency ?: MoreSupportedCurrencies.first()
    val parsedAmount = remember(amountText, currency) { parseLocalizedMinor(amountText, currency) }
    val canSave = selectedAccount != null && parsedAmount != null && parsedAmount > 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (item != null) "Edit scheduled" else "New scheduled item") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AccountChipSelector(
                    accounts = selectableAccounts,
                    selectedAccountId = selectedAccountId,
                    emptyMessage = "Add an account first before creating a scheduled item.",
                    onSelect = { selectedAccountId = it },
                )
                TransactionTypeChipRow(isExpense = isExpense, onSelect = { isExpense = it })
                FrequencyChipSelector(selected = frequency, onSelect = { frequency = it })
                LedgerDatePickerRow(
                    label = "Next date",
                    date = date,
                    onDateSelected = { date = it },
                )
                if (frequency == RecurrenceFrequency.MONTHLY.name) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Last day of each month", fontSize = 13.sp)
                        Switch(checked = lastDayOfMonth, onCheckedChange = { lastDayOfMonth = it })
                    }
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount ($currency)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (selectedAccount != null && parsedAmount != null) {
                        onConfirm(LedgerScheduleEntity(
                            item?.id ?: UUID.randomUUID().toString(),
                            selectedAccount.id, parsedAmount, isExpense, note.trim(), frequency,
                            date.year, date.monthValue, date.dayOfMonth, item?.isEnabled ?: true,
                            monthlyDay = date.dayOfMonth,
                            monthlyRule = if (lastDayOfMonth) "lastDayOfMonth" else "dayOfMonth",
                        ))
                    }
                },
                enabled = canSave,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun TemplatesScreen(
    items: List<TemplateUiItem>,
    accounts: List<LedgerAccount>,
    categories: List<LedgerCategoryEntity> = emptyList(),
    balancesHidden: Boolean,
    onAdd: (LedgerTemplateEntity) -> Unit,
    onUse: (TemplateUiItem) -> Unit,
    onDelete: (TemplateUiItem) -> Unit,
) {
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<TemplateUiItem?>(null) }
    var useTarget by remember { mutableStateOf<TemplateUiItem?>(null) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        MoreFeatureHeaderRow(
            title = "Templates",
            subtitle = "Reuse repeat expenses, income, and transfers",
            actionLabel = "Add",
            onAction = { editId = null; showAddDialog = true },
        )
        if (items.isEmpty()) {
            MoreFeatureEmptyCard(
                title = "No templates yet",
                body = "Save frequent expenses or income as templates to record them in one tap.",
            )
        } else {
            for (template in items) {
                TemplateItemCard(
                    item = template,
                    balancesHidden = balancesHidden,
                    onUse = { if (template.movementsJson == null) onUse(template) else useTarget = template },
                    onEdit = { editId = template.id; showAddDialog = true },
                    onDelete = { deleteTarget = template },
                )
            }
        }
    }

    useTarget?.let { target ->
        AddTemplateDialog(target, accounts, categories, { useTarget = null }, recording = true) { draft ->
            onUse(target.copy(accountId = draft.accountId, isExpense = draft.isExpense, amountMinor = draft.amountMinor,
                categoryId = draft.categoryId, note = draft.note, movementsJson = draft.movementsJson))
            useTarget = null
        }
    }
    if (showAddDialog) {
        AddTemplateDialog(
            item = items.firstOrNull { it.id == editId },
            accounts = accounts,
            categories = categories,
            onDismiss = { showAddDialog = false },
            onConfirm = { item ->
                onAdd(item)
                showAddDialog = false
            },
        )
    }
    deleteTarget?.let { target ->
        LedgerConfirmDialog(
            title = "Delete ${target.name}?",
            body = "This template will be removed.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = { onDelete(target); deleteTarget = null },
            onDismiss = { deleteTarget = null },
        )
    }
}

@Composable
private fun TemplateItemCard(
    item: TemplateUiItem,
    balancesHidden: Boolean,
    onUse: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    val amountText = formatSignedAmount(item.amountMinor, item.currency, item.isExpense, balancesHidden)
    val meta = buildList {
        add(item.movementsJson.draftLabel(item.isExpense))
        if (!item.categoryPath.isNullOrBlank()) add(item.categoryPath)
        else add(item.accountName)
    }.joinToString(" · ")

    LedgerCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    item.name,
                    color = colors.textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TabularAmountText(amountText, colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(meta, color = colors.textSecondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(
                LedgerIcons.Tag,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.padding(top = 4.dp).size(18.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onEdit,
                shape = androidx.compose.foundation.shape.CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.surfaceElevated,
                    contentColor = colors.textPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
            ) {
                Text("Edit", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Button(
                onClick = onUse,
                shape = androidx.compose.foundation.shape.CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = Color.White,
                ),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            ) {
                Text("Use", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete template", tint = colors.textSecondary, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun AddTemplateDialog(
    item: TemplateUiItem?,
    accounts: List<LedgerAccount>,
    categories: List<LedgerCategoryEntity>,
    onDismiss: () -> Unit,
    recording: Boolean = false,
    onConfirm: (LedgerTemplateEntity) -> Unit,
) {
    val selectableAccounts = remember(accounts) { accounts.filter { !it.isArchived }.ifEmpty { accounts } }
    var name by rememberSaveable(item?.id) { mutableStateOf(item?.name.orEmpty()) }
    var selectedAccountId by rememberSaveable(item?.id) { mutableStateOf(item?.accountId ?: selectableAccounts.firstOrNull()?.id.orEmpty()) }
    var isExpense by rememberSaveable(item?.id) { mutableStateOf(item?.isExpense ?: true) }
    var categoryId by rememberSaveable(item?.id) { mutableStateOf(item?.categoryId) }
    var amountText by rememberSaveable(item?.id) { mutableStateOf(item?.let { formatRawMinorInput(it.amountMinor, it.currency) }.orEmpty()) }
    var note by rememberSaveable(item?.id) { mutableStateOf(item?.note.orEmpty()) }

    val trimmedName = name.trim()
    val selectedAccount = selectableAccounts.firstOrNull { it.id == selectedAccountId }
    val currency = selectedAccount?.currency ?: MoreSupportedCurrencies.first()
    val parsedAmount = remember(amountText, currency) { parseLocalizedMinor(amountText, currency) }
    var extra by remember(item?.id) { mutableStateOf<List<DraftMovement>?>(null) }
    val canSave = trimmedName.isNotEmpty() && selectedAccount != null && parsedAmount != null && parsedAmount > 0L && extra != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (recording) "Record transaction" else if (item != null) "Edit template" else "New template") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!recording) OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Template name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                AccountChipSelector(
                    accounts = selectableAccounts,
                    selectedAccountId = selectedAccountId,
                    emptyMessage = "Add an account first before creating a template.",
                    onSelect = { selectedAccountId = it },
                )
                TransactionTypeChipRow(isExpense = isExpense, onSelect = { isExpense = it })
                val payments = DraftMovementFields(item?.movementsJson, selectableAccounts, selectedAccount, parsedAmount, isExpense, categories)
                androidx.compose.runtime.SideEffect { extra = payments }
                if (isExpense) {
                    CategoryBreadcrumbPickerField(
                        label = "Category",
                        categories = categories,
                        selectedCategoryId = categoryId,
                        allowNone = true,
                        onSelect = { categoryId = it },
                    )
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount ($currency)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (selectedAccount != null && parsedAmount != null) {
                        onConfirm(LedgerTemplateEntity(
                            item?.id ?: UUID.randomUUID().toString(), trimmedName,
                            selectedAccount.id, parsedAmount, isExpense, note.trim(),
                            if (isExpense) categoryId else null,
                            extra?.encodeMovements(),
                        ))
                    }
                },
                enabled = canSave,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun MoreFeatureHeaderRow(
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = colors.textSecondary, fontSize = 12.sp)
        }
        Button(
            onClick = onAction,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = Color.White),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(4.dp))
            Text(actionLabel, fontSize = 13.sp)
        }
    }
}

@Composable
private fun MoreFeatureEmptyCard(title: String, body: String) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Text(title, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(body, color = colors.textSecondary, fontSize = 13.sp)
    }
}

@Composable
private fun MoreCurrencyChipRow(selected: String, onSelect: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (code in MoreSupportedCurrencies) {
            FilterChip(selected = selected == code, onClick = { onSelect(code) }, label = { Text(code) })
        }
    }
}

@Composable
private fun TransactionTypeChipRow(isExpense: Boolean, onSelect: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = isExpense, onClick = { onSelect(true) }, label = { Text("Expense") })
        FilterChip(selected = !isExpense, onClick = { onSelect(false) }, label = { Text("Income") })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccountChipSelector(
    accounts: List<LedgerAccount>,
    selectedAccountId: String,
    emptyMessage: String,
    onSelect: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    if (accounts.isEmpty()) {
        Text(emptyMessage, fontSize = 13.sp, color = colors.textSecondary)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Account", fontSize = 12.sp, color = colors.textSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (account in accounts) {
                FilterChip(
                    selected = selectedAccountId == account.id,
                    onClick = { onSelect(account.id) },
                    label = { Text("${account.name} (${account.currency})") },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FrequencyChipSelector(selected: String, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Frequency", fontSize = 12.sp, color = LocalLedgerColors.current.textSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (freq in RecurrenceFrequency.entries) {
                FilterChip(
                    selected = selected.equals(freq.name, ignoreCase = true),
                    onClick = { onSelect(freq.name) },
                    label = { Text(formatFrequencyLabel(freq.name)) },
                )
            }
        }
    }
}

@Composable
private fun MoreMetricColumn(
    label: String,
    value: String,
    valueColor: Color,
    alignment: Alignment.Horizontal = Alignment.Start,
) {
    Column(horizontalAlignment = alignment) {
        Text(label, color = LocalLedgerColors.current.textSecondary, fontSize = 11.sp)
        Text(value, color = valueColor, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun formatSignedAmount(
    amountMinor: Long,
    currency: String,
    isExpense: Boolean,
    balancesHidden: Boolean,
): String {
    if (balancesHidden) return "••••"
    val prefix = if (isExpense) "−" else "+"
    return prefix + formatCurrencyAmount(amountMinor, currency, masked = false)
}

private fun formatFrequencyLabel(frequency: String): String = when (frequency.uppercase()) {
    RecurrenceFrequency.ONCE.name -> "Once"
    RecurrenceFrequency.DAILY.name -> "Daily"
    RecurrenceFrequency.WEEKLY.name -> "Weekly"
    RecurrenceFrequency.MONTHLY.name -> "Monthly"
    RecurrenceFrequency.YEARLY.name -> "Yearly"
    else -> frequency
}
