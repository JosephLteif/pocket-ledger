package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LedgerBalancesTest {
    @Test
    fun handlesEmptyAccountsAndMinimumMovementWithoutWrapping() {
        assertEquals(emptyMap(), LedgerBalances.calculate(emptyMap(), emptyList()))
        val openings = mapOf("a" to Long.MIN_VALUE, "b" to 0L)
        val legs = listOf(BalanceMovement("a", Long.MIN_VALUE, true), BalanceMovement("b", Long.MIN_VALUE, false))
        assertEquals(mapOf("a" to 0L, "b" to Long.MIN_VALUE), LedgerBalances.calculate(openings, legs))
        assertNull(LedgerBalances.calculate(openings, legs + BalanceMovement("b", 1, true)))
        assertEquals(Long.MIN_VALUE, openings["a"])
    }

    @Test
    fun appliesExpensesAndIncomeToOpeningBalances() {
        val openingBalances = linkedMapOf("checking" to 10_000L)
        val movements = listOf(
            BalanceMovement("checking", 3_250L, isOutflow = true),
            BalanceMovement("checking", 500L, isOutflow = false),
        )

        assertEquals(mapOf("checking" to 7_250L), LedgerBalances.calculate(openingBalances, movements))
    }

    @Test
    fun appliesEveryLegOfATransfer() {
        val openingBalances = linkedMapOf("checking" to 8_000L, "savings" to 2_000L)
        val movements = listOf(
            BalanceMovement("checking", 1_500L, isOutflow = true),
            BalanceMovement("savings", 1_500L, isOutflow = false),
        )

        assertEquals(
            mapOf("checking" to 6_500L, "savings" to 3_500L),
            LedgerBalances.calculate(openingBalances, movements),
        )
    }

    @Test
    fun preservesOpeningAccountOrderAndIgnoresUnknownAccounts() {
        val openingBalances = linkedMapOf("checking" to 100L, "cash" to 50L)

        val result = LedgerBalances.calculate(
            openingBalances,
            listOf(BalanceMovement("closed", 25L, isOutflow = false)),
        )

        assertEquals(listOf("checking", "cash"), result?.keys?.toList())
        assertEquals(mapOf("checking" to 100L, "cash" to 50L), result)
    }

    @Test
    fun appliesSignedCorrections() {
        val result = LedgerBalances.calculate(
            mapOf("checking" to 100L),
            listOf(
                BalanceMovement("checking", -75L, isOutflow = true),
                BalanceMovement("checking", -25L, isOutflow = false),
            ),
        )

        assertEquals(mapOf("checking" to 150L), result)
    }

    @Test
    fun rejectsOverflowInEitherDirection() {
        assertNull(
            LedgerBalances.calculate(
                mapOf("checking" to Long.MAX_VALUE),
                listOf(BalanceMovement("checking", 1L, isOutflow = false)),
            ),
        )
        assertNull(
            LedgerBalances.calculate(
                mapOf("checking" to Long.MIN_VALUE),
                listOf(BalanceMovement("checking", 1L, isOutflow = true)),
            ),
        )
        assertNull(
            LedgerBalances.calculate(
                mapOf("checking" to 0L),
                listOf(BalanceMovement("checking", Long.MIN_VALUE, isOutflow = true)),
            ),
        )
        assertNull(
            LedgerBalances.calculate(
                mapOf("checking" to -1L),
                listOf(BalanceMovement("checking", Long.MIN_VALUE, isOutflow = false)),
            ),
        )
    }

    @Test
    fun handlesLongMinValueWhenTheResultIsRepresentable() {
        val result = LedgerBalances.calculate(
            mapOf("checking" to -1L),
            listOf(BalanceMovement("checking", Long.MIN_VALUE, isOutflow = true)),
        )

        assertEquals(mapOf("checking" to Long.MAX_VALUE), result)
    }
}
