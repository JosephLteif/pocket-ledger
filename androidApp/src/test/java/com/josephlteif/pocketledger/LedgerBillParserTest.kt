package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.BillMoneyAmount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerBillParserTest {
    @Test
    fun parsePaymentDetectsPayableTotalAndIgnoresMetadata() {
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
        assertEquals(listOf(BillMoneyAmount("USD", 1265L)), payment.totals)

        val items = LedgerBillParser.parseItems(receipt, "USD")
        assertEquals(2, items.size)
        assertEquals("Latte", items[0].name)
        assertEquals(2, items[0].quantity)
        assertEquals(800L, items[0].totalMinor("USD"))
        assertEquals("Croissant", items[1].name)
        assertEquals(350L, items[1].totalMinor("USD"))
    }

    @Test
    fun parsePaymentSupportsLbpAndArabicTotals() {
        val receipt = """
            قهوة 150,000 ل.ل
            مناقش 100,000 ل.ل
            الإجمالي النهائي 250,000 ل.ل
        """.trimIndent()

        val payment = LedgerBillParser.parsePayment(receipt)
        assertTrue(payment.hasPrintedTotal)
        assertEquals("LBP", payment.primaryCurrency)
        assertEquals(listOf(BillMoneyAmount("LBP", 250_000L)), payment.totals)
    }

    @Test
    fun parsePaymentSupportsEuroCommaDecimal() {
        val receipt = """
            Boulangerie
            Baguette 1,50 €
            Montant TTC 1,50 €
        """.trimIndent()

        val payment = LedgerBillParser.parsePayment(receipt)
        assertTrue(payment.hasPrintedTotal)
        assertEquals("EUR", payment.primaryCurrency)
        assertEquals(listOf(BillMoneyAmount("EUR", 150L)), payment.totals)
    }
}
