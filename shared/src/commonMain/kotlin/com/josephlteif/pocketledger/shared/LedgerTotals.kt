package com.josephlteif.pocketledger.shared

data class AvailableBalanceAccount(
    val currency: String,
    val balanceMinorUnits: Long,
    val isLoan: Boolean = false,
    val includeInTotals: Boolean = true,
    val isArchived: Boolean = false,
)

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

    /** Matches Swift LedgerIndex.availableBalance(for:): active, non-loan, included accounts in one currency. */
    fun availableBalance(
        accounts: List<AvailableBalanceAccount>,
        currency: String,
    ): Long? = sumMinorUnits(
        accounts
            .filter { !it.isArchived && !it.isLoan && it.includeInTotals && it.currency == currency }
            .map { it.balanceMinorUnits },
    )

    /** Returns currency-separated available balances in first-seen currency order. */
    fun availableBalancesByCurrency(
        accounts: List<AvailableBalanceAccount>,
    ): Map<String, Long?> {
        val currencies = LinkedHashSet<String>()
        for (account in accounts) currencies.add(account.currency)
        val totals = LinkedHashMap<String, Long?>(currencies.size)
        for (currency in currencies) {
            totals[currency] = availableBalance(accounts, currency)
        }
        return totals
    }
}
