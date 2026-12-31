package com.josephlteif.pocketledger.shared

data class SnapshotTransaction(
    val id: String,
    val kind: String,
    val dateEpochMillis: Double,
    val categoryId: String?,
    val outflows: List<AnalyticsMovement>,
    val inflows: List<AnalyticsMovement>,
    val exchangeRate: ExchangeRateSpec? = null,
    val refundCategoryId: String? = null,
) {
    fun analyticsTransaction() = AnalyticsTransaction(
        isExpense = kind == "expense",
        dateEpochMillis = dateEpochMillis,
        categoryId = categoryId,
        outflows = outflows,
        inflows = inflows,
        exchangeRate = exchangeRate,
        refundCategoryId = refundCategoryId,
    )
}

data class SnapshotAccount(val id: String, val name: String)
data class SnapshotCount(val key: String, val count: Long)
data class SnapshotCurrencyTotal(val currency: String, val amountMinorUnits: Long)
data class SnapshotCategoryMetric(val categoryId: String?, val title: String, val amountMinorUnits: Long, val count: Long)
data class SnapshotAccountMetric(val accountId: String, val title: String, val amountMinorUnits: Long, val count: Long)

data class MetricsSnapshotResult(
    val filteredTransactionIds: List<String>,
    val incomeMinorUnits: Long,
    val expensesMinorUnits: Long,
    val activityCounts: List<SnapshotCount>,
    val categorySnapshots: List<SnapshotCategoryMetric>,
    val accountSnapshots: List<SnapshotAccountMetric>,
    val spendingByCurrency: List<SnapshotCurrencyTotal>,
)

data class ScheduledProjectionChange(
    val dateEpochMillis: Double,
    val currency: String,
    val amountMinorUnits: Long,
)

data class ScheduledDateCurrencyTotal(val dateEpochMillis: Double, val currency: String, val amountMinorUnits: Long)
data class ScheduledCurrencyTotal(val currency: String, val amountMinorUnits: Long, val entryCount: Long)
data class ScheduledCurrencyShortfall(val currency: String, val dateEpochMillis: Double)

data class ScheduledProjectionResult(
    val changesByDateAndCurrency: List<ScheduledDateCurrencyTotal>,
    val totalsByCurrency: List<ScheduledCurrencyTotal>,
    val firstProjectedShortfalls: List<ScheduledCurrencyShortfall>,
)

data class BudgetSummaryMetrics(
    val spentMinorUnits: Long,
    val allowanceMinorUnits: Long,
    val projectedMinorUnits: Long,
    val remainingMinorUnits: Long,
    val ratio: Double,
    val isOverBudget: Boolean,
    val isProjectedOverBudget: Boolean,
    val isNearLimit: Boolean,
    val percentUsed: Long,
    val daysLeft: Long,
    val status: String,
)

data class SnapshotScheduleStatus(
    val nextRunEpochMillis: Double,
    val isEnabled: Boolean,
    val frequency: String,
    val hasRun: Boolean,
    val hasSkipped: Boolean,
)

data class SnapshotAttentionCounts(
    val uncategorizedExpenses: Long,
    val transfersNeedingReview: Long,
    val overdueSchedules: Long,
    val pausedOverdueSchedules: Long,
    val dueSchedules: Long,
    val overLimitBudgets: Long,
    val projectedOverLimitBudgets: Long,
    val nearLimitBudgets: Long,
)

data class BudgetTotalRow(
    val categoryId: String?,
    val path: String,
    val currency: String,
    val spentMinorUnits: Long,
    val allowanceMinorUnits: Long,
)

data class BudgetCurrencyTotal(
    val currency: String,
    val spentMinorUnits: Long,
    val allowanceMinorUnits: Long,
    val includesSubcategories: Boolean,
)

private data class AmountCount(var amount: Long = 0L, var count: Long = 0L)
private data class ProjectionKey(val dateEpochMillis: Double, val currency: String)
private data class MetricsTotals(
    val income: Long,
    val expenses: Long,
    val activity: Map<String, Long>,
    val categories: Map<String?, AmountCount>,
    val accounts: Map<String, AmountCount>,
    val spendingByCurrency: Map<String, Long>,
)

object LedgerSnapshotsEngine {
    fun computeMetricsSnapshot(
        transactions: List<SnapshotTransaction>,
        accounts: List<SnapshotAccount>,
        categoriesById: Map<String, CategoryNode>,
        startEpochMillis: Double,
        endEpochMillis: Double,
        targetCurrency: String,
        selectedCategoryId: String? = null,
        balanceAdjustmentOverride: Boolean? = null,
    ): MetricsSnapshotResult {
        val accountById = accounts.associateBy { it.id }
        val filtered = transactions.filter {
            it.dateEpochMillis >= startEpochMillis && it.dateEpochMillis <= endEpochMillis &&
                isIncludedTransaction(it, selectedCategoryId, categoriesById, balanceAdjustmentOverride)
        }
        val totals = collectMetrics(filtered, targetCurrency, selectedCategoryId, categoriesById, balanceAdjustmentOverride, accountById)
        return MetricsSnapshotResult(
            filtered.map { it.id }, totals.income, totals.expenses,
            totals.activity.map { SnapshotCount(it.key, it.value) }.sortedBy { it.key },
            categoryMetrics(totals.categories, categoriesById), accountMetrics(totals.accounts, accountById),
            totals.spendingByCurrency.map { SnapshotCurrencyTotal(it.key, it.value) }.sortedBy { it.currency },
        )
    }

    private fun collectMetrics(
        filtered: List<SnapshotTransaction>,
        targetCurrency: String,
        selectedCategoryId: String?,
        categoriesById: Map<String, CategoryNode>,
        balanceAdjustmentOverride: Boolean?,
        accountById: Map<String, SnapshotAccount>,
    ): MetricsTotals {
        val activity = linkedMapOf<String, Long>()
        val categories = linkedMapOf<String?, AmountCount>()
        val accountsTotal = linkedMapOf<String, AmountCount>()
        val spendingByCurrency = linkedMapOf<String, Long>()
        var income = 0L
        var expenses = 0L
        for (transaction in filtered) {
            activity[transaction.kind] = (activity[transaction.kind] ?: 0L) + 1L
            if (transaction.kind == "income") {
                income += LedgerAnalyticsEngine.movementTotal(transaction.inflows, targetCurrency, transaction.exchangeRate)
            }
            if (transaction.kind == "expense") expenses += addExpenseTotals(
                transaction, targetCurrency, selectedCategoryId, categoriesById,
                balanceAdjustmentOverride, accountById, categories, accountsTotal, spendingByCurrency,
            )
        }
        return MetricsTotals(income, expenses, activity, categories, accountsTotal, spendingByCurrency)
    }

    private fun addExpenseTotals(
        transaction: SnapshotTransaction,
        targetCurrency: String,
        selectedCategoryId: String?,
        categoriesById: Map<String, CategoryNode>,
        balanceAdjustmentOverride: Boolean?,
        accountById: Map<String, SnapshotAccount>,
        categoryTotals: MutableMap<String?, AmountCount>,
        accountTotals: MutableMap<String, AmountCount>,
        spendingByCurrency: MutableMap<String, Long>,
    ): Long {
        val amounts = expenseAmounts(transaction, targetCurrency, categoriesById, balanceAdjustmentOverride)
            .filter { LedgerCategories.matches(it.categoryId, selectedCategoryId, categoriesById) }
        addCategoryTotals(amounts, categoriesById, categoryTotals)
        addAccountTotals(
            transaction, targetCurrency, selectedCategoryId, categoriesById,
            balanceAdjustmentOverride, accountById, accountTotals, spendingByCurrency,
        )
        return amounts.sumOf { it.minorUnits }.coerceAtLeast(0L)
    }

    fun computeScheduledProjections(
        changes: List<ScheduledProjectionChange>,
        availableBalances: List<SnapshotCurrencyTotal>,
    ): ScheduledProjectionResult {
        val changesByDate = linkedMapOf<ProjectionKey, Long>()
        val entryCounts = linkedMapOf<String, Long>()
        for (change in changes) {
            val key = ProjectionKey(change.dateEpochMillis, change.currency)
            changesByDate[key] = (changesByDate[key] ?: 0L) + change.amountMinorUnits
            entryCounts[change.currency] = (entryCounts[change.currency] ?: 0L) + 1L
        }
        return buildProjectionResult(changesByDate, entryCounts, availableBalances.associate { it.currency to it.amountMinorUnits })
    }

    fun computeBudgetSummaryMetrics(
        spentMinorUnits: Long,
        allowanceMinorUnits: Long,
        elapsedDay: Long,
        daysInMonth: Long,
    ): BudgetSummaryMetrics {
        val denominator = maxOf(allowanceMinorUnits, 1L)
        val progress = (elapsedDay.toDouble() / maxOf(daysInMonth, 1L).toDouble()).coerceIn(0.01, 1.0)
        val projected = roundAwayFromZero(spentMinorUnits.toDouble() / progress)
        val ratio = minOf(spentMinorUnits.toDouble() / denominator.toDouble(), 1.0)
        val percent = roundAwayFromZero(spentMinorUnits.toDouble() / denominator.toDouble() * 100.0)
        val over = spentMinorUnits > allowanceMinorUnits
        val projectedOver = projected > allowanceMinorUnits
        val near = !over && !projectedOver && ratio >= 0.8
        return BudgetSummaryMetrics(
            spentMinorUnits, allowanceMinorUnits, projected, allowanceMinorUnits - spentMinorUnits,
            ratio, over, projectedOver, near, percent, maxOf(daysInMonth - elapsedDay, 0L),
            budgetStatus(over, projectedOver, near),
        )
    }

    fun computeAttentionCounts(
        transactions: List<SnapshotTransaction>,
        schedules: List<SnapshotScheduleStatus>,
        budgets: List<BudgetSummaryMetrics>,
        nowEpochMillis: Double,
        dueThroughEpochMillis: Double,
    ): SnapshotAttentionCounts {
        val uncategorized = transactions.count {
            it.kind == "expense" && it.categoryId == null && it.outflows.any { movement -> movement.includeInTotals }
        }.toLong()
        val transfers = transactions.count { transaction ->
            transaction.kind == "transfer" && transaction.exchangeRate == null &&
                (transaction.outflows + transaction.inflows).map { it.currency }.toSet().size > 1
        }.toLong()
        val overdue = schedules.filter {
            !it.hasSkipped && !(it.frequency == "once" && it.hasRun) && it.nextRunEpochMillis <= nowEpochMillis
        }
        val due = schedules.count {
            it.isEnabled && !(it.frequency == "once" && it.hasRun) && !it.hasSkipped &&
                it.nextRunEpochMillis > nowEpochMillis && it.nextRunEpochMillis <= dueThroughEpochMillis
        }.toLong()
        val over = budgets.count { it.isOverBudget || it.isProjectedOverBudget }.toLong()
        return SnapshotAttentionCounts(
            uncategorized, transfers, overdue.size.toLong(), overdue.count { !it.isEnabled }.toLong(),
            due, over, budgets.count { it.isProjectedOverBudget }.toLong(), budgets.count { it.isNearLimit }.toLong(),
        )
    }

    fun computeSubcategoryBreakdown(
        transactions: List<SnapshotTransaction>,
        parentCategoryId: String,
        targetCurrency: String,
        startEpochMillis: Double,
        endEpochMillis: Double,
        categoriesById: Map<String, CategoryNode>,
        balanceAdjustmentOverride: Boolean? = null,
    ): List<SnapshotCategoryMetric> {
        val totals = linkedMapOf<String?, AmountCount>()
        for (transaction in transactions) {
            if (transaction.kind != "expense" ||
                transaction.dateEpochMillis < startEpochMillis ||
                transaction.dateEpochMillis >= endEpochMillis
            ) continue
            for (amount in expenseAmounts(transaction, targetCurrency, categoriesById, balanceAdjustmentOverride)) {
                if (amount.minorUnits == 0L) continue
                val childId = directDescendantCategoryId(amount.categoryId, parentCategoryId, categoriesById) ?: continue
                val entry = totals.getOrPut(childId) { AmountCount() }
                entry.amount += amount.minorUnits
                entry.count += 1L
            }
        }
        return categoryMetrics(totals, categoriesById)
    }

    fun computeBudgetTotals(
        rows: List<BudgetTotalRow>,
        currencies: List<String>,
        categoriesById: Map<String, CategoryNode>,
    ): List<BudgetCurrencyTotal> = currencies.mapNotNull { currency ->
        val budgets = rows.filter { it.currency == currency }
        if (budgets.isEmpty()) return@mapNotNull null
        val roots = budgets.filter { budget ->
            budgets.none { parent -> isDescendantBudget(budget, parent, categoriesById) }
        }
        val seenCategories = hashSetOf<String>()
        val seenPaths = hashSetOf<String>()
        val spent = roots.fold(0L) { sum, row ->
            val first = row.categoryId?.let { seenCategories.add(it) } ?: seenPaths.add(row.path)
            if (first) sum + row.spentMinorUnits else sum
        }
        BudgetCurrencyTotal(
            currency = currency,
            spentMinorUnits = spent,
            allowanceMinorUnits = roots.sumOf { it.allowanceMinorUnits },
            includesSubcategories = roots.size < budgets.size,
        )
    }

    private fun directDescendantCategoryId(
        categoryId: String?,
        ancestorId: String,
        categoriesById: Map<String, CategoryNode>,
    ): String? {
        if (categoryId == null) return null
        val ancestors = LedgerCategories.ancestors(categoryId, categoriesById)
        val ancestorIndex = ancestors.indexOf(ancestorId)
        return if (ancestorIndex > 0) ancestors[ancestorIndex - 1] else null
    }

    private fun isDescendantBudget(
        budget: BudgetTotalRow,
        parent: BudgetTotalRow,
        categoriesById: Map<String, CategoryNode>,
    ): Boolean {
        if (budget.categoryId != null && parent.categoryId != null) {
            return budget.categoryId != parent.categoryId &&
                LedgerCategories.matches(budget.categoryId, parent.categoryId, categoriesById)
        }
        return budget.path.startsWith("${parent.path} / ")
    }

    private fun isIncludedTransaction(
        transaction: SnapshotTransaction,
        selectedCategoryId: String?,
        categoriesById: Map<String, CategoryNode>,
        balanceAdjustmentOverride: Boolean?,
    ): Boolean {
        if (transaction.kind == "expense") return transaction.outflows.any { movement ->
            val categoryId = movement.categoryId ?: transaction.categoryId
            movement.includeInTotals && LedgerCategories.isIncludedInTotals(categoryId, categoriesById, balanceAdjustmentOverride) &&
                LedgerCategories.matches(categoryId, selectedCategoryId, categoriesById)
        }
        val categoryIncluded = LedgerCategories.isIncludedInTotals(transaction.categoryId, categoriesById, balanceAdjustmentOverride)
        return categoryIncluded &&
            LedgerCategories.matches(transaction.categoryId, selectedCategoryId, categoriesById) &&
            (transaction.outflows + transaction.inflows).any { it.includeInTotals }
    }

    private fun expenseAmounts(
        transaction: SnapshotTransaction,
        targetCurrency: String,
        categoriesById: Map<String, CategoryNode>,
        balanceAdjustmentOverride: Boolean?,
    ) = LedgerAnalyticsEngine.expenseAmountsByCategory(
        transaction.analyticsTransaction(), targetCurrency, categoriesById, balanceAdjustmentOverride,
    )

    private fun addCategoryTotals(
        amounts: List<CategoryExpenseAmount>,
        categoriesById: Map<String, CategoryNode>,
        totals: MutableMap<String?, AmountCount>,
    ) {
        val perTransaction = linkedMapOf<String?, Long>()
        for (amount in amounts) {
            val rootId = amount.categoryId?.let { LedgerCategories.ancestors(it, categoriesById).lastOrNull() }
            perTransaction[rootId] = (perTransaction[rootId] ?: 0L) + amount.minorUnits
        }
        for ((categoryId, amount) in perTransaction) if (amount != 0L) {
            val total = totals.getOrPut(categoryId) { AmountCount() }
            total.amount += amount
            total.count += 1L
        }
    }

    private fun addAccountTotals(
        transaction: SnapshotTransaction,
        targetCurrency: String,
        selectedCategoryId: String?,
        categoriesById: Map<String, CategoryNode>,
        balanceAdjustmentOverride: Boolean?,
        accountById: Map<String, SnapshotAccount>,
        totals: MutableMap<String, AmountCount>,
        spendingByCurrency: MutableMap<String, Long>,
    ) {
        val accountAmounts = linkedMapOf<String, Long>()
        addExpenseMovements(
            transaction.outflows, transaction, false, targetCurrency, selectedCategoryId,
            categoriesById, balanceAdjustmentOverride, accountAmounts, spendingByCurrency,
        )
        addExpenseMovements(
            transaction.inflows, transaction, true, targetCurrency, selectedCategoryId,
            categoriesById, balanceAdjustmentOverride, accountAmounts, spendingByCurrency,
        )
        for ((accountId, amount) in accountAmounts) if (amount > 0L && accountById.containsKey(accountId)) {
            val total = totals.getOrPut(accountId) { AmountCount() }
            total.amount += amount
            total.count += 1L
        }
    }

    private fun addExpenseMovements(
        movements: List<AnalyticsMovement>,
        transaction: SnapshotTransaction,
        isRefund: Boolean,
        targetCurrency: String,
        selectedCategoryId: String?,
        categoriesById: Map<String, CategoryNode>,
        balanceAdjustmentOverride: Boolean?,
        accountAmounts: MutableMap<String, Long>,
        spendingByCurrency: MutableMap<String, Long>,
    ) {
        for (movement in movements) {
            val refundCategoryId = transaction.refundCategoryId ?: transaction.categoryId ?: transaction.outflows.firstOrNull()?.categoryId
            val categoryId = movement.categoryId ?: if (isRefund) refundCategoryId else transaction.categoryId
            if (!movement.includeInTotals ||
                !LedgerCategories.isIncludedInTotals(categoryId, categoriesById, balanceAdjustmentOverride) ||
                !LedgerCategories.matches(categoryId, selectedCategoryId, categoriesById)
            ) continue
            val converted = LedgerConversion.convertMinorUnits(
                movement.minorUnits, movement.currency, targetCurrency, transaction.exchangeRate,
            ) ?: continue
            val sign = if (isRefund) -1L else 1L
            accountAmounts[movement.accountId] = (accountAmounts[movement.accountId] ?: 0L) + sign * converted
            spendingByCurrency[movement.currency] = (spendingByCurrency[movement.currency] ?: 0L) + sign * movement.minorUnits
        }
    }

    private fun categoryMetrics(
        totals: Map<String?, AmountCount>,
        categories: Map<String, CategoryNode>,
    ) = totals.map { (id, value) ->
        SnapshotCategoryMetric(id, id?.let { categories[it]?.name } ?: "Uncategorized", value.amount, value.count)
    }.sortedWith(
        compareByDescending<SnapshotCategoryMetric> { it.amountMinorUnits }
            .thenBy { it.title }
            .thenBy { it.categoryId ?: "" },
    )

    private fun accountMetrics(
        totals: Map<String, AmountCount>,
        accounts: Map<String, SnapshotAccount>,
    ) = totals.mapNotNull { (id, value) ->
        accounts[id]?.let { SnapshotAccountMetric(id, it.name, value.amount, value.count) }
    }.sortedWith(
        compareByDescending<SnapshotAccountMetric> { it.amountMinorUnits }
            .thenBy { it.title }
            .thenBy { it.accountId },
    )

    private fun buildProjectionResult(
        changesByDate: Map<ProjectionKey, Long>,
        entryCounts: Map<String, Long>,
        availableBalances: Map<String, Long>,
    ): ScheduledProjectionResult {
        val changes = changesByDate.map { (key, amount) ->
            ScheduledDateCurrencyTotal(key.dateEpochMillis, key.currency, amount)
        }
            .sortedWith(compareBy<ScheduledDateCurrencyTotal> { it.dateEpochMillis }.thenBy { it.currency })
        val totals = linkedMapOf<String, Long>()
        val shortfalls = linkedMapOf<String, Double>()
        for (change in changes) {
            val total = (totals[change.currency] ?: 0L) + change.amountMinorUnits
            totals[change.currency] = total
            val projectedBalance = (availableBalances[change.currency] ?: 0L) + total
            if (!shortfalls.containsKey(change.currency) && projectedBalance < 0L) {
                shortfalls[change.currency] = change.dateEpochMillis
            }
        }
        val currencyTotals = totals.map { (currency, amount) ->
            ScheduledCurrencyTotal(currency, amount, entryCounts[currency] ?: 0L)
        }
        val firstShortfalls = shortfalls.map { (currency, epochMillis) ->
            ScheduledCurrencyShortfall(currency, epochMillis)
        }
        return ScheduledProjectionResult(changes, currencyTotals, firstShortfalls)
    }

    private fun budgetStatus(over: Boolean, projectedOver: Boolean, near: Boolean): String = when {
        over -> "over"
        projectedOver -> "projected-over"
        near -> "near-limit"
        else -> "on-track"
    }

    private fun roundAwayFromZero(value: Double): Long =
        (if (value >= 0.0) kotlin.math.floor(value + 0.5) else kotlin.math.ceil(value - 0.5)).toLong()
}
