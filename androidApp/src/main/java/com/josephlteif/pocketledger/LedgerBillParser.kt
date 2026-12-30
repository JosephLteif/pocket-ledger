package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.LedgerMoney
import java.util.Locale
import java.util.UUID

data class BillMoneyAmount(val currency: String, val minorUnits: Long)

data class BillLineItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val quantity: Int = 1,
    val unitPriceText: String = "",
    val lineTotalText: String = "",
    val isSelected: Boolean = true,
) {
    fun totalMinor(currency: String): Long? {
        val qty = maxOf(quantity, 1).toLong()
        val unitMinor = LedgerMoney.parseMinorUnits(normalizeNumber(unitPriceText), currency)
        if (unitMinor != null && unitMinor > 0L) {
            return runCatching { Math.multiplyExact(unitMinor, qty) }.getOrNull()
        }
        val lineMinor = LedgerMoney.parseMinorUnits(normalizeNumber(lineTotalText), currency)
        return lineMinor?.takeIf { it > 0L }
    }

    private fun normalizeNumber(raw: String): String =
        raw.trim().replace(",", "").replace(" ", "")
}

data class BillPaymentSummary(
    val totals: List<BillMoneyAmount>,
    val currencies: List<String>,
    val hasPrintedTotal: Boolean,
) {
    val primaryCurrency: String get() = currencies.firstOrNull() ?: "USD"
}

object LedgerBillParser {
    private val allCurrencies = listOf("USD", "LBP", "EUR")
    private val numberRegex = Regex("""(?<![\p{L}\d])(?:[-+−][ \t]*)?(?:[0-9]{1,3}(?:[ \u00A0\u202F\u2009][0-9]{3})+|[0-9]+)(?:[.,٫٬][0-9]+)*(?![\p{L}\d])""")
    private val currencyRegex = Regex("""(?i)(?<!\p{L})(?:USD|EUR|EUROS?|LBP|L\.?L\.?|US\$|دولار|ل\s*\.?\s*ل\.?|ليرة لبنانية)(?!\p{L})|[\$€]""")
    private const val PAYABLE_LABELS = """amount\s+(?:due|payable)|total\s+(?:due|payable|ttc|à\s+payer|général)|grand\s+total|(?:net|montant)\s+à\s+payer|montant\s+ttc|net\s+payable|balance\s+due|المبلغ\s+(?:المستحق|الإجمالي|الاجمالي)|(?:الإجمالي|الاجمالي|المجموع)\s+(?:النهائي|الكلي|المستحق)"""
    private val totalRegex = Regex("""(?i)^(?:$PAYABLE_LABELS|total|الإجمالي|الاجمالي|المجموع)(?!\p{L})\s*[:=]?\s*""")
    private val payablePrefixRegex = Regex("""(?i)^(?:$PAYABLE_LABELS)""")
    private val metadataRegex = Regex("""(?i)^(?:sub\s*total|sous[ -]total|tax|vat|tva|discount|remise|change(?:\s+due)?|monnaie|cash(?:\s+(?:tendered|received))?|espèces|(?:credit|debit)(?:\s+card)?|visa|mastercard|card|payment|balance|équivalent|equivalent|contre[ -]valeur|الضريبة|ضريبة|خصم|الحسم|الباقي|نقداً?|المقابل|يعادل|المجموع الفرعي)(?!\p{L})\s*[:=]?\s*""")
    private val referenceRegex = Regex("""(?i)^(?:tel\.?|phone|mobile|fax|date|time|invoice|receipt|facture|cashier|reference|terminal|auth|transaction|order)(?:\s*(?:[:#]|n[°ºo]\.?\s*\d)|\s*\d)|\b\d{1,4}[/.-]\d{1,4}[/.-]\d{1,4}\b|\b\d{1,2}:\d{2}\b""")
    private val quantityRegex = Regex("""(?i)(?<![\p{L}\d])(?:([1-9]\d?)\s*[x×](?!\p{L})|[x×]\s*([1-9]\d?)(?![\p{L}\d]))""")

    fun parsePayment(text: String): BillPaymentSummary {
        val lines = text.lines().map(::cleanLine).filter { it.isNotEmpty() }
        val itemCurrencies = lines
            .filter { !isMetadata(it) && numbersIn(withoutCurrencies(it)).isNotEmpty() }
            .flatMap(::currenciesIn)
            .toSet()

        val summaries = lines.mapIndexedNotNull { idx, line ->
            val label = totalRegex.find(line) ?: return@mapIndexedNotNull null
            var amountText = line.substring(label.range.last + 1)
            if (idx + 1 < lines.size && numbersIn(withoutCurrencies(amountText)).isEmpty() &&
                isAmountOnly(amountText) && isAmountOnly(lines[idx + 1])
            ) {
                amountText += "\t" + lines[idx + 1]
            }
            if (!isAmountOnly(amountText)) return@mapIndexedNotNull null
            val isPayable = payablePrefixRegex.containsMatchIn(label.value)
            amountText to if (isPayable) 2 else 0
        }

        val printedCurrencies = summaries.flatMap { currenciesIn(it.first) }.toSet()
        val inferred = printedCurrencies.ifEmpty { itemCurrencies }
        val totals = mutableListOf<BillMoneyAmount>()
        var preferredRank = 0

        for ((amountText, baseRank) in summaries) {
            val values = numbersIn(withoutCurrencies(amountText))
            if (values.isEmpty()) continue
            val markers = currenciesIn(amountText)
            val rank = baseRank + if (markers.isEmpty()) 1 else 2
            if (rank < preferredRank) continue
            if (rank > preferredRank) {
                preferredRank = rank
                totals.clear()
            }
            if (amountText.contains("(")) continue
            extractSummaryCandidates(values, markers, inferred).forEach { c ->
                if (c !in totals) totals += c
            }
        }

        val detectedCurrencies = if (totals.isEmpty()) inferred else totals.map { it.currency }.toSet()
        return BillPaymentSummary(
            totals = totals,
            currencies = allCurrencies.filter { it in detectedCurrencies },
            hasPrintedTotal = preferredRank > 0,
        )
    }

    fun parseItems(text: String, currency: String): List<BillLineItem> {
        val lines = text.lines().map(::cleanLine).filter { it.isNotEmpty() }
        return lines.mapNotNull { line -> parseItemLine(line, currency) }
    }

    private fun parseItemLine(line: String, currency: String): BillLineItem? {
        if (isMetadata(line) || totalRegex.containsMatchIn(line) || referenceRegex.containsMatchIn(line)) return null
        val stripped = withoutCurrencies(line)
        val nums = numberRegex.findAll(stripped).toList()
        if (nums.isEmpty()) return null

        val lastMatch = nums.last()
        val parsedTotal = parseAmount(lastMatch.value, currency) ?: return null
        if (parsedTotal.minorUnits <= 0L) return null

        val beforeTotal = stripped.substring(0, lastMatch.range.first).trim()
        val qtyMatch = quantityRegex.find(beforeTotal)
        val quantity = qtyMatch?.let { m -> (m.groupValues[1].ifEmpty { m.groupValues[2] }).toIntOrNull() } ?: 1
        val nameRaw = if (qtyMatch != null) beforeTotal.removeRange(qtyMatch.range) else beforeTotal
        val name = nameRaw.trim(' ', '\t', '-', ':', '.', '*', '·')
        if (name.isEmpty() || name.none { it.isLetter() }) return null

        val formattedTotal = formatPlainAmount(parsedTotal.minorUnits, currency)
        return BillLineItem(
            name = name,
            quantity = quantity,
            lineTotalText = formattedTotal,
            isSelected = true,
        )
    }

    private fun extractSummaryCandidates(
        values: List<String>,
        markers: List<String>,
        inferred: Set<String>,
    ): List<BillMoneyAmount> {
        if (markers.toSet().size > 1 && values.size == markers.size) {
            val matched = values.zip(markers).mapNotNull { (v, c) -> parseAmount(v, c) }
            return if (matched.size == markers.size) matched else emptyList()
        }
        if (values.size != 1) return emptyList()
        val value = values.first()
        val chosenCurrency = markers.firstOrNull() ?: inferred.singleOrNull()
        return if (chosenCurrency != null) {
            listOfNotNull(parseAmount(value, chosenCurrency))
        } else if (inferred.isEmpty()) {
            allCurrencies.mapNotNull { parseAmount(value, it) }
        } else {
            emptyList()
        }
    }

    internal fun parseAmount(raw: String, currency: String): BillMoneyAmount? {
        val cleaned = raw.trim()
            .replace("\u00A0", "")
            .replace("\u202F", "")
            .replace("\u2009", "")
            .replace(" ", "")
            .replace("٫", ".")
            .replace("٬", ",")
            .replace("−", "-")
        if (cleaned.startsWith("-")) return null
        val normalized = normalizeSeparators(cleaned, currency)
        val minor = LedgerMoney.parseMinorUnits(normalized, currency) ?: return null
        return if (minor > 0L) BillMoneyAmount(currency, minor) else null
    }

    private fun normalizeSeparators(raw: String, currency: String): String {
        val digits = if (currency == "LBP") 0 else 2
        if (digits == 0) return raw.replace(",", "").replace(".", "")
        val lastDot = raw.lastIndexOf('.')
        val lastComma = raw.lastIndexOf(',')
        return when {
            lastComma > lastDot && raw.length - lastComma - 1 in 1..2 ->
                raw.replace(".", "").replace(',', '.')
            else -> raw.replace(",", "")
        }
    }

    private fun formatPlainAmount(minorUnits: Long, currency: String): String =
        if (currency == "LBP") minorUnits.toString()
        else String.format(Locale.US, "%.2f", minorUnits / 100.0)

    private fun cleanLine(line: String): String =
        line.replace('\u200E', ' ').replace('\u200F', ' ').trim()

    private fun isMetadata(line: String): Boolean = metadataRegex.containsMatchIn(line)

    private fun withoutCurrencies(text: String): String = currencyRegex.replace(text, " ")

    private fun numbersIn(text: String): List<String> = numberRegex.findAll(text).map { it.value }.toList()

    private fun isAmountOnly(text: String): Boolean {
        val stripped = withoutCurrencies(text)
        val withoutNumbers = numberRegex.replace(stripped, "")
        return withoutNumbers.all { it.isWhitespace() || it in setOf(':', '=', '-', '(', ')', '/', '|') }
    }

    private fun currenciesIn(text: String): List<String> =
        currencyRegex.findAll(text).mapNotNull { match ->
            val token = match.value.lowercase(Locale.ROOT).replace(" ", "")
            when {
                token.contains("usd") || token.contains("$") || token.contains("دولار") -> "USD"
                token.contains("eur") || token.contains("€") -> "EUR"
                token.contains("lbp") || token.contains("l.l") || token == "ll" || token.contains("ل") -> "LBP"
                else -> null
            }
        }.toList()
}
