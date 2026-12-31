package com.josephlteif.pocketledger

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import com.josephlteif.pocketledger.shared.AnalyticsMovement
import com.josephlteif.pocketledger.shared.CategoryNode
import com.josephlteif.pocketledger.shared.ExchangeRateSpec
import com.josephlteif.pocketledger.shared.LedgerConversion
import com.josephlteif.pocketledger.shared.LedgerSnapshotsEngine
import com.josephlteif.pocketledger.shared.MetricsSnapshotResult
import com.josephlteif.pocketledger.shared.SnapshotAccount
import com.josephlteif.pocketledger.shared.SnapshotTransaction
import java.io.ByteArrayOutputStream

internal data class LedgerMetricsSnapshots(
    val byCurrency: Map<String, MetricsSnapshotResult>,
    val activity: MetricsSnapshotResult,
)

internal data class MetricsPdfSummary(
    val currency: String,
    val incomeMinorUnits: Long,
    val expensesMinorUnits: Long,
)

internal data class MetricsPdfBreakdown(
    val currency: String,
    val key: String,
    val title: String,
    val amountMinorUnits: Long,
    val count: Long,
)

internal data class LedgerMetricsPdfReport(
    val periodLabel: String,
    val reportingCurrency: String,
    val summaries: List<MetricsPdfSummary>,
    val topCategories: List<MetricsPdfBreakdown>,
    val accounts: List<MetricsPdfBreakdown>,
    val missingCurrencies: List<String>,
)

internal fun ledgerMetricsSnapshotTransactions(
    entries: List<LedgerEntry>,
    accounts: List<LedgerAccount>,
): List<SnapshotTransaction> {
    val accountsById = accounts.associateBy { it.id }
    return entries.groupBy { it.transactionId ?: it.id }.map { (id, rows) ->
        val outflows = rows.filter { it.isExpense }.mapNotNull { it.snapshotMovement(accountsById) }
        val inflows = rows.filterNot { it.isExpense }.mapNotNull { it.snapshotMovement(accountsById) }
        val kind = if (rows.any { it.isTransfer }) "transfer" else if (outflows.isNotEmpty()) "expense" else "income"
        SnapshotTransaction(
            id = id,
            kind = kind,
            dateEpochMillis = rows.minOf { it.createdAt }.toDouble(),
            categoryId = rows.firstNotNullOfOrNull { it.categoryId },
            outflows = outflows,
            inflows = inflows,
        )
    }
}

private fun LedgerEntry.snapshotMovement(accountsById: Map<String, LedgerAccount>): AnalyticsMovement? {
    val account = accountsById[accountId] ?: return null
    return AnalyticsMovement(
        accountId = account.id,
        currency = account.currency,
        minorUnits = amountMinor,
        includeInTotals = account.includeInTotals && !account.isArchived,
        categoryId = categoryId,
    )
}

internal fun computeLedgerMetricsSnapshots(
    entries: List<LedgerEntry>,
    accounts: List<LedgerAccount>,
    categories: Map<String, CategoryNode>,
    startEpochMillis: Double,
    endEpochMillis: Double,
    balanceAdjustmentOverride: Boolean,
): LedgerMetricsSnapshots {
    val transactions = ledgerMetricsSnapshotTransactions(entries, accounts)
    val snapshotAccounts = accounts.map { SnapshotAccount(it.id, it.name) }
    val currencies = accounts.map { it.currency }.distinct().sorted().ifEmpty { listOf("USD") }
    val results = currencies.associateWith { currency ->
        LedgerSnapshotsEngine.computeMetricsSnapshot(
            transactions, snapshotAccounts, categories, startEpochMillis, endEpochMillis,
            currency, balanceAdjustmentOverride = balanceAdjustmentOverride,
        )
    }
    val activeResults = results.filterValues {
        it.incomeMinorUnits != 0L || it.expensesMinorUnits != 0L || it.spendingByCurrency.any { total -> total.amountMinorUnits != 0L }
    }
    return LedgerMetricsSnapshots(activeResults, results.values.first())
}

internal fun metricsSpendingForCurrency(snapshot: MetricsSnapshotResult, currency: String): Long =
    snapshot.spendingByCurrency.firstOrNull { it.currency == currency }?.amountMinorUnits ?: snapshot.expensesMinorUnits

internal fun buildLedgerMetricsPdfReport(
    periodLabel: String,
    reportingCurrency: String,
    snapshots: Map<String, MetricsSnapshotResult>,
    exchangeRates: List<LedgerExchangeRateEntity>,
): LedgerMetricsPdfReport {
    val missing = mutableListOf<String>()
    val summaries = buildPdfSummaries(snapshots, reportingCurrency, exchangeRates, missing)
    val categories = buildPdfBreakdown(snapshots, reportingCurrency, exchangeRates, missing, false)
    val accounts = buildPdfBreakdown(snapshots, reportingCurrency, exchangeRates, missing, true)
    return LedgerMetricsPdfReport(periodLabel, reportingCurrency, summaries, categories, accounts, missing.distinct().sorted())
}

private fun buildPdfSummaries(
    snapshots: Map<String, MetricsSnapshotResult>,
    reportingCurrency: String,
    exchangeRates: List<LedgerExchangeRateEntity>,
    missing: MutableList<String>,
): List<MetricsPdfSummary> {
    if (reportingCurrency == "ALL") return snapshots.toSortedMap().map { (currency, snapshot) ->
        MetricsPdfSummary(currency, snapshot.incomeMinorUnits, metricsSpendingForCurrency(snapshot, currency))
    }
    val converted = snapshots.mapNotNull { (currency, snapshot) ->
        val income = convertMetricsAmount(snapshot.incomeMinorUnits, currency, reportingCurrency, exchangeRates)
        val expenses = convertMetricsAmount(metricsSpendingForCurrency(snapshot, currency), currency, reportingCurrency, exchangeRates)
        if (income == null || expenses == null) { missing += currency; null } else income to expenses
    }
    return listOf(MetricsPdfSummary(reportingCurrency, converted.sumOf { it.first }, converted.sumOf { it.second }))
}

private fun buildPdfBreakdown(
    snapshots: Map<String, MetricsSnapshotResult>,
    reportingCurrency: String,
    exchangeRates: List<LedgerExchangeRateEntity>,
    missing: MutableList<String>,
    byAccount: Boolean,
): List<MetricsPdfBreakdown> {
    val rows = snapshots.flatMap { (currency, snapshot) ->
        val metrics = if (byAccount) snapshot.accountSnapshots.map { Triple(it.accountId, it.title, it.amountMinorUnits to it.count) }
        else snapshot.categorySnapshots.map { Triple(it.categoryId ?: "uncategorized", it.title, it.amountMinorUnits to it.count) }
        metrics.mapNotNull { (key, title, values) ->
            val amount = if (reportingCurrency == "ALL") values.first
            else convertMetricsAmount(values.first, currency, reportingCurrency, exchangeRates)
            if (amount == null) { missing += currency; null }
            else MetricsPdfBreakdown(if (reportingCurrency == "ALL") currency else reportingCurrency, key, title, amount, values.second)
        }
    }
    return rows.groupBy { it.currency to it.key }.values.map { sameItem ->
        val item = sameItem.first()
        item.copy(amountMinorUnits = sameItem.sumOf { it.amountMinorUnits }, count = sameItem.sumOf { it.count })
    }.groupBy { it.currency }.toSortedMap().values.flatMap { currencyRows ->
        currencyRows.sortedWith(compareByDescending<MetricsPdfBreakdown> { it.amountMinorUnits }.thenBy { it.title }).take(10)
    }
}

private fun convertMetricsAmount(
    amountMinorUnits: Long,
    fromCurrency: String,
    toCurrency: String,
    exchangeRates: List<LedgerExchangeRateEntity>,
): Long? {
    if (fromCurrency.equals(toCurrency, true)) return amountMinorUnits
    val multiplier = resolveRateMultiplier(fromCurrency, toCurrency, exchangeRates) ?: return null
    return LedgerConversion.convertMinorUnits(
        amountMinorUnits, fromCurrency, toCurrency,
        ExchangeRateSpec(fromCurrency, toCurrency, multiplier.stripTrailingZeros().toPlainString()),
    )
}

internal object LedgerMetricsPdf {
    fun render(report: LedgerMetricsPdfReport): ByteArray = MetricsPdfRenderer(report).render()
}

private class MetricsPdfRenderer(private val report: LedgerMetricsPdfReport) {
    private val document = PdfDocument()
    private val titlePaint = Paint().apply { color = Color.rgb(27, 39, 51); textSize = 22f; isFakeBoldText = true; isAntiAlias = true }
    private val headingPaint = Paint().apply { color = Color.rgb(35, 55, 73); textSize = 14f; isFakeBoldText = true; isAntiAlias = true }
    private val bodyPaint = Paint().apply { color = Color.rgb(55, 65, 75); textSize = 10f; isAntiAlias = true }
    private var page: PdfDocument.Page? = null
    private var y = 0f
    private var pageNumber = 0

    fun render(): ByteArray {
        startPage()
        drawHeader()
        drawSummary()
        drawBreakdown("Top spending categories", report.topCategories)
        drawBreakdown("Spending by account", report.accounts)
        finishPage()
        val output = ByteArrayOutputStream()
        document.writeTo(output)
        document.close()
        return output.toByteArray()
    }

    private fun drawHeader() {
        drawText("Pocket Ledger | Metrics report", titlePaint, 40f)
        drawText("Period: ${report.periodLabel}   Currency: ${report.reportingCurrency}", bodyPaint, 62f)
        y = 96f
    }

    private fun drawSummary() {
        drawSectionTitle("Income, expenses and net")
        if (report.summaries.isEmpty()) drawText("No included activity in this period.", bodyPaint)
        report.summaries.forEach { summary ->
            ensureSpace(18f)
            val income = formatCurrencyAmount(summary.incomeMinorUnits, summary.currency)
            val expenses = formatCurrencyAmount(summary.expensesMinorUnits, summary.currency)
            val net = formatCurrencyAmount(summary.incomeMinorUnits - summary.expensesMinorUnits, summary.currency)
            drawText("${summary.currency}: Income $income   Expenses $expenses   Net $net", bodyPaint)
        }
        report.missingCurrencies.takeIf { it.isNotEmpty() }?.let {
            drawText("Missing exchange rate for: ${it.joinToString(", ")}", bodyPaint)
        }
    }

    private fun drawBreakdown(title: String, rows: List<MetricsPdfBreakdown>) {
        drawSectionTitle(title)
        if (rows.isEmpty()) drawText("No included expense activity in this period.", bodyPaint)
        rows.forEach { row ->
            ensureSpace(18f)
            val currencyPrefix = if (report.reportingCurrency == "ALL") "${row.currency} | " else ""
            val amount = formatCurrencyAmount(row.amountMinorUnits, row.currency)
            drawText("$currencyPrefix${row.title}  ($amount, ${row.count} entries)", bodyPaint)
        }
    }

    private fun drawSectionTitle(title: String) {
        ensureSpace(32f)
        y += 10f
        drawText(title, headingPaint)
        y += 10f
    }

    private fun drawText(text: String, paint: Paint, baseline: Float? = null) {
        ensureSpace(16f)
        currentCanvas().drawText(text, 40f, baseline ?: y, paint)
        if (baseline == null) y += 16f
    }

    private fun ensureSpace(height: Float) {
        if (y + height <= 800f) return
        finishPage()
        startPage()
    }

    private fun startPage() {
        pageNumber += 1
        val info = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
        page = document.startPage(info)
        y = 40f
    }

    private fun finishPage() {
        page?.let(document::finishPage)
        page = null
    }

    private fun currentCanvas() = requireNotNull(page).canvas
}
