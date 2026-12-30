package com.josephlteif.pocketledger

import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import java.io.ByteArrayOutputStream
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.ui.platform.LocalContext
import com.josephlteif.pocketledger.shared.CategoryNode
import com.josephlteif.pocketledger.shared.ExchangeRateSpec
import com.josephlteif.pocketledger.shared.LedgerCategories
import com.josephlteif.pocketledger.shared.LedgerConversion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class MetricsPeriod(val label: String) {
    MONTH("Month"),
    YEAR("Year"),
    ALL_TIME("All"),
}

private enum class MetricsBreakdown(val label: String) {
    CATEGORY("By category"),
    ACCOUNT("By account"),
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
    exchangeRates: List<LedgerExchangeRateEntity> = emptyList(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var period by rememberSaveable { mutableStateOf(MetricsPeriod.MONTH) }
    var selectedMonthStr by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    var selectedYear by rememberSaveable { mutableStateOf(YearMonth.now().year) }
    var reportingCurrency by rememberSaveable { mutableStateOf("ALL") }
    var breakdown by rememberSaveable { mutableStateOf(MetricsBreakdown.CATEGORY) }
    var pdfStatus by remember { mutableStateOf("") }
    val selectedMonth = YearMonth.parse(selectedMonthStr)
    val accountsById = remember(accounts) { accounts.associateBy { it.id } }
    val preferences = context.getSharedPreferences("pocket_ledger_prefs", android.content.Context.MODE_PRIVATE)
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
    val periodLabel = when (period) {
        MetricsPeriod.MONTH -> selectedMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
        MetricsPeriod.YEAR -> selectedYear.toString()
        MetricsPeriod.ALL_TIME -> "All time"
    }
    val exportPdf = rememberLauncherForActivityResult(CreateDocument("application/pdf")) { uri ->
        if (uri != null) scope.launch {
            pdfStatus = try {
                withContext(Dispatchers.IO) {
                    val bytes = buildMetricsPdfBytes(
                        periodLabel = periodLabel,
                        reportingCurrency = reportingCurrency,
                        accounts = accounts,
                        entries = periodEntries,
                        balances = balances,
                        categories = categories,
                        exchangeRates = exchangeRates,
                    )
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                }
                "PDF report saved."
            } catch (_: Exception) {
                "Could not export PDF report."
            }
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
                    periodLabel,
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
        MetricsReportingCurrencyRow(
            selected = reportingCurrency,
            onSelect = { reportingCurrency = it },
        )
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
            reportingCurrency = reportingCurrency,
            exchangeRates = exchangeRates,
        )
        MetricsActivityMixCard(entries = periodEntries)
        MetricsBreakdownToggleRow(selected = breakdown, onSelect = { breakdown = it })
        if (breakdown == MetricsBreakdown.CATEGORY) {
            SpendingByCategoryCard(
                entries = periodEntries,
                accountsById = accountsById,
                categories = categories,
                balancesHidden = balancesHidden,
            )
        } else {
            SpendingByAccountCard(
                entries = periodEntries,
                accountsById = accountsById,
                balancesHidden = balancesHidden,
            )
        }
        AccountDistributionCard(
            accounts = accounts,
            balances = balances,
            balancesHidden = balancesHidden,
        )
        OutlinedButton(
            onClick = { exportPdf.launch("PocketLedger-Metrics.pdf") },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Export PDF report")
        }
        if (pdfStatus.isNotEmpty()) {
            Text(pdfStatus, color = LocalLedgerColors.current.textSecondary, fontSize = 12.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MetricsReportingCurrencyRow(selected: String, onSelect: (String) -> Unit) {
    val colors = LocalLedgerColors.current
    val options = listOf("ALL" to "By currency", "USD" to "USD", "EUR" to "EUR", "LBP" to "LBP")
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (code, label) ->
            SegmentedButton(
                selected = selected == code,
                onClick = { onSelect(code) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = colors.accent.copy(alpha = 0.16f),
                    activeContentColor = colors.accent,
                    activeBorderColor = colors.accent,
                ),
                label = { Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MetricsBreakdownToggleRow(selected: MetricsBreakdown, onSelect: (MetricsBreakdown) -> Unit) {
    val colors = LocalLedgerColors.current
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        MetricsBreakdown.entries.forEachIndexed { index, option ->
            SegmentedButton(
                selected = selected == option,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index, MetricsBreakdown.entries.size),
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
    reportingCurrency: String = "ALL",
    exchangeRates: List<LedgerExchangeRateEntity> = emptyList(),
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
        Text(
            if (reportingCurrency == "ALL") "Income and expenses by currency (excluding transfers)"
            else "Converted to $reportingCurrency using saved exchange rates",
            color = colors.textSecondary,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(8.dp))
        if (flows.isEmpty()) {
            Text("No income or expense activity in this period.", color = colors.textSecondary, fontSize = 13.sp)
            return@LedgerCard
        }
        if (reportingCurrency != "ALL") {
            var totalIncome = 0L
            var totalExpense = 0L
            val missing = mutableListOf<String>()
            flows.forEach { (cur, flow) ->
                if (flow == null) return@forEach
                val inc = convertForReporting(flow.incomeMinorUnits, cur, reportingCurrency, exchangeRates)
                val exp = convertForReporting(flow.expenseMinorUnits, cur, reportingCurrency, exchangeRates)
                if (inc == null || exp == null) {
                    missing.add(cur)
                } else {
                    totalIncome += inc
                    totalExpense += exp
                }
            }
            val net = totalIncome - totalExpense
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MetricsValueColumn("Income", formatCurrencyAmount(totalIncome, reportingCurrency, balancesHidden), colors.income)
                MetricsValueColumn("Expenses", formatCurrencyAmount(totalExpense, reportingCurrency, balancesHidden), colors.expense, Alignment.CenterHorizontally)
                MetricsValueColumn("Net", formatCurrencyAmount(net, reportingCurrency, balancesHidden), if (net >= 0L) colors.positive else colors.expense, Alignment.End)
            }
            if (missing.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text("Missing exchange rate for: ${missing.joinToString(", ")}", color = colors.warning, fontSize = 11.sp)
            }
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

private fun convertForReporting(
    minorUnits: Long,
    fromCurrency: String,
    toCurrency: String,
    exchangeRates: List<LedgerExchangeRateEntity>,
): Long? {
    if (fromCurrency.equals(toCurrency, true)) return minorUnits
    val mult = resolveRateMultiplier(fromCurrency, toCurrency, exchangeRates) ?: return null
    return LedgerConversion.convertMinorUnits(
        minorUnits = minorUnits,
        fromCurrency = fromCurrency,
        toCurrency = toCurrency,
        exchangeRate = ExchangeRateSpec(fromCurrency, toCurrency, mult.stripTrailingZeros().toPlainString()),
    )
}

@Composable
private fun SpendingByAccountCard(
    entries: List<LedgerEntry>,
    accountsById: Map<String, LedgerAccount>,
    balancesHidden: Boolean,
) {
    val colors = LocalLedgerColors.current
    val grouped = remember(entries, accountsById) {
        val byCurrency = linkedMapOf<String, MutableMap<String, Long>>()
        entries.filter { !it.isTransfer && it.isExpense }.forEach { entry ->
            val acc = accountsById[entry.accountId] ?: return@forEach
            if (acc.isArchived || !acc.includeInTotals) return@forEach
            val bucket = byCurrency.getOrPut(acc.currency) { linkedMapOf() }
            bucket[acc.name] = (bucket[acc.name] ?: 0L) + entry.amountMinor
        }
        byCurrency.mapValues { (_, map) ->
            map.entries.map { CategorySpendItem(it.key, it.value) }.sortedByDescending { it.totalMinor }
        }
    }
    LedgerCard {
        Text("Spending by account", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        if (grouped.isEmpty()) {
            Text("No expenses in this period.", color = colors.textSecondary, fontSize = 13.sp)
            return@LedgerCard
        }
        grouped.entries.forEachIndexed { idx, (currency, items) ->
            if (idx > 0) HorizontalDivider(color = colors.divider)
            val total = items.sumOf { it.totalMinor.toDouble() }.coerceAtLeast(1.0)
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(currency, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                for (item in items) {
                    CategorySpendBarRow(
                        label = item.name,
                        amountText = formatCurrencyAmount(item.totalMinor, currency, balancesHidden),
                        share = (item.totalMinor.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                    )
                }
            }
        }
    }
}

private fun buildMetricsPdfBytes(
    periodLabel: String,
    reportingCurrency: String,
    accounts: List<LedgerAccount>,
    entries: List<LedgerEntry>,
    balances: Map<String, Long>,
    categories: Map<String, CategoryNode>,
    exchangeRates: List<LedgerExchangeRateEntity>,
): ByteArray {
    val doc = PdfDocument()
    val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
    val page = doc.startPage(pageInfo)
    val canvas = page.canvas
    val titlePaint = Paint().apply { textSize = 18f; isFakeBoldText = true; isAntiAlias = true }
    val headingPaint = Paint().apply { textSize = 13f; isFakeBoldText = true; isAntiAlias = true }
    val bodyPaint = Paint().apply { textSize = 11f; isAntiAlias = true }
    var y = 48f
    canvas.drawText("Pocket Ledger — Metrics Report", 40f, y, titlePaint)
    y += 22f
    canvas.drawText("Period: $periodLabel  |  Currency: $reportingCurrency", 40f, y, bodyPaint)
    y += 28f

    val accountsById = accounts.associateBy { it.id }
    val movements = entries.mapNotNull { entry ->
        val acc = accountsById[entry.accountId] ?: return@mapNotNull null
        CashFlowMovement(acc.currency, entry.amountMinor, entry.isExpense, entry.isTransfer, acc.includeInTotals && !acc.isArchived)
    }
    val flows = LedgerSummary.cashFlowByCurrency(movements)
    canvas.drawText("Cash Flow", 40f, y, headingPaint)
    y += 18f
    if (flows.isEmpty()) {
        canvas.drawText("No activity in this period.", 48f, y, bodyPaint)
        y += 16f
    } else {
        flows.forEach { (cur, flow) ->
            if (flow != null && y < 780f) {
                val inc = formatCurrencyAmount(flow.incomeMinorUnits, cur)
                val exp = formatCurrencyAmount(flow.expenseMinorUnits, cur)
                val net = formatCurrencyAmount(flow.netMinorUnits, cur)
                canvas.drawText("$cur: Income $inc  |  Expenses $exp  |  Net $net", 48f, y, bodyPaint)
                y += 16f
            }
        }
    }
    y += 14f
    canvas.drawText("Account Balances", 40f, y, headingPaint)
    y += 18f
    accounts.filter { !it.isArchived }.forEach { acc ->
        if (y < 790f) {
            val bal = formatCurrencyAmount(balances[acc.id] ?: acc.openingMinor, acc.currency)
            canvas.drawText("${acc.name} (${acc.currency}): $bal", 48f, y, bodyPaint)
            y += 15f
        }
    }
    doc.finishPage(page)
    val out = ByteArrayOutputStream()
    doc.writeTo(out)
    doc.close()
    return out.toByteArray()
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
