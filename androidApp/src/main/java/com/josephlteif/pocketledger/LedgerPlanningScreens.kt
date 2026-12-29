package com.josephlteif.pocketledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.josephlteif.pocketledger.shared.ExchangeRateSpec
import com.josephlteif.pocketledger.shared.LedgerConversion
import com.josephlteif.pocketledger.shared.LedgerMoney
import com.josephlteif.pocketledger.shared.LedgerLoans
import com.josephlteif.pocketledger.shared.LedgerTotals
import kotlin.math.max

private val SupportedCurrencies = listOf("USD", "LBP", "EUR")

data class CategoryUiItem(
    val id: String,
    val name: String,
    val path: String,
    val includeInTotals: Boolean,
    val isArchived: Boolean,
)

data class BudgetUiItem(
    val id: String,
    val categoryName: String,
    val currency: String,
    val limitMinor: Long,
    val spentMinor: Long,
    val categoryId: String,
    val monthlyLimit: Long?,
    val rollover: Boolean,
)

data class LoanUiItem(
    val id: String,
    val personName: String,
    val currency: String,
    val isLent: Boolean,
    val principalMinor: Long,
    val settledMinor: Long,
)

data class ExchangeRateUiItem(
    val id: String,
    val baseCurrency: String,
    val quoteCurrency: String,
    val rateText: String,
)

@Composable
fun CategoriesScreen(
    items: List<CategoryUiItem>,
    onAdd: (name: String, parentId: String?, includeInTotals: Boolean) -> Unit,
    onToggleInclude: (CategoryUiItem) -> Unit,
    onDelete: (CategoryUiItem) -> Unit,
) {
    var showAddDialog by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PlanningHeaderRow(
            title = "Categories",
            subtitle = "Organize spending and income",
            actionLabel = "Add",
            onAction = { showAddDialog = true },
        )
        if (items.isEmpty()) {
            PlanningEmptyCard(
                title = "No categories yet",
                body = "Create categories to group transactions and track budgets.",
            )
        } else {
            LedgerCard {
                items.forEachIndexed { index, item ->
                    if (index > 0) HorizontalDivider(color = LocalLedgerColors.current.divider)
                    CategoryRow(
                        item = item,
                        onToggleInclude = { onToggleInclude(item) },
                        onDelete = { onDelete(item) },
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddCategoryDialog(
            parents = items.filter { !it.isArchived },
            onDismiss = { showAddDialog = false },
            onConfirm = { name, parentId, include ->
                onAdd(name, parentId, include)
                showAddDialog = false
            },
        )
    }
}

@Composable
private fun CategoryRow(
    item: CategoryUiItem,
    onToggleInclude: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    val meta = buildList {
        if (item.path.isNotBlank() && item.path != item.name) add(item.path)
        add(if (item.includeInTotals) "Included in totals" else "Excluded")
        if (item.isArchived) add("Archived")
    }.joinToString(" · ")

    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                item.name,
                color = if (item.isArchived) colors.textSecondary else colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(meta, color = colors.textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        FilterChip(
            selected = item.includeInTotals,
            onClick = onToggleInclude,
            label = { Text(if (item.includeInTotals) "Included" else "Excluded", fontSize = 12.sp) },
            leadingIcon = if (item.includeInTotals) {
                { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
            } else null,
        )
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = "Delete category", tint = colors.textSecondary)
        }
    }
}

@Composable
private fun AddCategoryDialog(
    parents: List<CategoryUiItem>,
    onDismiss: () -> Unit,
    onConfirm: (name: String, parentId: String?, includeInTotals: Boolean) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var parentId by rememberSaveable { mutableStateOf<String?>(null) }
    var includeInTotals by rememberSaveable { mutableStateOf(true) }
    val trimmed = name.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New category") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Category name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (parents.isNotEmpty()) {
                    Text("Parent category (optional)", fontSize = 12.sp, color = LocalLedgerColors.current.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = parentId == null, onClick = { parentId = null }, label = { Text("Top-level") })
                        parents.take(3).forEach { parent ->
                            FilterChip(selected = parentId == parent.id, onClick = { parentId = parent.id }, label = { Text(parent.name) })
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Include in totals", fontSize = 14.sp)
                    Switch(checked = includeInTotals, onCheckedChange = { includeInTotals = it })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(trimmed, parentId, includeInTotals) }, enabled = trimmed.isNotEmpty()) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun BudgetsScreen(
    items: List<BudgetUiItem>,
    categories: List<CategoryUiItem>,
    balancesHidden: Boolean,
    month: YearMonth,
    onMonth: (YearMonth) -> Unit,
    onAdd: (String, String, Long, Int, Boolean) -> Unit,
    onDelete: (BudgetUiItem) -> Unit,
) {
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<BudgetUiItem?>(null) }
    val current = month == YearMonth.now()

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onMonth(month.minusMonths(1)) }, enabled = month.year > 1) { Text("Previous") }
            Text(month.format(DateTimeFormatter.ofPattern("MMM yyyy")), color = LocalLedgerColors.current.textPrimary)
            TextButton(onClick = { onMonth(month.plusMonths(1)) }, enabled = month < YearMonth.now()) { Text("Next") }
        }
        if (current) {
            PlanningHeaderRow("Budgets", "Monthly spending limits by category", "Add", { showAddDialog = true })
        }
        if (items.isEmpty()) {
            PlanningEmptyCard(
                title = "No budgets yet",
                body = "Set a spending limit on any category to monitor progress.",
            )
        } else {
            for (budget in items) {
                BudgetCard(
                    item = budget,
                    balancesHidden = balancesHidden,
                    current = current,
                    onEdit = { editing = budget },
                    onDelete = { onDelete(budget) },
                )
            }
        }
    }

    if (showAddDialog || editing != null) {
        AddBudgetDialog(
            categories = categories,
            editing = editing,
            month = month,
            onDismiss = { showAddDialog = false; editing = null },
            onConfirm = { categoryId, currency, limitMinor, rollover ->
                onAdd(categoryId, currency, limitMinor, month.monthKey(), rollover)
                editing = null
                showAddDialog = false
            },
        )
    }
}

@Composable
private fun BudgetCard(
    item: BudgetUiItem,
    balancesHidden: Boolean,
    current: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    val overBudget = item.spentMinor > item.limitMinor
    val ratio = if (item.limitMinor > 0L) (item.spentMinor.toFloat() / item.limitMinor.toFloat()) else 0f
    val progress = ratio.coerceIn(0f, 1f)
    val barColor = when {
        overBudget -> colors.expense
        ratio >= 0.85f -> colors.warning
        else -> colors.accent
    }
    val remaining = item.limitMinor - item.spentMinor

    LedgerCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.categoryName, color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.currency, color = colors.textSecondary, fontSize = 12.sp)
            }
            TextButton(onClick = onEdit) { Text("Edit limit") }
            if (current) IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete budget", tint = colors.textSecondary)
            }
        }
        if (item.monthlyLimit == null) {
            Text("Amount out of range", color = colors.expense)
            return@LedgerCard
        }
        if (item.rollover) {
            val limit = formatCurrencyAmount(item.monthlyLimit, item.currency, balancesHidden)
            val carry = formatCurrencyAmount(item.limitMinor - item.monthlyLimit, item.currency, balancesHidden)
            Text("Limit $limit · Rollover $carry", color = colors.textSecondary, fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = barColor,
            trackColor = colors.surfaceElevated,
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MetricColumn("Spent", formatCurrencyAmount(item.spentMinor, item.currency, balancesHidden), if (overBudget) colors.expense else colors.textPrimary)
            MetricColumn("Available", formatCurrencyAmount(item.limitMinor, item.currency, balancesHidden), colors.textPrimary, Alignment.CenterHorizontally)
            MetricColumn(
                label = if (overBudget) "Over" else "Remaining",
                value = formatCurrencyAmount(kotlin.math.abs(remaining), item.currency, balancesHidden),
                valueColor = if (overBudget) colors.expense else colors.positive,
                alignment = Alignment.End,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddBudgetDialog(
    categories: List<CategoryUiItem>,
    onDismiss: () -> Unit,
    editing: BudgetUiItem?,
    month: YearMonth,
    onConfirm: (String, String, Long, Boolean) -> Unit,
) {
    val activeCategories = remember(categories) { categories.filter { !it.isArchived }.ifEmpty { categories } }
    var selectedCategoryId by rememberSaveable { mutableStateOf(editing?.categoryId ?: activeCategories.firstOrNull()?.id.orEmpty()) }
    var currency by rememberSaveable { mutableStateOf(editing?.currency ?: SupportedCurrencies.first()) }
    var rollover by rememberSaveable { mutableStateOf(editing?.rollover ?: false) }
    var limitText by rememberSaveable { mutableStateOf("") }
    val parsedLimit = remember(limitText, currency) { LedgerMoney.parseMinorUnits(limitText, currency) }
    val canSave = selectedCategoryId.isNotEmpty() && parsedLimit != null && parsedLimit > 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing == null) "New budget" else "Edit limit from $month") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (editing != null) {
                    Text(editing.categoryName)
                    Text("Applies until the next limit change.", fontSize = 13.sp)
                } else if (activeCategories.isEmpty()) {
                    Text("Add a category first before creating a budget.", fontSize = 13.sp, color = LocalLedgerColors.current.textSecondary)
                } else {
                    Text("Category", fontSize = 12.sp, color = LocalLedgerColors.current.textSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (cat in activeCategories) {
                            FilterChip(
                                selected = selectedCategoryId == cat.id,
                                onClick = { selectedCategoryId = cat.id },
                                label = { Text(cat.name) },
                            )
                        }
                    }
                }
                if (editing == null) {
                    CurrencyChipRow(selected = currency, onSelect = { currency = it })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Roll over unused funds", Modifier.weight(1f))
                        Switch(checked = rollover, onCheckedChange = { rollover = it })
                    }
                }
                OutlinedTextField(
                    value = limitText,
                    onValueChange = { limitText = it },
                    label = { Text("Limit ($currency)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { parsedLimit?.let { onConfirm(selectedCategoryId, currency, it, rollover) } }, enabled = canSave) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun LoansScreen(
    items: List<LoanUiItem>,
    contacts: List<LoanContactUiItem>,
    snapshot: LedgerSnapshot,
    balancesHidden: Boolean,
    onOpenAddLoan: () -> Unit,
    onAddContact: (String) -> Unit,
    onDeleteContact: (LoanContactUiItem) -> Unit,
    onRecordPayment: (LoanUiItem, Long, String) -> Unit,
    onDelete: (LoanUiItem) -> Unit,
) {
    var paymentTarget by remember { mutableStateOf<LoanUiItem?>(null) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PlanningHeaderRow(
            title = "Loans",
            subtitle = "Track money lent and borrowed",
            actionLabel = "Add",
            onAction = onOpenAddLoan,
        )
        LoanContactsCard(contacts = contacts, onAddContact = onAddContact, onDeleteContact = onDeleteContact)
        if (items.isNotEmpty()) {
            LoansSummaryCard(items = items, balancesHidden = balancesHidden)
        }
        if (items.isEmpty()) {
            PlanningEmptyCard(
                title = "No loans recorded",
                body = "Track personal loans and record partial or full repayments.",
            )
        } else {
            for (loan in items) {
                LoanCard(
                    item = loan,
                    payments = snapshot.entries.filter { it.loanId == loan.id },
                    balancesHidden = balancesHidden,
                    onRecordPayment = { paymentTarget = loan },
                    onDelete = { onDelete(loan) },
                )
            }
        }
    }

    paymentTarget?.let { loan ->
        RecordLoanPaymentDialog(
            loan = loan,
            accounts = snapshot.accounts.filter { it.canSettle(loan.currency) },
            onDismiss = { paymentTarget = null },
            onConfirm = { amount, accountId ->
                onRecordPayment(loan, amount, accountId)
                paymentTarget = null
            },
        )
    }
}

@Composable
private fun LoansSummaryCard(items: List<LoanUiItem>, balancesHidden: Boolean) {
    val colors = LocalLedgerColors.current
    val grouped = remember(items) { items.groupBy { it.currency } }

    LedgerCard {
        Text("Outstanding summary", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        grouped.entries.forEachIndexed { index, (currency, loans) ->
            if (index > 0) HorizontalDivider(color = colors.divider)
            fun total(isLent: Boolean): Long? {
                return LedgerTotals.sumMinorUnits(loans.filter { it.isLent == isLent }.map {
                    LedgerLoans.outstandingMinorUnits(it.principalMinor, it.settledMinor) ?: return null
                })
            }
            val lent = total(true)
            val borrowed = total(false)
            if (lent == null || borrowed == null) {
                Text("$currency amount out of range", color = colors.expense)
                return@forEachIndexed
            }
            val net = lent - borrowed
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(currency, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricColumn("Lent", formatCurrencyAmount(lent, currency, balancesHidden), colors.positive)
                    MetricColumn("Borrowed", formatCurrencyAmount(borrowed, currency, balancesHidden), colors.expense, Alignment.CenterHorizontally)
                    MetricColumn("Net", formatCurrencyAmount(net, currency, balancesHidden), if (net >= 0L) colors.positive else colors.expense, Alignment.End)
                }
            }
        }
    }
}

@Composable
private fun LoanCard(
    item: LoanUiItem,
    payments: List<LedgerEntry>,
    balancesHidden: Boolean,
    onRecordPayment: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    val outstanding = max(0L, item.principalMinor - item.settledMinor)
    val progress = if (item.principalMinor > 0L) (item.settledMinor.toFloat() / item.principalMinor.toFloat()).coerceIn(0f, 1f) else 1f
    val tint = if (item.isLent) colors.positive else colors.expense

    LedgerCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.personName, color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${if (item.isLent) "Lent" else "Borrowed"} · ${item.currency}", color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            if (payments.isEmpty()) IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete loan", tint = colors.textSecondary)
            }
        }
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = tint,
            trackColor = colors.surfaceElevated,
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MetricColumn("Outstanding", formatCurrencyAmount(outstanding, item.currency, balancesHidden), tint)
            MetricColumn("Settled", formatCurrencyAmount(item.settledMinor, item.currency, balancesHidden), colors.textPrimary, Alignment.CenterHorizontally)
            MetricColumn("Principal", formatCurrencyAmount(item.principalMinor, item.currency, balancesHidden), colors.textSecondary, Alignment.End)
        }
        PaymentHistory(payments, item.currency, balancesHidden)
        if (outstanding > 0L) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onRecordPayment,
                border = BorderStroke(1.dp, colors.divider),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text("Record payment", color = colors.accent, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun AddLoanDialog(
    onDismiss: () -> Unit,
    onConfirm: (personName: String, currency: String, isLent: Boolean, principalMinor: Long) -> Unit,
) {
    var personName by rememberSaveable { mutableStateOf("") }
    var isLent by rememberSaveable { mutableStateOf(true) }
    var currency by rememberSaveable { mutableStateOf(SupportedCurrencies.first()) }
    var principalText by rememberSaveable { mutableStateOf("") }
    val principalMinor = remember(principalText, currency) { LedgerMoney.parseMinorUnits(principalText, currency) }
    val trimmedName = personName.trim()
    val canSave = trimmedName.isNotEmpty() && principalMinor != null && principalMinor > 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New loan") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = isLent, onClick = { isLent = true }, label = { Text("Lent") })
                    FilterChip(selected = !isLent, onClick = { isLent = false }, label = { Text("Borrowed") })
                }
                OutlinedTextField(
                    value = personName,
                    onValueChange = { personName = it },
                    label = { Text("Person") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                CurrencyChipRow(selected = currency, onSelect = { currency = it })
                OutlinedTextField(
                    value = principalText,
                    onValueChange = { principalText = it },
                    label = { Text("Principal ($currency)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { principalMinor?.let { onConfirm(trimmedName, currency, isLent, it) } }, enabled = canSave) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun RecordLoanPaymentDialog(
    loan: LoanUiItem,
    accounts: List<LedgerAccount>,
    onDismiss: () -> Unit,
    onConfirm: (Long, String) -> Unit,
) {
    var accountId by rememberSaveable { mutableStateOf(accounts.firstOrNull()?.id) }
    var amountText by rememberSaveable { mutableStateOf("") }
    val amountMinor = remember(amountText, loan.currency) { LedgerMoney.parseMinorUnits(amountText, loan.currency) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record payment") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${loan.personName} (${loan.currency})", fontSize = 13.sp, color = LocalLedgerColors.current.textSecondary)
                PaymentAccounts(accounts, accountId, { accountId = it }, optional = false)
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Payment amount (${loan.currency})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { amountMinor?.let { amount -> accountId?.let { onConfirm(amount, it) } } },
                enabled = accountId != null && amountMinor != null && amountMinor in 1..(loan.principalMinor - loan.settledMinor),
            ) { Text("Record") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun ExchangeRatesScreen(
    items: List<ExchangeRateUiItem>,
    onSave: (base: String, quote: String, rateText: String) -> Unit,
    onDelete: (ExchangeRateUiItem) -> Unit,
) {
    var showAddDialog by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PlanningHeaderRow(
            title = "Exchange rates",
            subtitle = "Manual offline currency rates",
            actionLabel = "Add",
            onAction = { showAddDialog = true },
        )
        if (items.isEmpty()) {
            PlanningEmptyCard(
                title = "No saved rates",
                body = "Add an exchange rate (for example USD to LBP or EUR) to preview conversions.",
            )
        } else {
            LedgerCard {
                items.forEachIndexed { index, rate ->
                    if (index > 0) HorizontalDivider(color = LocalLedgerColors.current.divider)
                    ExchangeRateRow(rate = rate, onDelete = { onDelete(rate) })
                }
            }
        }
        ConversionPreviewCard(rates = items)
    }

    if (showAddDialog) {
        AddExchangeRateDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { base, quote, rateText ->
                onSave(base, quote, rateText)
                showAddDialog = false
            },
        )
    }
}

@Composable
private fun ExchangeRateRow(rate: ExchangeRateUiItem, onDelete: () -> Unit) {
    val colors = LocalLedgerColors.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("${rate.baseCurrency} → ${rate.quoteCurrency}", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("1 ${rate.baseCurrency} = ${rate.rateText} ${rate.quoteCurrency}", color = colors.textSecondary, fontSize = 13.sp)
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = "Delete exchange rate", tint = colors.textSecondary)
        }
    }
}

@Composable
private fun ConversionPreviewCard(rates: List<ExchangeRateUiItem>) {
    val colors = LocalLedgerColors.current
    var fromCurrency by rememberSaveable { mutableStateOf("USD") }
    var toCurrency by rememberSaveable { mutableStateOf("LBP") }
    var amountText by rememberSaveable { mutableStateOf("100") }

    val matchingSpec = remember(rates, fromCurrency, toCurrency) {
        rates.firstOrNull {
            (it.baseCurrency == fromCurrency && it.quoteCurrency == toCurrency) ||
                (it.baseCurrency == toCurrency && it.quoteCurrency == fromCurrency)
        }?.let { ExchangeRateSpec(it.baseCurrency, it.quoteCurrency, it.rateText) }
    }
    val inputMinor = remember(amountText, fromCurrency) { LedgerMoney.parseMinorUnits(amountText, fromCurrency) }
    val convertedMinor = remember(inputMinor, fromCurrency, toCurrency, matchingSpec) {
        inputMinor?.let { LedgerConversion.convertMinorUnits(it, fromCurrency, toCurrency, matchingSpec) }
    }

    LedgerCard {
        Text("Conversion preview", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text("From", color = colors.textSecondary, fontSize = 12.sp)
        CurrencyChipRow(selected = fromCurrency, onSelect = { fromCurrency = it })
        Spacer(Modifier.height(6.dp))
        Text("To", color = colors.textSecondary, fontSize = 12.sp)
        CurrencyChipRow(selected = toCurrency, onSelect = { toCurrency = it })
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = amountText,
            onValueChange = { amountText = it },
            label = { Text("Amount ($fromCurrency)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        val previewText = when {
            inputMinor == null -> "Enter a valid $fromCurrency amount."
            convertedMinor == null -> "Add a saved rate for $fromCurrency / $toCurrency."
            else -> "${formatCurrencyAmount(inputMinor, fromCurrency)} = ${formatCurrencyAmount(convertedMinor, toCurrency)}"
        }
        Text(
            previewText,
            color = if (convertedMinor != null) colors.accent else colors.textSecondary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun AddExchangeRateDialog(
    onDismiss: () -> Unit,
    onConfirm: (base: String, quote: String, rateText: String) -> Unit,
) {
    var base by rememberSaveable { mutableStateOf("USD") }
    var quote by rememberSaveable { mutableStateOf("LBP") }
    var rateText by rememberSaveable { mutableStateOf("") }
    val trimmedRate = rateText.trim()
    val validRate = remember(base, quote, trimmedRate) {
        base != quote && LedgerConversion.convertMinorUnits(
            minorUnits = if (base == "LBP") 1L else 100L,
            fromCurrency = base,
            toCurrency = quote,
            exchangeRate = ExchangeRateSpec(base, quote, trimmedRate),
        ) != null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save exchange rate") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Base currency", fontSize = 12.sp, color = LocalLedgerColors.current.textSecondary)
                CurrencyChipRow(selected = base, onSelect = { next ->
                    base = next
                    if (quote == next) quote = SupportedCurrencies.first { it != next }
                })
                Text("Quote currency", fontSize = 12.sp, color = LocalLedgerColors.current.textSecondary)
                CurrencyChipRow(selected = quote, onSelect = { next ->
                    quote = next
                    if (base == next) base = SupportedCurrencies.first { it != next }
                })
                OutlinedTextField(
                    value = rateText,
                    onValueChange = { rateText = it },
                    label = { Text("1 $base in $quote") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(base, quote, trimmedRate) }, enabled = validRate) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PlanningHeaderRow(
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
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
private fun PlanningEmptyCard(title: String, body: String) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Text(title, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(body, color = colors.textSecondary, fontSize = 13.sp)
    }
}

@Composable
private fun CurrencyChipRow(selected: String, onSelect: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (code in SupportedCurrencies) {
            FilterChip(selected = selected == code, onClick = { onSelect(code) }, label = { Text(code) })
        }
    }
}

@Composable
private fun MetricColumn(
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaymentAccounts(accounts: List<LedgerAccount>, selected: String?, onSelect: (String?) -> Unit, optional: Boolean) {
    if (!optional && accounts.isEmpty()) {
        Text("Add an account in this currency first.")
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (optional) FilterChip(selected == null, { onSelect(null) }, { Text("Track only") })
        accounts.forEach { account ->
            FilterChip(selected == account.id, { onSelect(account.id) }, { Text(account.name) })
        }
    }
}

@Composable
fun PaymentHistory(items: List<LedgerEntry>, currency: String, masked: Boolean) {
    if (items.isEmpty()) return
    val dateFormat = remember { java.text.DateFormat.getDateInstance() }
    for (item in items) {
        val date = dateFormat.format(java.util.Date(item.createdAt))
        val amount = formatCurrencyAmount(if (item.isExpense) -item.amountMinor else item.amountMinor, currency, masked)
        Text("$date · ${item.note} · $amount", color = LocalLedgerColors.current.textSecondary, fontSize = 13.sp)
    }
}
