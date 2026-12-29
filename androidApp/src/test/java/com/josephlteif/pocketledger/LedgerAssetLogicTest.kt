package com.josephlteif.pocketledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.util.UUID

class LedgerAssetLogicTest {
    @Test
    fun metalLotValuationAndPartialSaleMatchIosMath() {
        val accId = UUID.randomUUID().toString()
        val pId = UUID.randomUUID().toString()
        val account = LedgerAccount(accId, "Gold Vault", "USD", 500_000, type = "physicalAsset", physicalAssetSubtype = "gold")
        val purchase = LedgerMetalPurchaseEntity(
            id = pId,
            accountId = accId,
            metal = "gold",
            description = "21K Coin",
            date = 1735689600000L,
            enteredAt = 1735689600000L,
            quantity = "2",
            weightPerItem = "8",
            unit = "grams",
            purity = "0.875",
            totalCostMinor = 100_000,
            currency = "USD",
        )
        // Total weight = 16g, pure = 14g. At $100/g => $1,400 = 140_000 minor
        val price = LedgerMetalPriceEntity(accId, "gold", "manual", "100", 1735689600000L)
        assertEquals(140_000L, lotEstimatedValueMinor(purchase, emptyList(), listOf(price)))

        // Sell half (8g) for $750 (75_000 minor); cost = $500 (50_000 minor); realized gain = $250
        val saleCost = computeMetalSaleCostMinor(purchase, emptyList(), BigDecimal("8"))
        assertEquals(50_000L, saleCost)
        val sale = LedgerMetalSaleEntity(UUID.randomUUID().toString(), pId, 1735776000000L, 1735776000000L, "8", 75_000, saleCost, "USD")
        assertEquals(70_000L, lotEstimatedValueMinor(purchase, listOf(sale), listOf(price)))

        val snapshot = LedgerSnapshot(
            accounts = listOf(account),
            entries = emptyList(),
            metalPurchases = listOf(purchase),
            metalSales = listOf(sale),
            metalPrices = listOf(price),
        )
        assertEquals(70_000L, accountEstimatedValueMinor(account, 50_000L, snapshot))
        // Total gain = (70_000 - 50_000) + (75_000 - 50_000) = 45_000
        assertEquals(45_000L, accountTotalGainLossMinor(account, 50_000L, snapshot))
    }

    @Test
    fun investmentManualUnrealizedAndRealizedPnLComputeEstimatedValue() {
        val accId = UUID.randomUUID().toString()
        val account = LedgerAccount(accId, "Brokerage", "USD", 100_000, type = "investment")
        val valEntry = LedgerInvestmentEntryEntity(
            id = UUID.randomUUID().toString(),
            accountId = accId,
            date = 1735689600000L,
            enteredAt = 1735689600000L,
            kind = "valuation",
            amountMinor = 25_000L,
            currency = "USD",
            previousUnrealizedMinor = 0L,
        )
        val realEntry = LedgerInvestmentEntryEntity(
            id = UUID.randomUUID().toString(),
            accountId = accId,
            date = 1735776000000L,
            enteredAt = 1735776000000L,
            kind = "realization",
            amountMinor = 10_000L,
            currency = "USD",
            previousUnrealizedMinor = 25_000L,
        )
        val snapshot = LedgerSnapshot(
            accounts = listOf(account),
            entries = emptyList(),
            investmentEntries = listOf(valEntry, realEntry),
        )
        assertEquals(15_000L, currentUnrealizedMinor(accId, snapshot.investmentEntries))
        // Recorded balance after realizing $100 = $1,100 (110_000), estimated = 110_000 + 15_000 = 125_000
        assertEquals(125_000L, accountEstimatedValueMinor(account, 110_000L, snapshot))
        // Total P&L = unrealized 15_000 + realized 10_000 = 25_000
        assertEquals(25_000L, accountTotalGainLossMinor(account, 110_000L, snapshot))
    }

    @Test
    fun backupRoundTripPreservesMetalTrackingAndInvestmentEntries() {
        val accId = UUID.randomUUID().toString()
        val invId = UUID.randomUUID().toString()
        val pId = UUID.randomUUID().toString()
        val goldAcc = LedgerAccount(accId, "Gold", "USD", 100_000, type = "physicalAsset", physicalAssetSubtype = "gold")
        val invAcc = LedgerAccount(invId, "Stocks", "USD", 200_000, type = "investment")
        val purchase = LedgerMetalPurchaseEntity(pId, accId, "gold", "Bar", 1735689600000L, 1735689600000L, "1", "10", "grams", "0.999", 100_000, "USD")
        val price = LedgerMetalPriceEntity(accId, "gold", "manual", "95.5", 1735689600000L)
        val invEntry = LedgerInvestmentEntryEntity(UUID.randomUUID().toString(), invId, 1735689600000L, 1735689600000L, "valuation", -12_000L, "USD", 0L)
        val snap = LedgerSnapshot(
            accounts = listOf(goldAcc, invAcc),
            entries = emptyList(),
            metalPurchases = listOf(purchase),
            metalPrices = listOf(price),
            investmentEntries = listOf(invEntry),
        )
        val restored = parseV1BackupJson(exportSnapshotAsV1Json(snap))
        assertNotNull(restored)
        assertEquals(1, restored!!.metalPurchases.size)
        assertEquals("0.999", restored.metalPurchases.single().purity)
        assertEquals("95.5", restored.metalPrices.single().manualPricePerGram)
        assertEquals(-12_000L, restored.investmentEntries.single().amountMinor)
        assertNull(accountTotalGainLossMinor(invAcc.copy(id = "other"), 0L, restored))
    }
}
