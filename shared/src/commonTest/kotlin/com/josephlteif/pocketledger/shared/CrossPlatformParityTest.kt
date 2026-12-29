package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Reference cases mirrored in `PocketLedgerTests/CrossPlatformParityTests.swift`
 * to guard Swift/Kotlin parity across JVM and Swift host test suites.
 */
class CrossPlatformParityTest {
    @Test
    fun moneyRecastParityCases() {
        data class Case(val minorUnits: Long, val from: String, val to: String, val expected: Long)
        val cases = listOf(
            Case(125L, "USD", "EUR", 125L),
            Case(125L, "LBP", "USD", 12_500L),
            Case(-125L, "LBP", "EUR", -12_500L),
            Case(75L, "LBP", "USD", 7_500L),
            Case(50L, "USD", "LBP", 1L),
            Case(-50L, "EUR", "LBP", -1L),
            Case(49L, "USD", "LBP", 0L),
            Case(-49L, "USD", "LBP", 0L),
            Case(150L, "USD", "LBP", 2L),
            Case(-150L, "EUR", "LBP", -2L),
            Case(149L, "USD", "LBP", 1L),
            Case(-149L, "EUR", "LBP", -1L),
        )

        for (case in cases) {
            assertEquals(case.expected, LedgerMoney.recast(case.minorUnits, case.from, case.to))
        }
    }

    @Test
    fun signedMovementsAndTransferWithChangeParityCases() {
        val transfer = LedgerBalances.sameCurrencyTransfer(
            outflows = listOf(TransferLeg("cash", 2_000L)),
            inflows = listOf(TransferLeg("savings", 1_500L), TransferLeg("cash", 500L)),
            requireDistinctAccounts = true,
        )
        assertNull(transfer.error)

        val unbalanced = LedgerBalances.sameCurrencyTransfer(
            outflows = listOf(TransferLeg("cash", 2_000L)),
            inflows = listOf(TransferLeg("savings", 1_500L), TransferLeg("cash", 400L)),
        )
        assertEquals(SameCurrencyTransferError.UNBALANCED_TRANSFER, unbalanced.error)
        assertNull(unbalanced.movements)

        val movements = listOf(
            BalanceMovement("cash", 2_000L, isOutflow = true),
            BalanceMovement("cash", 765L, isOutflow = false),
            BalanceMovement("cash", 2_500L, isOutflow = false),
        ) + requireNotNull(transfer.movements) + listOf(
            BalanceMovement("savings", -250L, isOutflow = true),
            BalanceMovement("cash", -100L, isOutflow = false),
        )

        val balances = LedgerBalances.calculate(
            openingBalances = linkedMapOf("cash" to 10_000L, "savings" to 2_000L),
            movements = movements,
        )
        assertEquals(mapOf("cash" to 9_665L, "savings" to 3_750L), balances)

        val available = LedgerTotals.availableBalance(
            accounts = listOf(
                AvailableBalanceAccount("USD", 9_665L),
                AvailableBalanceAccount("USD", 3_750L),
            ),
            currency = "USD",
        )
        assertEquals(13_415L, available)
    }

    @Test
    fun archivedExcludedLoanAndCurrencySeparatedTotalsParityCases() {
        val accounts = listOf(
            AvailableBalanceAccount("USD", 10_000L),
            AvailableBalanceAccount("USD", -350L),
            AvailableBalanceAccount("USD", 50_000L, isArchived = true),
            AvailableBalanceAccount("USD", 25_000L, includeInTotals = false),
            AvailableBalanceAccount("USD", -4_000L, isLoan = true),
            AvailableBalanceAccount("EUR", 8_250L),
            AvailableBalanceAccount("EUR", 1_000L, isArchived = true),
            AvailableBalanceAccount("LBP", 1_500_000L),
            AvailableBalanceAccount("LBP", 250_000L, includeInTotals = false),
        )

        assertEquals(9_650L, LedgerTotals.availableBalance(accounts, "USD"))
        assertEquals(8_250L, LedgerTotals.availableBalance(accounts, "EUR"))
        assertEquals(1_500_000L, LedgerTotals.availableBalance(accounts, "LBP"))
        assertEquals(
            linkedMapOf<String, Long?>("USD" to 9_650L, "EUR" to 8_250L, "LBP" to 1_500_000L),
            LedgerTotals.availableBalancesByCurrency(accounts),
        )
    }

    @Test
    fun sameCurrencyTransferValidationEdgeCases() {
        assertEquals(
            SameCurrencyTransferError.NO_MOVEMENTS,
            LedgerBalances.sameCurrencyTransfer(emptyList(), listOf(TransferLeg("a", 10L))).error,
        )
        assertEquals(
            SameCurrencyTransferError.NON_POSITIVE_AMOUNT,
            LedgerBalances.sameCurrencyTransfer(listOf(TransferLeg("a", 0L)), listOf(TransferLeg("b", 0L))).error,
        )
        assertEquals(
            SameCurrencyTransferError.SAME_TRANSFER_ACCOUNT,
            LedgerBalances.sameCurrencyTransfer(
                listOf(TransferLeg("a", 100L)),
                listOf(TransferLeg("a", 100L)),
                requireDistinctAccounts = true,
            ).error,
        )
        assertNull(
            LedgerBalances.sameCurrencyTransfer(
                listOf(TransferLeg("a", 100L)),
                listOf(TransferLeg("a", 100L)),
                requireDistinctAccounts = false,
            ).error,
        )
        assertEquals(
            SameCurrencyTransferError.UNBALANCED_TRANSFER,
            LedgerBalances.sameCurrencyTransfer(
                listOf(TransferLeg("a", Long.MAX_VALUE), TransferLeg("b", 1L)),
                listOf(TransferLeg("c", Long.MAX_VALUE), TransferLeg("d", 1L)),
            ).error,
        )
    }

    @Test
    fun availableBalanceHandlesAllExcludedAndOverflow() {
        val archivedOnly = listOf(AvailableBalanceAccount("USD", 500L, isArchived = true))
        assertEquals(0L, LedgerTotals.availableBalance(archivedOnly, "USD"))
        assertEquals(mapOf<String, Long?>("USD" to 0L), LedgerTotals.availableBalancesByCurrency(archivedOnly))

        val overflowing = listOf(
            AvailableBalanceAccount("USD", Long.MAX_VALUE),
            AvailableBalanceAccount("USD", 1L),
            AvailableBalanceAccount("EUR", 500L),
        )
        assertNull(LedgerTotals.availableBalance(overflowing, "USD"))
        assertEquals(500L, LedgerTotals.availableBalance(overflowing, "EUR"))
        assertEquals(
            linkedMapOf<String, Long?>("USD" to null, "EUR" to 500L),
            LedgerTotals.availableBalancesByCurrency(overflowing),
        )
    }

    @Test
    fun exchangeRateConversionParityCases() {
        val usdToLbp = ExchangeRateSpec("USD", "LBP", "89500")
        val eurToUsd = ExchangeRateSpec("EUR", "USD", "1.085")

        assertEquals(895_000L, LedgerConversion.convertMinorUnits(1_000L, "USD", "LBP", usdToLbp))
        assertEquals(1_000L, LedgerConversion.convertMinorUnits(895_000L, "LBP", "USD", usdToLbp))
        assertEquals(1_676L, LedgerConversion.convertMinorUnits(1_500_000L, "LBP", "USD", usdToLbp))
        assertEquals(-1_676L, LedgerConversion.convertMinorUnits(-1_500_000L, "LBP", "USD", usdToLbp))
        assertEquals(1_085L, LedgerConversion.convertMinorUnits(1_000L, "EUR", "USD", eurToUsd))
        assertEquals(109L, LedgerConversion.convertMinorUnits(100L, "EUR", "USD", eurToUsd))
        assertEquals(-109L, LedgerConversion.convertMinorUnits(-100L, "EUR", "USD", eurToUsd))
        assertEquals(922L, LedgerConversion.convertMinorUnits(1_000L, "USD", "EUR", eurToUsd))
        assertNull(LedgerConversion.convertMinorUnits(1_000L, "USD", "EUR", usdToLbp))
    }
}
