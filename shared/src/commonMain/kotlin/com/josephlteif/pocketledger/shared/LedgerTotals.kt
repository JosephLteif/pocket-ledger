package com.josephlteif.pocketledger.shared

object LedgerTotals {
    /** Inputs must share a currency. Reject overflow instead of returning a wrapped balance. */
    fun sumMinorUnits(amounts: List<Long>): Long? {
        var total = 0L
        for (amount in amounts) {
            if (amount > 0 && total > Long.MAX_VALUE - amount) return null
            if (amount < 0 && total < Long.MIN_VALUE - amount) return null
            total += amount
        }
        return total
    }
}
