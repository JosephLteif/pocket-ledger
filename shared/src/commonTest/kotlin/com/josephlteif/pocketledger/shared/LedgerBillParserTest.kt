package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LedgerBillParserTest {
    @Test
    fun payableTotalSurvivesMissingItemsAndIgnoresCurrencyEquivalent() {
        val text = """
            SUBTOTAL USD 10.00
            VAT USD 1.10
            TOTAL USD 11.10
            Equivalent LBP 993,450
        """.trimIndent()
        val payment = LedgerBillParser.parsePayment(text)

        assertEquals(listOf("USD"), payment.currencies)
        assertEquals(listOf(BillMoneyAmount("USD", 1_110L)), payment.totals)
        assertTrue(LedgerBillParser.parseItems(text, "USD").isEmpty())
        assertTrue(LedgerBillParser.parseItems(text, "LBP").isEmpty())
    }

    @Test
    fun explicitTotalsInTwoCurrenciesRemainAvailableForReview() {
        val cases = listOf(
            "TOTAL USD 10.00\nTOTAL LBP 895,000",
            "TOTAL USD 10.00 LBP 895,000",
            "TOTAL 10.00 USD 895,000 LBP",
        )
        for (text in cases) {
            val payment = LedgerBillParser.parsePayment(text)
            assertEquals(listOf("USD", "LBP"), payment.currencies, text)
            assertEquals(
                listOf(BillMoneyAmount("USD", 1_000L), BillMoneyAmount("LBP", 895_000L)),
                payment.totals,
                text,
            )
        }
    }

    @Test
    fun unmarkedPayableTotalUsesCurrencyEvidenceOrOffersAChoice() {
        val marked = LedgerBillParser.parsePayment("TOTAL EUR 10.00\nAMOUNT DUE 11.50")
        assertEquals(listOf(BillMoneyAmount("EUR", 1_150L)), marked.totals)

        val unmarked = LedgerBillParser.parsePayment("TOTAL\n45.000")
        assertEquals(listOf("USD", "LBP", "EUR"), unmarked.currencies)
        assertTrue(unmarked.hasPrintedTotal)
        assertTrue(BillMoneyAmount("LBP", 45_000L) in unmarked.totals)

        val mixed = LedgerBillParser.parsePayment("TOTAL EUR 10.00\nTOTAL USD 11.00\nAMOUNT DUE 12.50")
        assertEquals(listOf("USD", "EUR"), mixed.currencies)
        assertTrue(mixed.hasPrintedTotal)
        assertTrue(mixed.totals.isEmpty())
    }

    @Test
    fun zeroOrNegativePrintedTotalRequiresReview() {
        for (line in listOf("TOTAL USD 0.00", "TOTAL -$10.00", "TOTAL ($10.00)")) {
            val payment = LedgerBillParser.parsePayment("Coffee $10.00\n$line")
            assertTrue(payment.hasPrintedTotal, line)
            assertTrue(payment.totals.isEmpty(), line)
        }
    }

    @Test
    fun lebaneseGroupingAndArabicLabels() {
        val text = """
            Rice 2 25,000 50,000
            رز ١٬٢٣٤ ل.ل.
            المجموع الفرعي ٥١٬٢٣٤ ل.ل.
            المبلغ المستحق ٥١.٢٣٤ ل.ل.
        """.trimIndent()
        val payment = LedgerBillParser.parsePayment(text)
        val items = LedgerBillParser.parseItems(text, payment.primaryCurrency)

        assertEquals(listOf(BillMoneyAmount("LBP", 51_234L)), payment.totals)
        assertEquals(listOf("Rice", "رز"), items.map { it.name })
        assertEquals(listOf(2, 1), items.map { it.quantity })
        assertEquals(listOf(50_000L, 1_234L), items.map { it.lineTotalMinorUnits })
    }

    @Test
    fun euroSeparatorsAreIndependentOfDeviceLocale() {
        val text = "Coffee 1\u202F234,50 EUR\nTVA 10% 123,45 EUR\nNet à payer 1.357,95 EUR"
        val payment = LedgerBillParser.parsePayment(text)
        val items = LedgerBillParser.parseItems(text, "EUR")

        assertEquals(listOf(BillMoneyAmount("EUR", 135_795L)), payment.totals)
        assertEquals(listOf("Coffee"), items.map { it.name })
        assertEquals(123_450L, items.first().lineTotalMinorUnits)
    }

    @Test
    fun itemNumbersArePreservedAndNegativePricesAreNotMadePositive() {
        val text = "Total Cereal 4.99 USD\nMilk 2L 3.99\nCoffee 15\nPromo -2.00\nCoffee Beans 2 x 4.99 9.98"
        val items = LedgerBillParser.parseItems(text, "USD")

        assertEquals(listOf("Total Cereal", "Milk 2L", "Coffee", "Coffee Beans"), items.map { it.name })
        assertEquals(listOf(1, 1, 1, 2), items.map { it.quantity })
    }

    @Test
    fun aiOnlyRecoversRowsBackedByMatchingOcr() {
        val text = "Coffee 10.00\nCoffee 10.00\nBread\n4.50\nMilk\n3.50\nTOTAL 28.00"
        assertTrue(LedgerBillParser.canRecoverWrappedItems(text))
        assertFalse(LedgerBillParser.canRecoverWrappedItems("Coffee 10.00\nTOTAL\n10.00"))
        val items = LedgerBillParser.parseItems(
            text = text,
            currency = "USD",
            suggestions = listOf(
                BillItemSuggestion("Coffee", "99.00"),
                BillItemSuggestion("Bread", "4.50"),
                BillItemSuggestion("Bread", "4.50"),
                BillItemSuggestion("Milk", "35.00"),
                BillItemSuggestion("Invented", "10.00"),
            ),
        )

        assertEquals(listOf("Coffee", "Coffee", "Bread"), items.map { it.name })
        assertEquals(listOf(1_000L, 1_000L, 450L), items.map { it.lineTotalMinorUnits })
    }

    @Test
    fun visionFragmentsJoinByRowIncludingArabicLabelsWithPricesOnTheLeft() {
        val parts = listOf(
            BillTextFragment("٥٠٬٠٠٠ ل.ل", minX = 0.1, midY = 0.2, height = 0.025),
            BillTextFragment("المبلغ المستحق", minX = 0.4, midY = 0.2, height = 0.025),
            BillTextFragment("٥٠٬٠٠٠", minX = 0.1, midY = 0.24, height = 0.02),
            BillTextFragment("رز", minX = 0.6, midY = 0.245, height = 0.02),
        )
        val text = LedgerBillParser.orderedText(parts)
        val payment = LedgerBillParser.parsePayment(text)

        assertEquals(listOf(BillMoneyAmount("LBP", 50_000L)), payment.totals)
        assertEquals("رز", LedgerBillParser.parseItems(text, "LBP").first().name)
    }

    @Test
    fun cafeReceiptWithMetadataAndQuantities() {
        val receipt = """
            CAFE CEDAR
            2x Latte 8.00
            Croissant 3.50
            Subtotal 11.50
            VAT 1.15
            Grand Total $12.65
            Cash Tendered $20.00
            Change Due $7.35
        """.trimIndent()

        val payment = LedgerBillParser.parsePayment(receipt)
        assertTrue(payment.hasPrintedTotal)
        assertEquals("USD", payment.primaryCurrency)
        assertEquals(listOf(BillMoneyAmount("USD", 1_265L)), payment.totals)

        val items = LedgerBillParser.parseItems(receipt, "USD")
        assertEquals(2, items.size)
        assertEquals("Latte", items[0].name)
        assertEquals(2, items[0].quantity)
        assertEquals(800L, items[0].lineTotalMinorUnits)
        assertEquals(400L, items[0].unitPriceMinorUnits)
        assertEquals("Croissant", items[1].name)
        assertEquals(350L, items[1].lineTotalMinorUnits)
    }
}
