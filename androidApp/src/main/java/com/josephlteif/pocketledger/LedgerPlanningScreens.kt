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
    val isFrozenHistory: Boolean = false,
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
    var deleteTarget by remember { mutableStateOf<CategoryUiItem?>(null) }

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
                        onDelete = { deleteTarget = item },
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
    deleteTarget?.let { target ->
        LedgerConfirmDialog(
            title = "Delete ${target.name}?",
            body = "Categories used by subcategories, transactions, or budgets cannot be deleted.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = { onDelete(target); deleteTarget = null },
            onDismiss = { deleteTarget = null },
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

@OptIn(ExperimentalLayoutApi::class)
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
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Category name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (parents.isNotEmpty()) {
                    Text("Parent category (optional)", fontSize = 12.sp, color = LocalLedgerColors.current.textSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = parentId == null, onClick = { parentId = null }, label = { Text("Top-level") })
                        parents.forEach { parent ->
                            FilterChip(selected = parentId == parent.id, onClick = { parentId = parent.id }, label = { Text(parent.path.ifBlank { parent.name }) })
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
    earliestMonth: YearMonth = YearMonth.now(),
    onMonth: (YearMonth) -> Unit,
    onAdd: (String, String, Long, Int, Boolean) -> Unit,
    onDelete: (BudgetUiItem) -> Unit,
) {
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<BudgetUiItem?>(null) }
    var deleteTarget by remember { mutableStateOf<BudgetUiItem?>(null) }
    val current = month == YearMonth.now()
    val totalsByCurrency = remember(items) {
        items.groupBy { it.currency }.mapValues { (_, list) ->
            list.sumOf { it.spentMinor } to list.sumOf { it.limitMinor }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onMonth(month.minusMonths(1)) }, enabled = month > earliestMonth) { Text("Previous") }
            Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), color = LocalLedgerColors.current.textPrimary, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { onMonth(month.plusMonths(1)) }, enabled = month < YearMonth.now()) { Text("Next") }
        }
        if (current) {
            PlanningHeaderRow("Budgets", "Monthly spending limits by category", "Add", { showAddDialog = true })
        }
        if (totalsByCurrency.isNotEmpty()) {
            LedgerCard {
                Text("Monthly summary", color = LocalLedgerColors.current.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                totalsByCurrency.entries.forEachIndexed { idx, (cur, pair) ->
                    if (idx > 0) HorizontalDivider(color = LocalLedgerColors.current.divider)
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(cur, color = LocalLedgerColors.current.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        TabularAmountText(
                            "${formatCurrencyAmount(pair.first, cur, balancesHidden)} / ${formatCurrencyAmount(pair.second, cur, balancesHidden)}",
                            if (pair.first > pair.second) LocalLedgerColors.current.expense else LocalLedgerColors.current.textPrimary,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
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
                    onDelete = { deleteTarget = budget },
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
    deleteTarget?.let { target ->
        LedgerConfirmDialog(
            title = "End budget?",
            body = "Stops ${target.categoryName} from this month onward while preserving past monthly history.",
            confirmLabel = "End budget",
            destructive = true,
            onConfirm = { onDelete(target); deleteTarget = null },
            onDismiss = { deleteTarget = null },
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
            if (!item.isFrozenHistory) {
                TextButton(onClick = onEdit) { Text("Edit limit") }
            }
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
        if (current) {
            val today = java.time.LocalDate.now()
            val elapsed = today.dayOfMonth.coerceAtLeast(1)
            val totalDays = today.lengthOfMonth()
            val projected = (item.spentMinor * totalDays) / elapsed
            val projectedOver = !overBudget && projected > item.limitMinor
            Text(
                "Projected ${formatCurrencyAmount(projected, item.currency, balancesHidden)} · ${totalDays - elapsed} days left",
                color = if (projectedOver) colors.warning else colors.textSecondary,
                fontSize = 11.sp,
            )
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
    var limitText by rememberSaveable(editing?.id) {
        mutableStateOf(editing?.monthlyLimit?.let { formatAmount(it, editing.currency).replace(",", "") }.orEmpty())
    }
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
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Roll over unused funds", Modifier.weight(1f))
                    Switch(checked = rollover, onCheckedChange = { rollover = it })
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
fun ExchangeRatesScreen(
    items: List<ExchangeRateUiItem>,
    onSave: (base: String, quote: String, rateText: String) -> Unit,
    onDelete: (ExchangeRateUiItem) -> Unit,
) {
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var editingRate by remember { mutableStateOf<ExchangeRateUiItem?>(null) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PlanningHeaderRow(
            title = "Exchange rates",
            subtitle = "Manual offline currency rates",
            actionLabel = "Add",
            onAction = { editingRate = null; showAddDialog = true },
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
                    ExchangeRateRow(
                        rate = rate,
                        onEdit = { editingRate = rate; showAddDialog = true },
                        onDelete = { onDelete(rate) },
                    )
                }
            }
        }
        ConversionPreviewCard(rates = items)
    }

    if (showAddDialog) {
        AddExchangeRateDialog(
            initial = editingRate,
            onDismiss = { showAddDialog = false; editingRate = null },
            onConfirm = { base, quote, rateText ->
                onSave(base, quote, rateText)
                showAddDialog = false
                editingRate = null
            },
        )
    }
}

@Composable
private fun ExchangeRateRow(rate: ExchangeRateUiItem, onEdit: () -> Unit, onDelete: () -> Unit) {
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
        TextButton(onClick = onEdit) { Text("Edit", color = colors.accent, fontSize = 12.sp) }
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
    initial: ExchangeRateUiItem? = null,
    onDismiss: () -> Unit,
    onConfirm: (base: String, quote: String, rateText: String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var base by rememberSaveable(initial?.id) { mutableStateOf(initial?.baseCurrency ?: "USD") }
    var quote by rememberSaveable(initial?.id) { mutableStateOf(initial?.quoteCurrency ?: "LBP") }
    var rateText by rememberSaveable(initial?.id) { mutableStateOf(initial?.rateText.orEmpty()) }
    val trimmedRate = rateText.trim()
    val parsedDecimal = remember(trimmedRate) { runCatching { trimmedRate.toBigDecimal() }.getOrNull()?.takeIf { it.signum() > 0 } }
    val inversePreview = remember(parsedDecimal) {
        parsedDecimal?.let {
            runCatching { java.math.BigDecimal.ONE.divide(it, 6, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() }.getOrNull()
        }
    }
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
        title = { Text(if (initial != null) "Edit exchange rate" else "Save exchange rate") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Base currency", fontSize = 12.sp, color = colors.textSecondary)
                CurrencyChipRow(selected = base, onSelect = { next ->
                    base = next
                    if (quote == next) quote = SupportedCurrencies.first { it != next }
                })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Quote currency", fontSize = 12.sp, color = colors.textSecondary)
                    TextButton(onClick = {
                        val oldBase = base
                        base = quote
                        quote = oldBase
                        if (inversePreview != null) rateText = inversePreview
                    }) {
                        Text("Swap currencies", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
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
                if (validRate && inversePreview != null) {
                    Text("1 $base = $trimmedRate $quote", color = colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text("1 $quote = $inversePreview $base", color = colors.textSecondary, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(base, quote, trimmedRate) }, enabled = validRate) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun PlanningHeaderRow(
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
internal fun MetricColumn(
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
