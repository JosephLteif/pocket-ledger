package com.josephlteif.pocketledger.shared

data class CashFlowMovement(
    val currency: String,
    val minorUnits: Long,
    val isOutflow: Boolean,
    val isTransfer: Boolean = false,
    val includeInTotals: Boolean = true,
)

data class CurrencyCashFlow(
    val currency: String,
    val incomeMinorUnits: Long,
    val expenseMinorUnits: Long,
    val netMinorUnits: Long,
)

object LedgerSummary {
    /** Computes currency-separated income, expenses, and net flow, excluding transfers and excluded accounts. */
    fun cashFlowByCurrency(
        movements: List<CashFlowMovement>,
    ): Map<String, CurrencyCashFlow?> {
        val grouped = LinkedHashMap<String, MutableList<CashFlowMovement>>()
        for (movement in movements) {
            if (movement.isTransfer || !movement.includeInTotals) continue
            grouped.getOrPut(movement.currency) { mutableListOf() }.add(movement)
        }
        val result = LinkedHashMap<String, CurrencyCashFlow?>(grouped.size)
        for ((currency, items) in grouped) {
            result[currency] = summarizeCurrency(currency, items)
        }
        return result
    }

    private fun summarizeCurrency(
        currency: String,
        movements: List<CashFlowMovement>,
    ): CurrencyCashFlow? {
        val income = LedgerTotals.sumMinorUnits(movements.filter { !it.isOutflow }.map { it.minorUnits })
            ?: return null
        val expense = LedgerTotals.sumMinorUnits(movements.filter { it.isOutflow }.map { it.minorUnits })
            ?: return null
        val net = checkedSubtract(income, expense) ?: return null
        return CurrencyCashFlow(currency, income, expense, net)
    }

    private fun checkedSubtract(lhs: Long, rhs: Long): Long? {
        if (rhs == Long.MIN_VALUE) return if (lhs >= 0L) null else lhs - rhs
        return LedgerTotals.sumMinorUnits(listOf(lhs, -rhs))
    }
}
