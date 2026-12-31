package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.BillMoneyAmount
import com.josephlteif.pocketledger.shared.BillPaymentSummary
import com.josephlteif.pocketledger.shared.LedgerBillParser as SharedBillParser
import com.josephlteif.pocketledger.shared.LedgerMoney
import java.util.Locale
import java.util.UUID

data class BillLineItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val quantity: Int = 1,
    val unitPriceText: String = "",
    val lineTotalText: String = "",
    val lineTotalOverrideText: String? = null,
    val isSelected: Boolean = true,
) {
    fun totalMinor(currency: String): Long? = SharedBillParser.calculateLineTotal(
        quantity = quantity.coerceAtLeast(1),
        unitPriceMinorUnits = LedgerMoney.parseMinorUnits(normalizeNumber(unitPriceText), currency),
        lineTotalMinorUnits = LedgerMoney.parseMinorUnits(normalizeNumber(lineTotalText), currency),
        lineTotalOverrideMinorUnits = lineTotalOverrideText?.let { parseLocalizedMinor(it, currency) },
        preferLineTotal = lineTotalOverrideText != null,
    )

    private fun normalizeNumber(raw: String): String =
        raw.trim().replace(",", "").replace(" ", "")
}

internal fun resolveBillTotalMinor(
    billTotalOverrideText: String?,
    hasPrintedTotal: Boolean,
    printedTotalMinor: Long?,
    selectedItemsTotalMinor: Long,
    currency: String,
): Long? {
    if (billTotalOverrideText != null) {
        val parsed = parseLocalizedMinor(billTotalOverrideText, currency)
        return parsed?.takeIf { it > 0L }
    }
    if (hasPrintedTotal && printedTotalMinor != null && printedTotalMinor > 0L) {
        return printedTotalMinor
    }
    return selectedItemsTotalMinor.takeIf { it > 0L }
}

object LedgerBillParser {
    fun parsePayment(text: String): BillPaymentSummary = SharedBillParser.parsePayment(text)

    fun parseItems(text: String, currency: String): List<BillLineItem> =
        SharedBillParser.parseItems(text, currency).map { item ->
            BillLineItem(
                name = item.name,
                quantity = item.quantity,
                unitPriceText = item.unitPriceMinorUnits?.let { formatPlainAmount(it, currency) } ?: "",
                lineTotalText = formatPlainAmount(item.lineTotalMinorUnits, currency),
                isSelected = true,
            )
        }

    internal fun parseAmount(raw: String, currency: String): BillMoneyAmount? =
        SharedBillParser.parseAmount(raw, currency)

    private fun formatPlainAmount(minorUnits: Long, currency: String): String =
        if (currency == "LBP") minorUnits.toString()
        else String.format(Locale.US, "%.2f", minorUnits / 100.0)
}
