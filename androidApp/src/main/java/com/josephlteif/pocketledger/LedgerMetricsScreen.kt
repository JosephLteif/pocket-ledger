package com.josephlteif.pocketledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.ui.platform.LocalContext
import com.josephlteif.pocketledger.shared.CategoryNode
import com.josephlteif.pocketledger.shared.LedgerCategories
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.josephlteif.pocketledger.shared.CashFlowMovement
import com.josephlteif.pocketledger.shared.LedgerSummary
import com.josephlteif.pocketledger.shared.LedgerTotals
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class MetricsPeriod(val label: String) {
    MONTH("Month"),
    YEAR("Year"),
    ALL_TIME("All"),
}

private data class CategorySpendItem(
    val name: String,
    val totalMinor: Long,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetricsScreen(
    accounts: List<LedgerAccount>,
    entries: List<LedgerEntry>,
    balances: Map<String, Long>,
    categories: Map<String, CategoryNode>,
    balancesHidden: Boolean,
) {
    var period by rememberSaveable { mutableStateOf(MetricsPeriod.MONTH) }
    var selectedMonthStr by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    var selectedYear by rememberSaveable { mutableStateOf(YearMonth.now().year) }
    val selectedMonth = YearMonth.parse(selectedMonthStr)
    val accountsById = remember(accounts) { accounts.associateBy { it.id } }
    val preferences = LocalContext.current.getSharedPreferences("pocket_ledger_prefs", android.content.Context.MODE_PRIVATE)
    var adjustments by remember { mutableStateOf(preferences.getBoolean("metrics_adjustments", false)) }
    val periodEntries = remember(entries, categories, period, selectedMonth, selectedYear, adjustments) {
        val zone = ZoneId.systemDefault()
        val (start, end) = when (period) {
            MetricsPeriod.MONTH -> {
                val s = selectedMonth.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val e = selectedMonth.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
                s to e
            }
            MetricsPeriod.YEAR -> {
                val s = YearMonth.of(selectedYear, 1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
                val e = YearMonth.of(selectedYear + 1, 1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
                s to e
            }
            MetricsPeriod.ALL_TIME -> Long.MIN_VALUE to Long.MAX_VALUE
        }
        entries.filter {
            (period == MetricsPeriod.ALL_TIME || it.createdAt in start until end) &&
                LedgerCategories.isIncludedInTotals(it.categoryId, categories, adjustments)
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        MetricsPeriodRow(selected = period, onSelect = { period = it })
        if (period != MetricsPeriod.ALL_TIME) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    if (period == MetricsPeriod.MONTH) selectedMonthStr = selectedMonth.minusMonths(1).toString()
                    else selectedYear -= 1
                }) { Text("Previous") }
                Text(
                    if (period == MetricsPeriod.MONTH) selectedMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy")) else selectedYear.toString(),
                    color = LocalLedgerColors.current.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                val canForward = if (period == MetricsPeriod.MONTH) selectedMonth < YearMonth.now() else selectedYear < YearMonth.now().year
                TextButton(enabled = canForward, onClick = {
                    if (period == MetricsPeriod.MONTH) selectedMonthStr = selectedMonth.plusMonths(1).toString()
                    else selectedYear += 1
                }) { Text("Next") }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Include balance adjustments", Modifier.weight(1f), color = LocalLedgerColors.current.textPrimary)
            Switch(checked = adjustments, onCheckedChange = {
                adjustments = it
                preferences.edit().putBoolean("metrics_adjustments", it).apply()
            })
        }
        MetricsCashFlowCard(
            entries = periodEntries,
            accountsById = accountsById,
            balancesHidden = balancesHidden,
        )
        MetricsActivityMixCard(entries = periodEntries)
        SpendingByCategoryCard(
            entries = periodEntries,
            accountsById = accountsById,
            categories = categories,
            balancesHidden = balancesHidden,
        )
        AccountDistributionCard(
            accounts = accounts,
            balances = balances,
            balancesHidden = balancesHidden,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MetricsPeriodRow(
    selected: MetricsPeriod,
    onSelect: (MetricsPeriod) -> Unit,
) {
    val colors = LocalLedgerColors.current
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        MetricsPeriod.entries.forEachIndexed { index, option ->
            SegmentedButton(
                selected = selected == option,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index, MetricsPeriod.entries.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = colors.accent.copy(alpha = 0.16f),
                    activeContentColor = colors.accent,
                    activeBorderColor = colors.accent,
                ),
                label = { Text(option.label, fontSize = 13.sp, fontWeight = FontWeight.Medium) },
            )
        }
    }
}

@Composable
private fun MetricsActivityMixCard(entries: List<LedgerEntry>) {
    val colors = LocalLedgerColors.current
    val expenses = remember(entries) { entries.count { !it.isTransfer && it.isExpense } }
    val income = remember(entries) { entries.count { !it.isTransfer && !it.isExpense } }
    val transfers = remember(entries) { entries.filter { it.isTransfer }.map { it.transactionId ?: it.id }.distinct().size }
    LedgerCard {
        Text("Activity mix", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MetricsValueColumn("Expenses", expenses.toString(), colors.expense)
            MetricsValueColumn("Income", income.toString(), colors.income, Alignment.CenterHorizontally)
            MetricsValueColumn("Transfers", transfers.toString(), colors.accent, Alignment.End)
        }
    }
}

@Composable
private fun MetricsCashFlowCard(
    entries: List<LedgerEntry>,
    accountsById: Map<String, LedgerAccount>,
    balancesHidden: Boolean,
) {
    val colors = LocalLedgerColors.current
    val flows = remember(entries, accountsById) {
        val movements = entries.mapNotNull { entry ->
            val account = accountsById[entry.accountId] ?: return@mapNotNull null
            CashFlowMovement(
                currency = account.currency,
                minorUnits = entry.amountMinor,
                isOutflow = entry.isExpense,
                isTransfer = entry.isTransfer,
                includeInTotals = account.includeInTotals && !account.isArchived,
            )
        }
        LedgerSummary.cashFlowByCurrency(movements)
    }

    LedgerCard {
        Text("Cash flow", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text("Income and expenses by currency (excluding transfers)", color = colors.textSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        if (flows.isEmpty()) {
            Text("No income or expense activity in this period.", color = colors.textSecondary, fontSize = 13.sp)
            return@LedgerCard
        }
        flows.entries.forEachIndexed { index, (currency, flow) ->
            if (index > 0) HorizontalDivider(color = colors.divider)
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(currency, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                if (flow == null) {
                    Text("Unavailable", color = colors.textSecondary, fontSize = 14.sp)
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        MetricsValueColumn("Income", formatCurrencyAmount(flow.incomeMinorUnits, currency, balancesHidden), colors.income)
                        MetricsValueColumn("Expenses", formatCurrencyAmount(flow.expenseMinorUnits, currency, balancesHidden), colors.expense, Alignment.CenterHorizontally)
                        val netColor = if (flow.netMinorUnits >= 0L) colors.positive else colors.expense
                        MetricsValueColumn("Net", formatCurrencyAmount(flow.netMinorUnits, currency, balancesHidden), netColor, Alignment.End)
                    }
                }
            }
        }
    }
}

@Composable
private fun SpendingByCategoryCard(
    entries: List<LedgerEntry>,
    accountsById: Map<String, LedgerAccount>,
    categories: Map<String, CategoryNode>,
    balancesHidden: Boolean,
) {
    val colors = LocalLedgerColors.current
    val grouped = remember(entries, accountsById, categories) {
        computeCategorySpending(entries, accountsById, categories)
    }

    LedgerCard {
        Text("Spending by category", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        if (grouped == null) {
            Text("Category spending exceeds the supported range.", color = colors.expense)
            return@LedgerCard
        }
        if (grouped.isEmpty()) {
            Text("No categorized expenses in this period.", color = colors.textSecondary, fontSize = 13.sp)
            return@LedgerCard
        }
        grouped.entries.forEachIndexed { currencyIndex, (currency, items) ->
            if (currencyIndex > 0) HorizontalDivider(color = colors.divider)
            val total = items.sumOf { it.totalMinor.toDouble() }.coerceAtLeast(1.0)
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(currency, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                for (item in items) {
                    val share = (item.totalMinor.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    CategorySpendBarRow(
                        label = item.name,
                        amountText = formatCurrencyAmount(item.totalMinor, currency, balancesHidden),
                        share = share,
                    )
                }
            }
        }
    }
}

@Composable
private fun CategorySpendBarRow(
    label: String,
    amountText: String,
    share: Float,
) {
    val colors = LocalLedgerColors.current
    val percent = (share * 100f).roundToInt()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("$amountText · $percent%", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        LinearProgressIndicator(
            progress = { share },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = colors.expense,
            trackColor = colors.surfaceElevated,
        )
    }
}

@Composable
private fun AccountDistributionCard(
    accounts: List<LedgerAccount>,
    balances: Map<String, Long>,
    balancesHidden: Boolean,
) {
    val colors = LocalLedgerColors.current
    val grouped = remember(accounts) {
        accounts.filter { !it.isArchived && it.includeInTotals }.groupBy { it.currency }
    }

    LedgerCard {
        Text("Account distribution", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text("Included active accounts by currency", color = colors.textSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        if (grouped == null) {
            Text("Category spending exceeds the supported range.", color = colors.expense)
            return@LedgerCard
        }
        if (grouped.isEmpty()) {
            Text("No included active accounts.", color = colors.textSecondary, fontSize = 13.sp)
            return@LedgerCard
        }
        grouped.entries.forEachIndexed { index, (currency, currencyAccounts) ->
            if (index > 0) HorizontalDivider(color = colors.divider)
            val entriesWithBal = currencyAccounts
                .map { it to (balances[it.id] ?: it.openingMinor) }
                .sortedByDescending { abs(it.second) }
            val magnitudeTotal = entriesWithBal.sumOf { abs(it.second) }.coerceAtLeast(1L)
            val netTotal = LedgerTotals.sumMinorUnits(entriesWithBal.map { it.second })

            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(currency, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        netTotal?.let { formatCurrencyAmount(it, currency, balancesHidden) } ?: "Unavailable",
                        color = colors.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                for ((account, balance) in entriesWithBal) {
                    val share = (abs(balance).toFloat() / magnitudeTotal.toFloat()).coerceIn(0f, 1f)
                    AccountDistributionRow(
                        account = account,
                        balance = balance,
                        share = share,
                        balancesHidden = balancesHidden,
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountDistributionRow(
    account: LedgerAccount,
    balance: Long,
    share: Float,
    balancesHidden: Boolean,
) {
    val colors = LocalLedgerColors.current
    val percent = (share * 100f).roundToInt()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(account.name, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${accountTypeLabel(account.type)} · $percent%", color = colors.textSecondary, fontSize = 11.sp)
            }
            Text(
                formatCurrencyAmount(balance, account.currency, balancesHidden),
                color = if (balance < 0L) colors.expense else colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        LinearProgressIndicator(
            progress = { share },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = if (balance < 0L) colors.expense else colors.accent,
            trackColor = colors.surfaceElevated,
        )
    }
}

@Composable
private fun MetricsValueColumn(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color,
    alignment: Alignment.Horizontal = Alignment.Start,
) {
    Column(horizontalAlignment = alignment) {
        Text(label, color = LocalLedgerColors.current.textSecondary, fontSize = 11.sp)
        Text(value, color = valueColor, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun computeCategorySpending(
    entries: List<LedgerEntry>,
    accountsById: Map<String, LedgerAccount>,
    categories: Map<String, CategoryNode>,
): Map<String, List<CategorySpendItem>>? {
    val byCurrency = LinkedHashMap<String, MutableMap<String, Long>>()
    for (entry in entries) {
        if (!entry.isExpense || entry.isTransfer || entry.amountMinor <= 0L) continue
        val account = accountsById[entry.accountId] ?: continue
        if (account.isArchived || !account.includeInTotals) continue
        val categoryName = LedgerCategories.path(entry.categoryId, categories)
        val map = byCurrency.getOrPut(account.currency) { LinkedHashMap() }
        val previous = map[categoryName] ?: 0L
        if (previous > Long.MAX_VALUE - entry.amountMinor) return null
        map[categoryName] = previous + entry.amountMinor
    }
    return byCurrency.mapValues { (_, totals) ->
        totals.entries
            .map { CategorySpendItem(it.key, it.value) }
            .sortedByDescending { it.totalMinor }
    }
}

private fun currentMonthStartMillis(): Long = Calendar.getInstance().apply {
    set(Calendar.DAY_OF_MONTH, 1)
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis
