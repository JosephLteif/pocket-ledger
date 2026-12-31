package com.josephlteif.pocketledger.shared

data class SavingsGoalProgress(
    val remainingMinorUnits: Long,
    val monthlyPaceMinorUnits: Long?,
)

object LedgerSavings {
    /** Contributions may exceed a goal. Withdrawals cannot exceed its saved amount. */
    fun balanceAfterChange(saved: Long, change: Long): Long? {
        if (saved < 0L || change == 0L || change < -saved || change > Long.MAX_VALUE - saved) return null
        return saved + change
    }

    /** Computes remaining minor units and ceiling monthly pace across [monthsRemaining] (at least 1). */
    fun goalProgress(
        targetMinorUnits: Long,
        currentMinorUnits: Long,
        monthsRemaining: Int?,
    ): SavingsGoalProgress {
        val remaining = (targetMinorUnits - currentMinorUnits).coerceAtLeast(0L)
        if (remaining == 0L || monthsRemaining == null) {
            return SavingsGoalProgress(remainingMinorUnits = remaining, monthlyPaceMinorUnits = null)
        }
        val divisor = monthsRemaining.coerceAtLeast(1).toLong()
        val pace = remaining / divisor + if (remaining % divisor == 0L) 0L else 1L
        return SavingsGoalProgress(remainingMinorUnits = remaining, monthlyPaceMinorUnits = pace)
    }
}
