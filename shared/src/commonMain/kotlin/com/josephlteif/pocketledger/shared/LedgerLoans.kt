package com.josephlteif.pocketledger.shared

enum class LoanDirection {
    LENT,
    BORROWED,
}

data class LoanRecord(
    val id: String,
    val currency: String,
    val direction: LoanDirection,
    val principalMinorUnits: Long,
    val settledMinorUnits: Long,
)

data class ExpenseSplitRefund(
    val currency: String,
    val minorUnits: Long,
)

object LedgerLoans {
    fun expenseSplitRemainder(
        paymentCurrency: String,
        paymentMinorUnits: Long,
        principalCurrency: String,
        principalMinorUnits: List<Long>,
        refunds: List<ExpenseSplitRefund>,
        exchangeRate: ExchangeRateSpec? = null,
    ): Long? {
        if (principalMinorUnits.isEmpty() || paymentCurrency != principalCurrency) return null
        if (principalMinorUnits.any { it <= 0L }) return null
        val principalTotal = LedgerTotals.sumMinorUnits(principalMinorUnits) ?: return null
        if (principalTotal <= 0L || principalTotal > paymentMinorUnits) return null
        var remaining = paymentMinorUnits - principalTotal
        for (refund in refunds) {
            val amount = LedgerConversion.convertMinorUnits(
                refund.minorUnits, refund.currency, paymentCurrency, exchangeRate,
            ) ?: return null
            if (amount < 0L || amount > remaining) return null
            remaining -= amount
        }
        return remaining
    }

    fun settledAfterPayment(principal: Long, settled: Long, payment: Long): Long? {
        val remaining = outstandingMinorUnits(principal, settled) ?: return null
        if (payment <= 0L || payment > remaining) return null
        return settled + payment
    }

    /**
     * Returns remaining unpaid principal in minor units, clamped at 0 when settled >= principal.
     * Rejects negative inputs instead of silently producing inflated or negative balances.
     */
    fun outstandingMinorUnits(
        principalMinorUnits: Long,
        settledMinorUnits: Long,
    ): Long? {
        if (principalMinorUnits < 0L || settledMinorUnits < 0L) return null
        if (settledMinorUnits >= principalMinorUnits) return 0L
        return principalMinorUnits - settledMinorUnits
    }

    /**
     * Sums outstanding loan balances per currency for a single direction, preserving first-seen
     * currency order. A currency maps to null if any loan in that currency is invalid or overflows.
     */
    fun totalsByCurrency(
        loans: List<LoanRecord>,
        direction: LoanDirection,
    ): Map<String, Long?> {
        val grouped = LinkedHashMap<String, MutableList<LoanRecord>>()
        for (loan in loans) {
            if (loan.direction == direction) {
                grouped.getOrPut(loan.currency) { mutableListOf() }.add(loan)
            }
        }
        val totals = LinkedHashMap<String, Long?>(grouped.size)
        for ((currency, currencyLoans) in grouped) {
            totals[currency] = sumOutstanding(currencyLoans)
        }
        return totals
    }

    private fun sumOutstanding(loans: List<LoanRecord>): Long? {
        val amounts = ArrayList<Long>(loans.size)
        for (loan in loans) {
            val outstanding = outstandingMinorUnits(
                principalMinorUnits = loan.principalMinorUnits,
                settledMinorUnits = loan.settledMinorUnits,
            ) ?: return null
            amounts.add(outstanding)
        }
        return LedgerTotals.sumMinorUnits(amounts)
    }
}
