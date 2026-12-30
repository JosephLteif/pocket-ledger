package com.josephlteif.pocketledger.shared

import kotlin.math.abs
import kotlin.math.min

data class BillTextFragment(
    val text: String,
    val minX: Double,
    val midY: Double,
    val height: Double,
)

data class BillMoneyAmount(
    val currency: String,
    val minorUnits: Long,
)

data class BillPaymentSummary(
    val totals: List<BillMoneyAmount>,
    val currencies: List<String>,
    val hasPrintedTotal: Boolean,
) {
    val primaryCurrency: String get() = currencies.firstOrNull() ?: "USD"
}

data class BillItemSuggestion(
    val name: String,
    val lineTotal: String,
)

data class ParsedBillLineItem(
    val name: String,
    val quantity: Int,
    val unitPriceMinorUnits: Long?,
    val lineTotalMinorUnits: Long,
)

private data class NumberToken(val start: Int, val endExclusive: Int, val value: String)
private data class SummaryCandidate(val text: String, val baseRank: Int)

object LedgerBillParser {
    private val allCurrencies = listOf("USD", "LBP", "EUR")
    private const val PAYABLE_LABELS =
        """amount\s+(?:due|payable)|total\s+(?:due|payable|ttc|à\s+payer|général)|grand\s+total|(?:net|montant)\s+à\s+payer|montant\s+ttc|net\s+payable|balance\s+due|المبلغ\s+(?:المستحق|الإجمالي|الاجمالي)|(?:الإجمالي|الاجمالي|المجموع)\s+(?:النهائي|الكلي|المستحق)"""
    private val numberRegex =
        Regex("""(?<![\p{L}\d])(?:[-+−][ \t]*)?(?:[0-9]{1,3}(?:[ \u00A0\u202F\u2009][0-9]{3})+|[0-9]+)(?:[.,٫٬][0-9]+)*(?![\p{L}\d])""")
    private val currencyRegex =
        Regex("""(?i)(?<!\p{L})(?:USD|EUR|EUROS?|LBP|L\.?L\.?|US\$|دولار|ل\s*\.?\s*ل\.?|ليرة لبنانية)(?!\p{L})|[\$€]""")
    private val totalRegex =
        Regex("""(?i)^(?:$PAYABLE_LABELS|total|الإجمالي|الاجمالي|المجموع)(?!\p{L})\s*[:=]?\s*""")
    private val payablePrefixRegex = Regex("""(?i)^(?:$PAYABLE_LABELS)""")
    private val metadataRegex =
        Regex("""(?i)^(?:sub\s*total|sous[ -]total|tax|vat|tva|discount|remise|change(?:\s+due)?|monnaie|cash(?:\s+(?:tendered|received))?|espèces|(?:credit|debit)(?:\s+card)?|visa|mastercard|card|payment|balance|équivalent|equivalent|contre[ -]valeur|الضريبة|ضريبة|خصم|الحسم|الباقي|نقداً?|المقابل|يعادل|المجموع الفرعي)(?!\p{L})\s*[:=]?\s*""")
    private val referenceRegex =
        Regex("""(?i)^(?:tel\.?|phone|mobile|fax|date|time|invoice|receipt|facture|cashier|reference|terminal|auth|transaction|order)(?:\s*(?:[:#]|n[°ºo]\.?\s*\d)|\s*\d)|\b\d{1,4}[/.-]\d{1,4}[/.-]\d{1,4}\b|\b\d{1,2}:\d{2}\b""")
    private val quantityRegex =
        Regex("""(?i)(?<![\p{L}\d])(?:([1-9]\d?)\s*[x×](?!\p{L})|[x×]\s*([1-9]\d?)(?![\p{L}\d]))""")
    private val arabicThousandsRegex = Regex("""٬(?=[0-9]{3}(?:[.,٫٬]|$))""")
    private val asciiDecimalRegex = Regex("""^[0-9]+(?:\.[0-9]+)?$""")

    fun orderedText(fragments: List<BillTextFragment>): String {
        val sorted = fragments.sortedWith(compareByDescending<BillTextFragment> { it.midY }.thenBy { it.minX })
        val rows = mutableListOf<MutableList<BillTextFragment>>()
        for (fragment in sorted) {
            val anchor = rows.lastOrNull()?.firstOrNull()
            if (anchor != null && abs(anchor.midY - fragment.midY) <= min(anchor.height, fragment.height) / 2.0) {
                rows.last().add(fragment)
            } else {
                rows.add(mutableListOf(fragment))
            }
        }
        return rows.joinToString("\n") { formatRow(it) }
    }

    fun parsePayment(text: String): BillPaymentSummary {
        val lines = cleanedLines(text)
        val itemCurrencies = lines
            .filter { !isMetadata(it) && numbersIn(withoutCurrencies(it)).isNotEmpty() }
            .flatMap(::currenciesIn)
            .toSet()
        val summaries = extractSummaries(lines)
        val inferred = summaries.flatMap { currenciesIn(it.text) }.toSet().ifEmpty { itemCurrencies }
        val (totals, preferredRank) = rankSummaryTotals(summaries, inferred)
        val detected = if (totals.isEmpty()) inferred else totals.map { it.currency }.toSet()
        return BillPaymentSummary(
            totals = totals,
            currencies = allCurrencies.filter { it in detected },
            hasPrintedTotal = preferredRank > 0,
        )
    }

    fun parseItems(
        text: String,
        currency: String,
        suggestions: List<BillItemSuggestion> = emptyList(),
    ): List<ParsedBillLineItem> {
        val lines = cleanedLines(text)
        return lines.mapIndexedNotNull { index, line ->
            parseItemLine(line, currency) ?: recoverWrappedItem(lines, index, currency, suggestions)
        }
    }

    fun canRecoverWrappedItems(text: String): Boolean {
        val lines = cleanedLines(text)
        return (0 until lines.lastIndex).any { i -> isWrappedItem(lines[i], lines[i + 1]) }
    }

    fun parseAmount(raw: String, currency: String): BillMoneyAmount? {
        val compact = raw.filter { !it.isWhitespace() }
        val value = arabicThousandsRegex.replace(compact, "")
        val normalized = normalizeNumberString(value, currency) ?: return null
        if (!asciiDecimalRegex.matches(normalized)) return null
        val minorUnits = LedgerMoney.parseMinorUnits(normalized, currency) ?: return null
        return if (minorUnits > 0L) BillMoneyAmount(currency, minorUnits) else null
    }

    fun calculateLineTotal(
        quantity: Int,
        unitPriceMinorUnits: Long?,
        lineTotalMinorUnits: Long?,
        lineTotalOverrideMinorUnits: Long?,
        preferLineTotal: Boolean,
    ): Long? {
        if (lineTotalOverrideMinorUnits != null) {
            return lineTotalOverrideMinorUnits.takeIf { it > 0L }
        }
        if (preferLineTotal && lineTotalMinorUnits != null && lineTotalMinorUnits > 0L) {
            return lineTotalMinorUnits
        }
        if (unitPriceMinorUnits != null && unitPriceMinorUnits > 0L) {
            val qty = maxOf(quantity, 1).toLong()
            return if (unitPriceMinorUnits <= Long.MAX_VALUE / qty) unitPriceMinorUnits * qty else null
        }
        return lineTotalMinorUnits?.takeIf { it > 0L }
    }

    private fun formatRow(row: List<BillTextFragment>): String {
        val columns = row.sortedBy { it.minX }.map { it.text }
        val shouldReverse = columns.size > 1 &&
            isAmountOnly(cleanLine(columns.first())) &&
            containsArabic(withoutCurrencies(columns.last()))
        return (if (shouldReverse) columns.reversed() else columns).joinToString("\t")
    }

    private fun extractSummaries(lines: List<String>): List<SummaryCandidate> =
        lines.mapIndexedNotNull { index, line ->
            val label = totalRegex.find(line) ?: return@mapIndexedNotNull null
            var amountText = line.substring(label.range.last + 1)
            if (index + 1 < lines.size &&
                numbersIn(withoutCurrencies(amountText)).isEmpty() &&
                isAmountOnly(amountText) &&
                isAmountOnly(lines[index + 1])
            ) {
                amountText += "\t" + lines[index + 1]
            }
            if (!isAmountOnly(amountText)) return@mapIndexedNotNull null
            val isPayable = payablePrefixRegex.containsMatchIn(label.value)
            SummaryCandidate(amountText, if (isPayable) 2 else 0)
        }

    private fun rankSummaryTotals(
        summaries: List<SummaryCandidate>,
        inferred: Set<String>,
    ): Pair<List<BillMoneyAmount>, Int> {
        val totals = mutableListOf<BillMoneyAmount>()
        var preferredRank = 0
        for (summary in summaries) {
            val values = numbersIn(withoutCurrencies(summary.text))
            if (values.isEmpty()) continue
            val markers = currenciesIn(summary.text)
            val rank = summary.baseRank + if (markers.isEmpty()) 1 else 2
            if (rank < preferredRank) continue
            if (rank > preferredRank) {
                preferredRank = rank
                totals.clear()
            }
            if ('(' in summary.text) continue
            for (candidate in extractSummaryCandidates(values, markers, inferred)) {
                if (candidate !in totals) totals += candidate
            }
        }
        return totals to preferredRank
    }

    private fun extractSummaryCandidates(
        values: List<NumberToken>,
        markers: List<String>,
        inferred: Set<String>,
    ): List<BillMoneyAmount> {
        if (markers.toSet().size > 1 && values.size == markers.size) {
            val matched = values.zip(markers).mapNotNull { (v, c) -> parseAmount(v.value, c) }
            return if (matched.size == markers.size) matched else emptyList()
        }
        if (values.size != 1) return emptyList()
        val value = values.first().value
        val chosen = markers.firstOrNull() ?: inferred.singleOrNull()
        return when {
            chosen != null -> listOfNotNull(parseAmount(value, chosen))
            inferred.isEmpty() -> allCurrencies.mapNotNull { parseAmount(value, it) }
            else -> emptyList()
        }
    }

    private fun recoverWrappedItem(
        lines: List<String>,
        index: Int,
        currency: String,
        suggestions: List<BillItemSuggestion>,
    ): ParsedBillLineItem? {
        if (suggestions.isEmpty() || index + 1 >= lines.size) return null
        val nameLine = lines[index]
        val priceLine = lines[index + 1]
        if (!isWrappedItem(nameLine, priceLine)) return null
        val recovered = parseItemLine("$nameLine\t$priceLine", currency) ?: return null
        val matchesSuggestion = suggestions.any { suggestion ->
            foldName(suggestion.name) == foldName(recovered.name) &&
                parseAmount(cleanLine(suggestion.lineTotal), currency)?.minorUnits == recovered.lineTotalMinorUnits
        }
        return if (matchesSuggestion) recovered else null
    }

    private fun parseItemLine(original: String, currency: String): ParsedBillLineItem? {
        if (isMetadata(original) || currenciesIn(original).any { it != currency }) return null
        val (lineWithoutQty, explicitQty) = stripExplicitQuantity(withoutCurrencies(original).trim())
        val tokens = numbersIn(lineWithoutQty)
        val last = tokens.lastOrNull() ?: return null
        val total = parseAmount(last.value, currency) ?: return null
        if (!lineWithoutQty.substring(last.endExclusive).all { it.isWhitespace() || it == '.' || it == '*' }) {
            return null
        }

        val (quantity, unitPrice, removed) = resolveQuantityAndUnitPrice(lineWithoutQty, tokens, explicitQty, total, currency)
        val name = buildItemName(lineWithoutQty, removed)
        if (!name.any { it.isLetter() }) return null
        return ParsedBillLineItem(
            name = name,
            quantity = quantity,
            unitPriceMinorUnits = unitPrice,
            lineTotalMinorUnits = total.minorUnits,
        )
    }

    private fun stripExplicitQuantity(input: String): Pair<String, Int?> {
        val match = quantityRegex.find(input) ?: return input to null
        val qty = (match.groupValues[1].ifEmpty { match.groupValues[2] }).toIntOrNull() ?: 1
        val cleaned = input.replaceRange(match.range, " ").trim()
        return cleaned to qty
    }

    private fun resolveQuantityAndUnitPrice(
        line: String,
        tokens: List<NumberToken>,
        explicitQty: Int?,
        total: BillMoneyAmount,
        currency: String,
    ): Triple<Int, Long?, List<NumberToken>> {
        var quantity = explicitQty ?: 1
        var unitPrice: Long? = null
        val removed = mutableListOf(tokens.last())
        if (tokens.size >= 2) {
            val unit = tokens[tokens.size - 2]
            val gap = line.substring(unit.endExclusive, tokens.last().start)
            val unitAmount = if (gap.all { it.isWhitespace() }) parseAmount(unit.value, currency) else null
            if (unitAmount != null) {
                if (tokens.size >= 3 && explicitQty == null) {
                    val first = tokens[tokens.size - 3]
                    val count = first.value.toIntOrNull()
                    if (count != null && count in 1..99 &&
                        total.minorUnits % count == 0L &&
                        total.minorUnits / count == unitAmount.minorUnits
                    ) {
                        quantity = count
                        removed.add(first)
                    }
                }
                if (quantity > 1 || unitAmount.minorUnits == total.minorUnits) {
                    unitPrice = unitAmount.minorUnits
                    removed.add(unit)
                }
            }
        }
        if (unitPrice == null && total.minorUnits % quantity == 0L) {
            unitPrice = total.minorUnits / quantity
        }
        return Triple(quantity, unitPrice, removed)
    }

    private fun buildItemName(line: String, removed: List<NumberToken>): String {
        var text = line
        for (token in removed.sortedByDescending { it.start }) {
            text = text.replaceRange(token.start, token.endExclusive, " ")
        }
        return text
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .trim { isTrimPunctuation(it) }
    }

    private fun normalizeNumberString(value: String, currency: String): String? {
        val fractionDigits = if (currency == "LBP") 0 else 2
        val arabicDecimal = value.indexOf('٫')
        if (arabicDecimal >= 0) {
            val whole = value.substring(0, arabicDecimal).replace(",", "")
            val frac = value.substring(arabicDecimal + 1)
            return if (fractionDigits == 0 && frac.all { it == '0' }) whole else "$whole.$frac"
        }
        val sepIndex = value.indexOfLast { it == '.' || it == ',' }
        if (sepIndex < 0) return value
        val groups = value.split('.', ',')
        val suffix = value.substring(sepIndex + 1)
        if (suffix.isEmpty()) return null
        return if (suffix.length in 1..2) {
            if (fractionDigits == 0 && !suffix.all { it == '0' }) return null
            val whole = groups.dropLast(1)
            if (!whole.drop(1).all { it.length == 3 }) return null
            if (fractionDigits == 0) whole.joinToString("") else "${whole.joinToString("")}.$suffix"
        } else {
            if (!groups.drop(1).all { it.length == 3 }) return null
            groups.joinToString("")
        }
    }

    private fun isWrappedItem(name: String, price: String): Boolean =
        name.any { it.isLetter() } &&
            !isMetadata(name) &&
            isAmountOnly(price) &&
            numbersIn(withoutCurrencies(price)).isNotEmpty()

    private fun isMetadata(line: String): Boolean {
        if (referenceRegex.containsMatchIn(line)) return true
        val stripped = withoutCurrencies(line).trim()
        return listOf(totalRegex, metadataRegex).any { regex ->
            val label = regex.find(stripped) ?: return@any false
            val suffix = stripped.substring(label.range.last + 1).replace("%", "")
            isAmountOnly(suffix)
        }
    }

    private fun isAmountOnly(text: String): Boolean {
        val stripped = withoutCurrencies(text)
        val remaining = numberRegex.replace(stripped, "")
        return remaining.all { it.isWhitespace() || it in ":=()-*" }
    }

    private fun cleanedLines(text: String): List<String> =
        text.lines().map(::cleanLine).filter { it.isNotEmpty() }

    private fun cleanLine(text: String): String =
        buildString(text.length) {
            for (ch in text) {
                when (ch) {
                    '\u200E', '\u200F' -> append(' ')
                    in '\u0660'..'\u0669' -> append('0' + (ch - '\u0660'))
                    in '\u06F0'..'\u06F9' -> append('0' + (ch - '\u06F0'))
                    else -> append(ch)
                }
            }
        }.trim()

    private fun numbersIn(text: String): List<NumberToken> =
        numberRegex.findAll(text).map { NumberToken(it.range.first, it.range.last + 1, it.value) }.toList()

    private fun currenciesIn(text: String): List<String> =
        currencyRegex.findAll(text).map { match ->
            when (match.value.uppercase()) {
                "€", "EUR", "EURO", "EUROS" -> "EUR"
                "$", "US$", "USD", "دولار" -> "USD"
                else -> "LBP"
            }
        }.toList()

    private fun withoutCurrencies(text: String): String = currencyRegex.replace(text, "\t")

    private fun containsArabic(text: String): Boolean =
        text.any { it in '\u0600'..'\u06FF' || it in '\u0750'..'\u077F' || it in '\u08A0'..'\u08FF' }

    private fun isTrimPunctuation(ch: Char): Boolean =
        ch in "!\"#\$%&'()*+,-./:;<=>?@[\\]^_`{|}~·•،؛"

    private fun foldName(name: String): String =
        name.lowercase().map { ch ->
            when (ch) {
                'á', 'à', 'â', 'ä', 'ã', 'å' -> 'a'
                'é', 'è', 'ê', 'ë' -> 'e'
                'í', 'ì', 'î', 'ï' -> 'i'
                'ó', 'ò', 'ô', 'ö', 'õ' -> 'o'
                'ú', 'ù', 'û', 'ü' -> 'u'
                'ç' -> 'c'
                'ñ' -> 'n'
                else -> ch
            }
        }.joinToString("")
}
