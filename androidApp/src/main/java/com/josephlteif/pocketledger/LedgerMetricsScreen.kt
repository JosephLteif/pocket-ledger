package com.josephlteif.pocketledger

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.ui.platform.LocalContext
import com.josephlteif.pocketledger.shared.CategoryNode
import com.josephlteif.pocketledger.shared.ExchangeRateSpec
import com.josephlteif.pocketledger.shared.LedgerConversion
import com.josephlteif.pocketledger.shared.MetricsSnapshotResult
import com.josephlteif.pocketledger.shared.SnapshotCount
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
import com.josephlteif.pocketledger.shared.LedgerTotals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class MetricsPeriod(val label: String) {
    MONTH("Month"),
    YEAR("Year"),
    CUSTOM("Custom"),
}

private enum class MetricsBreakdown(val label: String) {
    CATEGORY("By category"),
    ACCOUNT("By account"),
}

private data class CategorySpendItem(
    val name: String,
    val totalMinor: Long,
)

private data class MetricsFlow(
    val currency: String,
    val incomeMinorUnits: Long,
    val expensesMinorUnits: Long,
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
    hasProAccess: Boolean = true,
    onRequestPro: (ProFeature) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var period by rememberSaveable { mutableStateOf(MetricsPeriod.MONTH) }
    var selectedMonthStr by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    var selectedYear by rememberSaveable { mutableStateOf(YearMonth.now().year) }
    var customStartStr by rememberSaveable { mutableStateOf(LocalDate.now().withDayOfMonth(1).toString()) }
    var customEndStr by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var reportingCurrency by rememberSaveable { mutableStateOf("ALL") }
    var breakdown by rememberSaveable { mutableStateOf(MetricsBreakdown.CATEGORY) }
    var pdfStatus by remember { mutableStateOf("") }
    val selectedMonth = YearMonth.parse(selectedMonthStr)
    val customStart = LocalDate.parse(customStartStr)
    val customEnd = LocalDate.parse(customEndStr)
    val preferences = context.getSharedPreferences("pocket_ledger_prefs", android.content.Context.MODE_PRIVATE)
    var adjustments by remember { mutableStateOf(preferences.getBoolean("metrics_adjustments", false)) }
    val periodBounds = remember(period, selectedMonth, selectedYear, customStart, customEnd) {
        metricsPeriodBounds(period, selectedMonth, selectedYear, customStart, customEnd)
    }
    val metrics = remember(entries, accounts, categories, periodBounds, adjustments) {
        computeLedgerMetricsSnapshots(
            entries, accounts, categories, periodBounds.first, periodBounds.second, adjustments,
        )
    }
    val dateFmt = remember { DateTimeFormatter.ofPattern("MMM d, yyyy") }
    val periodLabel = when (period) {
        MetricsPeriod.MONTH -> capitalizeDateText(selectedMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy")))
        MetricsPeriod.YEAR -> selectedYear.toString()
        MetricsPeriod.CUSTOM -> "${capitalizeDateText(customStart.format(dateFmt))} – ${capitalizeDateText(customEnd.format(dateFmt))}"
    }
    val exportPdf = rememberLauncherForActivityResult(CreateDocument("application/pdf")) { uri ->
        if (uri != null) scope.launch {
            pdfStatus = try {
                withContext(Dispatchers.IO) {
                    val report = buildLedgerMetricsPdfReport(
                        periodLabel = periodLabel,
                        reportingCurrency = reportingCurrency,
                        snapshots = metrics.byCurrency,
                        exchangeRates = exchangeRates,
                    )
                    val bytes = LedgerMetricsPdf.render(report)
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                }
                "PDF report saved."
            } catch (_: Exception) {
                "Could not export PDF report."
            }
        }
    }

    val colors = LocalLedgerColors.current
    var showRefineDialog by remember { mutableStateOf(false) }
    var showCurrencyMenu by remember { mutableStateOf(false) }
    val shortRangeFmt = remember { DateTimeFormatter.ofPattern("d MMM yyyy") }
    val rangeCaption = when (period) {
        MetricsPeriod.MONTH -> "${capitalizeDateText(selectedMonth.atDay(1).format(shortRangeFmt))} – ${capitalizeDateText(selectedMonth.atEndOfMonth().format(shortRangeFmt))}"
        MetricsPeriod.YEAR -> "1 Jan $selectedYear – 31 Dec $selectedYear"
        MetricsPeriod.CUSTOM -> "${capitalizeDateText(customStart.format(shortRangeFmt))} – ${capitalizeDateText(customEnd.format(shortRangeFmt))}"
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("See how your money moves", color = colors.textSecondary, fontSize = 14.sp)
        // Compact glass control container (matching iOS IMG_1714)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = colors.surface,
            border = BorderStroke(0.75.dp, colors.divider),
        ) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        MetricsPeriodRow(selected = period, onSelect = { next ->
                            if (next == MetricsPeriod.CUSTOM && !hasProAccess) {
                                onRequestPro(ProFeature.HISTORICAL_METRICS)
                            } else {
                                period = next
                            }
                        })
                    }
                    Box {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = colors.surfaceElevated,
                            border = BorderStroke(0.75.dp, colors.divider),
                            modifier = Modifier.clickable { showCurrencyMenu = true },
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    if (reportingCurrency == "ALL") "All" else reportingCurrency,
                                    color = colors.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                            }
                        }
                        DropdownMenu(expanded = showCurrencyMenu, onDismissRequest = { showCurrencyMenu = false }, containerColor = colors.surface) {
                            listOf("ALL" to "All currencies", "USD" to "USD", "EUR" to "EUR", "LBP" to "LBP").forEach { (code, label) ->
                                DropdownMenuItem(
                                    text = { Text(label, color = if (reportingCurrency == code) colors.accent else colors.textPrimary) },
                                    onClick = { reportingCurrency = code; showCurrencyMenu = false },
                                )
                            }
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceElevated.copy(alpha = 0.7f),
                    border = BorderStroke(0.75.dp, colors.divider),
                    modifier = Modifier.fillMaxWidth().clickable { showRefineDialog = true },
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(LedgerIcons.Sliders, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(16.dp))
                            Text("Refine", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "${if (breakdown == MetricsBreakdown.CATEGORY) "Category" else "Account"} · ${if (adjustments) "With adjustments" else "All categories"}",
                                color = colors.textSecondary,
                                fontSize = 12.sp,
                            )
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
        if (period == MetricsPeriod.CUSTOM) {
            LedgerDatePickerRow(label = "Start date", date = customStart, onDateSelected = { picked ->
                customStartStr = picked.toString()
                if (picked.isAfter(customEnd)) customEndStr = picked.toString()
            })
            LedgerDatePickerRow(label = "End date", date = customEnd, onDateSelected = { picked ->
                customEndStr = picked.toString()
                if (picked.isBefore(customStart)) customStartStr = picked.toString()
            })
        } else {
            val canForward = if (period == MetricsPeriod.MONTH) selectedMonth < YearMonth.now() else selectedYear < YearMonth.now().year
            LedgerMonthPillSwitcher(
                label = if (period == MetricsPeriod.MONTH) capitalizeDateText(selectedMonth.format(DateTimeFormatter.ofPattern("MMM yyyy"))) else selectedYear.toString(),
                canPrevious = true,
                canNext = canForward,
                onPrevious = {
                    if (period == MetricsPeriod.MONTH) {
                        val prev = selectedMonth.minusMonths(1)
                        if (!hasProAccess && !PocketLedgerTierPolicy.canViewHistoricalPeriod(prev.atDay(1), false)) {
                            onRequestPro(ProFeature.HISTORICAL_METRICS)
                        } else {
                            selectedMonthStr = prev.toString()
                        }
                    } else {
                        val prevYear = selectedYear - 1
                        if (!hasProAccess && !PocketLedgerTierPolicy.canViewHistoricalPeriod(LocalDate.of(prevYear, 1, 1), true)) {
                            onRequestPro(ProFeature.HISTORICAL_METRICS)
                        } else {
                            selectedYear = prevYear
                        }
                    }
                },
                onNext = {
                    if (period == MetricsPeriod.MONTH) selectedMonthStr = selectedMonth.plusMonths(1).toString()
                    else selectedYear += 1
                },
            )
            Text(
                rangeCaption,
                color = colors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
        MetricsCashFlowCard(
            snapshots = metrics.byCurrency,
            balancesHidden = balancesHidden,
            reportingCurrency = reportingCurrency,
            exchangeRates = exchangeRates,
        )
        if (breakdown == MetricsBreakdown.CATEGORY) {
            SpendingByCategoryCard(
                snapshots = metrics.byCurrency,
                balancesHidden = balancesHidden,
            )
        } else {
            SpendingByAccountCard(
                snapshots = metrics.byCurrency,
                balancesHidden = balancesHidden,
            )
        }
        MetricsActivityMixCard(activityCounts = metrics.activity.activityCounts)
        if (hasProAccess) {
            AccountDistributionCard(
                accounts = accounts,
                balances = balances,
                balancesHidden = balancesHidden,
            )
        } else {
            LedgerCard {
                Text("Net worth & account distribution", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Upgrade to Pocket Ledger Pro to explore your net worth distribution and export PDF reports.",
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { onRequestPro(ProFeature.NET_WORTH) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Explore Pro")
                }
            }
        }
        OutlinedButton(
            onClick = {
                if (hasProAccess) exportPdf.launch("PocketLedger-Metrics.pdf")
                else onRequestPro(ProFeature.PDF_REPORTS)
            },
            modifier = Modifier.fillMaxWidth(),
            shape = CircleShape,
        ) {
            Text(if (hasProAccess) "Export PDF" else "Export PDF (Pro)", color = colors.accent)
        }
        if (pdfStatus.isNotEmpty()) {
            Text(pdfStatus, color = colors.textSecondary, fontSize = 12.sp)
        }
    }
    if (showRefineDialog) {
        AlertDialog(
            onDismissRequest = { showRefineDialog = false },
            containerColor = colors.surface,
            title = { Text("Refine metrics", color = colors.textPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Group spending by", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    MetricsBreakdownToggleRow(selected = breakdown, onSelect = { breakdown = it })
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Include balance adjustments", Modifier.weight(1f), color = colors.textPrimary, fontSize = 14.sp)
                        Switch(checked = adjustments, onCheckedChange = {
                            adjustments = it
                            preferences.edit().putBoolean("metrics_adjustments", it).apply()
                        })
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showRefineDialog = false }) { Text("Done", color = colors.accent) } },
        )
    }
}

internal fun metricsPeriodBounds(
    period: MetricsPeriod,
    selectedMonth: YearMonth,
    selectedYear: Int,
    customStart: LocalDate = LocalDate.now().withDayOfMonth(1),
    customEnd: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): Pair<Double, Double> {
    val (start, endExclusive) = when (period) {
        MetricsPeriod.MONTH -> selectedMonth.atDay(1) to selectedMonth.plusMonths(1).atDay(1)
        MetricsPeriod.YEAR -> YearMonth.of(selectedYear, 1).atDay(1) to YearMonth.of(selectedYear + 1, 1).atDay(1)
        MetricsPeriod.CUSTOM -> {
            val s = minOf(customStart, customEnd)
            val e = maxOf(customStart, customEnd)
            s to e.plusDays(1)
        }
    }
    return start.atStartOfDay(zone).toInstant().toEpochMilli().toDouble() to
        (endExclusive.atStartOfDay(zone).toInstant().toEpochMilli() - 1L).toDouble()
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
private fun MetricsActivityMixCard(activityCounts: List<SnapshotCount>) {
    val colors = LocalLedgerColors.current
    val counts = remember(activityCounts) { activityCounts.associate { it.key to it.count } }
    LedgerCard {
        Text("Activity mix", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ActivityMixColumn("Expenses", (counts["expense"] ?: 0L).toString(), colors.accent)
            ActivityMixColumn("Income", (counts["income"] ?: 0L).toString(), colors.income)
            ActivityMixColumn("Transfers", (counts["transfer"] ?: 0L).toString(), colors.positive)
        }
    }
}

@Composable
private fun ActivityMixColumn(
    label: String,
    value: String,
    dotColor: androidx.compose.ui.graphics.Color,
) {
    val colors = LocalLedgerColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(8.dp).background(dotColor, CircleShape))
        Text(value, color = colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(label, color = colors.textSecondary, fontSize = 12.sp)
    }
}

@Composable
private fun MetricsCashFlowCard(
    snapshots: Map<String, MetricsSnapshotResult>,
    balancesHidden: Boolean,
    reportingCurrency: String = "ALL",
    exchangeRates: List<LedgerExchangeRateEntity> = emptyList(),
) {
    val colors = LocalLedgerColors.current
    val flows = remember(snapshots) {
        snapshots.map { (currency, snapshot) ->
            MetricsFlow(currency, snapshot.incomeMinorUnits, metricsSpendingForCurrency(snapshot, currency))
        }.filter { it.incomeMinorUnits != 0L || it.expensesMinorUnits != 0L }
    }
    val convertedFlows = remember(flows, reportingCurrency, exchangeRates) {
        flows.mapNotNull { flow ->
            val income = convertForReporting(flow.incomeMinorUnits, flow.currency, reportingCurrency, exchangeRates)
            val expenses = convertForReporting(flow.expensesMinorUnits, flow.currency, reportingCurrency, exchangeRates)
            if (income == null || expenses == null) null else MetricsFlow(reportingCurrency, income, expenses)
        }
    }
    val missingCurrencies = remember(flows, reportingCurrency, exchangeRates) {
        flows.filter { flow ->
            convertForReporting(flow.incomeMinorUnits, flow.currency, reportingCurrency, exchangeRates) == null ||
                convertForReporting(flow.expensesMinorUnits, flow.currency, reportingCurrency, exchangeRates) == null
        }.map { it.currency }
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
            val totalIncome = convertedFlows.sumOf { it.incomeMinorUnits }
            val totalExpense = convertedFlows.sumOf { it.expensesMinorUnits }
            val net = totalIncome - totalExpense
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                MetricsValueColumn("Income", formatCurrencyAmount(totalIncome, reportingCurrency, balancesHidden), colors.income)
                MetricsValueColumn("Expenses", formatCurrencyAmount(totalExpense, reportingCurrency, balancesHidden), colors.expense, Alignment.CenterHorizontally)
                MetricsValueColumn("Net", formatCurrencyAmount(net, reportingCurrency, balancesHidden), if (net >= 0L) colors.positive else colors.expense, Alignment.End)
            }
            if (missingCurrencies.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text("Missing exchange rate for: ${missingCurrencies.joinToString(", ")}", color = colors.warning, fontSize = 11.sp)
            }
            return@LedgerCard
        }
        flows.forEachIndexed { index, flow ->
            if (index > 0) HorizontalDivider(color = colors.divider)
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(flow.currency, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MetricsValueColumn("Income", formatCurrencyAmount(flow.incomeMinorUnits, flow.currency, balancesHidden), colors.income)
                    MetricsValueColumn("Expenses", formatCurrencyAmount(flow.expensesMinorUnits, flow.currency, balancesHidden), colors.expense, Alignment.CenterHorizontally)
                    val net = flow.incomeMinorUnits - flow.expensesMinorUnits
                    val netColor = if (net >= 0L) colors.positive else colors.expense
                    MetricsValueColumn("Net", formatCurrencyAmount(net, flow.currency, balancesHidden), netColor, Alignment.End)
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
    snapshots: Map<String, MetricsSnapshotResult>,
    balancesHidden: Boolean,
) {
    val colors = LocalLedgerColors.current
    val grouped = remember(snapshots) {
        snapshots.mapValues { (_, snapshot) ->
            snapshot.accountSnapshots.map { CategorySpendItem(it.title, it.amountMinorUnits) }
        }.filterValues { it.isNotEmpty() }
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

@Composable
private fun SpendingByCategoryCard(
    snapshots: Map<String, MetricsSnapshotResult>,
    balancesHidden: Boolean,
) {
    val colors = LocalLedgerColors.current
    val grouped = remember(snapshots) {
        snapshots.mapValues { (_, snapshot) ->
            snapshot.categorySnapshots.map { CategorySpendItem(it.title, it.amountMinorUnits) }
        }.filterValues { it.isNotEmpty() }
    }

    LedgerCard {
        Text("Spending by category", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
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
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(LedgerIcons.Tag, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(16.dp))
            Text(label, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            TabularAmountText(amountText, colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("$percent%", color = colors.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
        LinearProgressIndicator(
            progress = { share },
            modifier = Modifier.fillMaxWidth().height(4.dp),
            color = colors.accent,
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

private fun currentMonthStartMillis(): Long = Calendar.getInstance().apply {
    set(Calendar.DAY_OF_MONTH, 1)
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis
