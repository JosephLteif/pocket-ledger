package com.josephlteif.pocketledger.shared

data class BalanceMovement(
    val accountId: String,
    val minorUnits: Long,
    val isOutflow: Boolean,
)

data class TransferLeg(
    val accountId: String,
    val minorUnits: Long,
)

enum class SameCurrencyTransferError {
    NO_MOVEMENTS,
    NON_POSITIVE_AMOUNT,
    SAME_TRANSFER_ACCOUNT,
    UNBALANCED_TRANSFER,
}

data class SameCurrencyTransferResult(
    val movements: List<BalanceMovement>?,
    val error: SameCurrencyTransferError?,
)

object LedgerBalances {
    /** Applies preconverted movements, returning null if any account balance overflows. */
    fun calculate(
        openingBalances: Map<String, Long>,
        movements: List<BalanceMovement>,
    ): Map<String, Long>? {
        val balances = LinkedHashMap(openingBalances)

        for (movement in movements) {
            val balance = balances[movement.accountId] ?: continue
            if (movement.isOutflow && movement.minorUnits == Long.MIN_VALUE) {
                if (balance >= 0) return null
                balances[movement.accountId] = balance - movement.minorUnits
                continue
            }

            val delta = if (movement.isOutflow) -movement.minorUnits else movement.minorUnits
            if (delta > 0 && balance > Long.MAX_VALUE - delta) return null
            if (delta < 0 && balance < Long.MIN_VALUE - delta) return null
            balances[movement.accountId] = balance + delta
        }

        return balances
    }

    /** Validates a same-currency transfer (including multi-leg change) and returns its balance movements. */
    fun sameCurrencyTransfer(
        outflows: List<TransferLeg>,
        inflows: List<TransferLeg>,
        requireDistinctAccounts: Boolean = false,
    ): SameCurrencyTransferResult {
        if (outflows.isEmpty() || inflows.isEmpty()) {
            return SameCurrencyTransferResult(null, SameCurrencyTransferError.NO_MOVEMENTS)
        }
        if (outflows.any { it.minorUnits <= 0L } || inflows.any { it.minorUnits <= 0L }) {
            return SameCurrencyTransferResult(null, SameCurrencyTransferError.NON_POSITIVE_AMOUNT)
        }
        if (requireDistinctAccounts &&
            outflows.size == 1 &&
            inflows.size == 1 &&
            outflows[0].accountId == inflows[0].accountId
        ) {
            return SameCurrencyTransferResult(null, SameCurrencyTransferError.SAME_TRANSFER_ACCOUNT)
        }
        val outflowTotal = LedgerTotals.sumMinorUnits(outflows.map { it.minorUnits })
        val inflowTotal = LedgerTotals.sumMinorUnits(inflows.map { it.minorUnits })
        if (outflowTotal == null || inflowTotal == null || outflowTotal != inflowTotal) {
            return SameCurrencyTransferResult(null, SameCurrencyTransferError.UNBALANCED_TRANSFER)
        }
        val movements = outflows.map { BalanceMovement(it.accountId, it.minorUnits, isOutflow = true) } +
            inflows.map { BalanceMovement(it.accountId, it.minorUnits, isOutflow = false) }
        return SameCurrencyTransferResult(movements, null)
    }
}
