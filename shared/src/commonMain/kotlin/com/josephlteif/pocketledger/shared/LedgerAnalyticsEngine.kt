package com.josephlteif.pocketledger.shared

data class AnalyticsAccount(
    val id: String,
    val currency: String,
    val isLoan: Boolean,
    val includeInTotals: Boolean,
    val isArchived: Boolean,
    val openingBalanceMinorUnits: Long,
)

data class AnalyticsMovement(
    val accountId: String,
    val currency: String,
    val minorUnits: Long,
    val includeInTotals: Boolean = true,
    val categoryId: String? = null,
)

data class AnalyticsTransaction(
    val isExpense: Boolean,
    val dateEpochMillis: Double,
    val categoryId: String?,
    val outflows: List<AnalyticsMovement>,
    val inflows: List<AnalyticsMovement>,
    val exchangeRate: ExchangeRateSpec? = null,
    val refundCategoryId: String? = null,
)

data class CategoryExpenseAmount(val categoryId: String?, val minorUnits: Long)

object LedgerAnalyticsEngine {
    fun movementTotal(
        movements: List<AnalyticsMovement>,
        targetCurrency: String,
        exchangeRate: ExchangeRateSpec?,
    ): Long = movements.filter { it.includeInTotals }.sumOf { movement ->
        LedgerConversion.convertMinorUnits(
            movement.minorUnits, movement.currency, targetCurrency, exchangeRate
        ) ?: 0L
    }

    fun expenseAmountsByCategory(
        transaction: AnalyticsTransaction,
        targetCurrency: String,
        categoriesById: Map<String, CategoryNode>,
        balanceAdjustmentOverride: Boolean? = null,
    ): List<CategoryExpenseAmount> {
        if (!transaction.isExpense) return emptyList()
        val amounts = linkedMapOf<String?, Long>()
        val refundCategoryId = transaction.refundCategoryId
            ?: transaction.categoryId
            ?: transaction.outflows.firstOrNull()?.categoryId
        transaction.outflows.forEach { movement ->
            val categoryId = movement.categoryId ?: transaction.categoryId
            addMovement(amounts, categoryId, movement, targetCurrency, transaction.exchangeRate, categoriesById, balanceAdjustmentOverride, false)
        }
        transaction.inflows.forEach { movement ->
            val categoryId = movement.categoryId ?: refundCategoryId
            addMovement(amounts, categoryId, movement, targetCurrency, transaction.exchangeRate, categoriesById, balanceAdjustmentOverride, true)
        }
        return amounts.map { (categoryId, amount) -> CategoryExpenseAmount(categoryId, amount) }
    }

    fun netExpenseAmount(
        transaction: AnalyticsTransaction,
        targetCurrency: String,
        categoriesById: Map<String, CategoryNode>,
        balanceAdjustmentOverride: Boolean? = null,
    ): Long {
        if (!transaction.isExpense) return 0L
        return expenseAmountsByCategory(transaction, targetCurrency, categoriesById, balanceAdjustmentOverride)
            .sumOf { it.minorUnits }.coerceAtLeast(0L)
    }

    fun loanAccountBalance(
        accounts: List<AnalyticsAccount>,
        balancesByAccountId: Map<String, Long>,
        currency: String,
    ): Long = accounts.filter { !it.isArchived && it.isLoan && it.includeInTotals && it.currency == currency }
        .sumOf { balancesByAccountId[it.id] ?: it.openingBalanceMinorUnits }

    fun categorySpentForRange(
        transactions: List<AnalyticsTransaction>,
        budgetCategoryId: String,
        currency: String,
        categoriesById: Map<String, CategoryNode>,
        balanceAdjustmentOverride: Boolean? = null,
        startEpochMillis: Double,
        endEpochMillis: Double,
    ): Long {
        val amounts = transactions.asSequence()
            .filter { it.isExpense && it.dateEpochMillis >= startEpochMillis && it.dateEpochMillis <= endEpochMillis }
            .flatMap { expenseAmountsByCategory(it, currency, categoriesById, balanceAdjustmentOverride).asSequence() }
            .filter { LedgerCategories.matches(it.categoryId, budgetCategoryId, categoriesById) }
            .map { it.minorUnits }
            .toList()
        return LedgerTotals.sumMinorUnits(amounts) ?: 0L
    }

    private fun addMovement(
        amounts: MutableMap<String?, Long>,
        categoryId: String?,
        movement: AnalyticsMovement,
        targetCurrency: String,
        exchangeRate: ExchangeRateSpec?,
        categoriesById: Map<String, CategoryNode>,
        balanceAdjustmentOverride: Boolean?,
        isRefund: Boolean,
    ) {
        if (!movement.includeInTotals || !LedgerCategories.isIncludedInTotals(categoryId, categoriesById, balanceAdjustmentOverride)) return
        val converted = LedgerConversion.convertMinorUnits(movement.minorUnits, movement.currency, targetCurrency, exchangeRate) ?: return
        amounts[categoryId] = (amounts[categoryId] ?: 0L) + if (isRefund) -converted else converted
    }
}
