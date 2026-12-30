package com.josephlteif.pocketledger.shared

data class IntentCurrencyTotal(
    val currency: String,
    val minorUnits: Long?,
)

data class IntentCategoryBreakdown(
    val categoryId: String?,
    val currency: String,
    val minorUnits: Long?,
)

data class IntentSpendingSummary(
    val expenseCount: Int,
    val currencyTotals: List<IntentCurrencyTotal>,
    val topCategories: List<IntentCategoryBreakdown>,
)

data class IntentBudgetStatus(
    val spentMinorUnits: Long,
    val allowanceMinorUnits: Long,
    val remainingMinorUnits: Long,
    val percentUsed: Double,
    val isOverBudget: Boolean,
)

data class IntentLoanEntry(
    val id: String,
    val currency: String,
    val direction: LoanDirection,
    val principalMinorUnits: Long,
    val settledMinorUnits: Long,
    val isOverdue: Boolean,
)

data class IntentLoanSummary(
    val lentByCurrency: List<IntentCurrencyTotal>,
    val borrowedByCurrency: List<IntentCurrencyTotal>,
    val openCount: Int,
    val overdueCount: Int,
)

data class IntentSearchCandidate(
    val id: String,
    val entityType: String,
    val fields: List<String>,
)

data class IntentSearchMatch(
    val id: String,
    val entityType: String,
    val relevanceScore: Int,
)

object LedgerIntentQueries {
    fun spendingSummary(
        transactions: List<AnalyticsTransaction>,
        currencies: List<String>,
        categoriesById: Map<String, CategoryNode>,
        selectedCategoryId: String? = null,
        topN: Int = 3,
    ): IntentSpendingSummary {
        val totals = linkedMapOf<String, MutableList<Long>>()
        val categories = linkedMapOf<Pair<String, String?>, MutableList<Long>>()
        val uniqueCurrencies = currencies.distinct()
        var expenseCount = 0
        for (transaction in transactions) {
            if (transaction.isExpense && accumulateExpense(
                    transaction, uniqueCurrencies, categoriesById, selectedCategoryId, totals, categories,
                )
            ) {
                expenseCount++
            }
        }
        return IntentSpendingSummary(
            expenseCount = expenseCount,
            currencyTotals = spendingCurrencyTotals(totals),
            topCategories = categoryBreakdown(categories, topN),
        )
    }

    fun accountBalanceSummary(accounts: List<AvailableBalanceAccount>): List<IntentCurrencyTotal> {
        val includedCurrencies = accounts
            .filter { !it.isArchived && !it.isLoan && it.includeInTotals }
            .map { it.currency }
            .distinct()
        val totals = LedgerTotals.availableBalancesByCurrency(accounts)
        return includedCurrencies.map { IntentCurrencyTotal(it, totals[it]) }
    }

    fun budgetStatus(allowanceMinorUnits: Long, spentMinorUnits: Long): IntentBudgetStatus? {
        val progress = LedgerBudgets.progress(allowanceMinorUnits, spentMinorUnits) ?: return null
        val percentUsed = if (allowanceMinorUnits == 0L) {
            if (spentMinorUnits > 0L) 100.0 else 0.0
        } else {
            spentMinorUnits.toDouble() / allowanceMinorUnits.toDouble() * 100.0
        }
        return IntentBudgetStatus(
            spentMinorUnits = progress.spentMinorUnits,
            allowanceMinorUnits = progress.limitMinorUnits,
            remainingMinorUnits = progress.remainingMinorUnits,
            percentUsed = percentUsed,
            isOverBudget = progress.isOverBudget,
        )
    }

    fun loanSummary(loans: List<IntentLoanEntry>): IntentLoanSummary {
        val records = loans.map { LoanRecord(it.id, it.currency, it.direction, it.principalMinorUnits, it.settledMinorUnits) }
        val openLoans = loans.filter { (LedgerLoans.outstandingMinorUnits(it.principalMinorUnits, it.settledMinorUnits) ?: 0L) > 0L }
        return IntentLoanSummary(
            lentByCurrency = loanCurrencyTotals(LedgerLoans.totalsByCurrency(records, LoanDirection.LENT)),
            borrowedByCurrency = loanCurrencyTotals(LedgerLoans.totalsByCurrency(records, LoanDirection.BORROWED)),
            openCount = openLoans.size,
            overdueCount = openLoans.count { it.isOverdue },
        )
    }

    fun rankSearchResults(
        query: String,
        candidates: List<IntentSearchCandidate>,
        limit: Int,
    ): List<IntentSearchMatch> {
        if (limit <= 0 || LedgerSearch.tokens(query).isEmpty()) return emptyList()
        return candidates.mapIndexedNotNull { index, candidate ->
            if (!LedgerSearch.matches(query, candidate.fields)) null
            else RankedCandidate(candidate, relevanceScore(query, candidate.fields), index)
        }.sortedWith(compareByDescending<RankedCandidate> { it.score }.thenBy { it.index })
            .take(limit)
            .map { IntentSearchMatch(it.candidate.id, it.candidate.entityType, it.score) }
    }

    private fun accumulateExpense(
        transaction: AnalyticsTransaction,
        currencies: List<String>,
        categoriesById: Map<String, CategoryNode>,
        selectedCategoryId: String?,
        totals: MutableMap<String, MutableList<Long>>,
        categories: MutableMap<Pair<String, String?>, MutableList<Long>>,
    ): Boolean {
        var included = false
        for (currency in currencies) {
            val amounts = sourceCurrencyAmounts(transaction, currency, categoriesById, selectedCategoryId)
            if (amounts.isNotEmpty()) included = true
            for (amount in amounts) {
                totals.getOrPut(currency) { mutableListOf() }.add(amount.minorUnits)
                categories.getOrPut(currency to amount.categoryId) { mutableListOf() }.add(amount.minorUnits)
            }
        }
        return included
    }

    private fun sourceCurrencyAmounts(
        transaction: AnalyticsTransaction,
        currency: String,
        categoriesById: Map<String, CategoryNode>,
        selectedCategoryId: String?,
    ): List<CategoryExpenseAmount> {
        val sameCurrency = transaction.copy(
            outflows = transaction.outflows.filter { it.currency == currency },
            inflows = transaction.inflows.filter { it.currency == currency },
            exchangeRate = null,
        )
        return LedgerAnalyticsEngine.expenseAmountsByCategory(sameCurrency, currency, categoriesById)
            .filter { LedgerCategories.matches(it.categoryId, selectedCategoryId, categoriesById) }
    }

    private fun spendingCurrencyTotals(amountsByCurrency: Map<String, List<Long>>): List<IntentCurrencyTotal> =
        amountsByCurrency.map { (currency, amounts) -> IntentCurrencyTotal(currency, LedgerTotals.sumMinorUnits(amounts)) }

    private fun loanCurrencyTotals(amountsByCurrency: Map<String, Long?>): List<IntentCurrencyTotal> =
        amountsByCurrency.map { (currency, amount) -> IntentCurrencyTotal(currency, amount) }

    private fun categoryBreakdown(
        amounts: Map<Pair<String, String?>, List<Long>>,
        topN: Int,
    ): List<IntentCategoryBreakdown> = amounts.map { (key, values) ->
        IntentCategoryBreakdown(key.second, key.first, LedgerTotals.sumMinorUnits(values))
    }.sortedWith(
        compareByDescending<IntentCategoryBreakdown> { it.minorUnits ?: Long.MIN_VALUE }
            .thenBy { it.currency }
            .thenBy { it.categoryId ?: "" },
    ).groupBy { it.currency }.values.flatMap { it.take(topN.coerceAtLeast(0)) }

    private fun relevanceScore(query: String, fields: List<String>): Int {
        val foldedQuery = LedgerSearch.fold(query).trim()
        val tokens = LedgerSearch.tokens(query)
        var bestFieldScore = 0
        for ((index, field) in fields.withIndex()) {
            val normalized = LedgerSearch.fold(field).trim()
            val priority = 1_000 - index.coerceAtMost(99) * 10
            val score = when {
                normalized == foldedQuery -> 10_000 + priority
                normalized.startsWith(foldedQuery) -> 7_000 + priority
                normalized.contains(foldedQuery) -> 5_000 + priority
                tokens.all { normalized.contains(it) } -> 2_500 + priority
                else -> 0
            }
            bestFieldScore = maxOf(bestFieldScore, score)
        }
        val tokenScore = tokens.sumOf { token ->
            val index = fields.indexOfFirst { LedgerSearch.fold(it).contains(token) }
            if (index < 0) 0 else 1_000 - index.coerceAtMost(99) * 10
        }
        return bestFieldScore + tokenScore
    }

    private data class RankedCandidate(
        val candidate: IntentSearchCandidate,
        val score: Int,
        val index: Int,
    )
}
