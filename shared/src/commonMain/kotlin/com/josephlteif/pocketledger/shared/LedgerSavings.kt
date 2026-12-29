package com.josephlteif.pocketledger.shared

object LedgerSavings {
    /** Contributions may exceed a goal. Withdrawals cannot exceed its saved amount. */
    fun balanceAfterChange(saved: Long, change: Long): Long? {
        if (saved < 0L || change == 0L || change < -saved || change > Long.MAX_VALUE - saved) return null
        return saved + change
    }
}
