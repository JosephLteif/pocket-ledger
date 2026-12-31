package com.josephlteif.pocketledger.shared

data class BudgetExpense(
    val categoryId: String?,
    val currency: String,
    val minorUnits: Long,
    val includeAccountInTotals: Boolean = true,
)

data class BudgetProgress(
    val limitMinorUnits: Long,
    val spentMinorUnits: Long,
    val remainingMinorUnits: Long,
    val isOverBudget: Boolean,
)

data class MonthlyBudget(
    val month: Int,
    val limit: Long,
    val allowance: Long,
    val spent: Long,
)

object LedgerBudgets {
    /** Resolves the effective monthly limit for YYYYMM [month] using the latest edit at or before [month]. */
    fun limitForMonth(
        initialLimit: Long,
        month: Int,
        limitChanges: Map<Int, Long>,
    ): Long? {
        if (initialLimit < 0L || month !in 101..999912 || month % 100 !in 1..12) return null
        val effective = limitChanges.keys.filter { it <= month }.maxOrNull()?.let { limitChanges[it] } ?: initialLimit
        return effective.takeIf { it >= 0L }
    }

    /** Calendar months are YYYYMM. A later edit supersedes earlier edits from its month onward. */
    fun monthlyBudget(
        initialLimit: Long,
        startMonth: Int,
        month: Int,
        rollover: Boolean,
        limitChanges: Map<Int, Long>,
        spending: Map<Int, Long>,
    ): MonthlyBudget? {
        if (initialLimit < 0 || month !in 101..999912 || month % 100 !in 1..12 ||
            startMonth !in 101..month || startMonth % 100 !in 1..12
        ) return null
        var period = if (rollover) startMonth else month
        var limit = limitChanges.keys.filter { it <= period }.maxOrNull()?.let { limitChanges[it] } ?: initialLimit
        var carry = 0L
        while (true) {
            limit = limitChanges[period] ?: limit
            if (limit < 0L || carry > Long.MAX_VALUE - limit) return null
            val allowance = limit + carry
            val spent = spending[period] ?: 0L
            val remaining = subtractMinorUnits(allowance, spent) ?: return null
            if (period == month) return MonthlyBudget(period, limit, allowance, spent)
            carry = remaining.coerceAtLeast(0L)
            period += if (period % 100 == 12) 89 else 1
        }
    }

    /**
     * Sums included expenses in [currency] matching [budgetCategoryId] or any of its descendants.
     * Returns null on Long overflow.
     */
    fun spentForCategory(
        budgetCategoryId: String,
        currency: String,
        expenses: List<BudgetExpense>,
        categoriesById: Map<String, CategoryNode>,
    ): Long? {
        val amounts = expenses
            .filter { expense ->
                expense.includeAccountInTotals &&
                    expense.currency == currency &&
                    LedgerCategories.matches(expense.categoryId, budgetCategoryId, categoriesById) &&
                    LedgerCategories.isIncludedInTotals(expense.categoryId, categoriesById)
            }
            .map { it.minorUnits }
        return LedgerTotals.sumMinorUnits(amounts)
    }

    /** Computes remaining budget and over-budget status; returns null on negative limit or overflow. */
    fun progress(
        limitMinorUnits: Long,
        spentMinorUnits: Long,
    ): BudgetProgress? {
        if (limitMinorUnits < 0L) return null
        val remaining = subtractMinorUnits(limitMinorUnits, spentMinorUnits) ?: return null
        return BudgetProgress(
            limitMinorUnits = limitMinorUnits,
            spentMinorUnits = spentMinorUnits,
            remainingMinorUnits = remaining,
            isOverBudget = spentMinorUnits > limitMinorUnits,
        )
    }

    private fun subtractMinorUnits(
        minuend: Long,
        subtrahend: Long,
    ): Long? {
        if (subtrahend < 0L && minuend > Long.MAX_VALUE + subtrahend) return null
        if (subtrahend > 0L && minuend < Long.MIN_VALUE + subtrahend) return null
        return minuend - subtrahend
    }
}
