package com.josephlteif.pocketledger.shared

data class StatementColumnMapping(
    val dateIndex: Int? = null,
    val descriptionIndex: Int? = null,
    val amountIndex: Int? = null,
    val debitIndex: Int? = null,
    val creditIndex: Int? = null,
    val currencyIndex: Int? = null,
    val categoryIndex: Int? = null,
    val typeIndex: Int? = null,
    val accountIndex: Int? = null,
)

data class StatementColumnHeaders(
    val date: String?,
    val note: String?,
    val amount: String?,
    val debit: String?,
    val credit: String?,
    val currency: String?,
    val category: String?,
    val type: String?,
    val account: String?,
)

data class ParsedStatementRow(
    val rowNumber: Int,
    val rawValues: List<String>,
    val date: CalendarDate?,
    val amountMinorUnits: Long?,
    val isExpense: Boolean?,
    val currency: String,
    val description: String,
    val category: String?,
    val error: String?,
    val isDuplicate: Boolean,
)

data class StatementPreview(
    val delimiter: String,
    val headers: List<String>,
    val rows: List<List<String>>,
    val rowNumbers: List<Int>,
    val mapping: StatementColumnMapping,
    val parsedRows: List<ParsedStatementRow>,
)

object LedgerStatementImport {
    private val delimiters = listOf(',', ';', '\t')
    private val supportedCurrencies = setOf("USD", "EUR", "LBP")

    fun parseCsv(
        content: String,
        defaultCurrency: String = "USD",
        defaultIsExpense: Boolean = true,
    ): StatementPreview {
        val text = content.removePrefix("\uFEFF")
        val delimiter = detectDelimiter(text)
        val records = CsvReader(text, delimiter).read().filterNot { row ->
            row.values.all { it.isBlank() }
        }
        if (records.isEmpty()) return emptyPreview(delimiter)
        val headers = normalizeHeaders(records.first().values)
        val data = records.drop(1)
        val rows = data.map { normalizeRowWidth(it.values, headers.size) }
        val rowNumbers = data.map { it.number }
        val mapping = inferColumns(headers)
        return StatementPreview(
            delimiter.toString(), headers, rows, rowNumbers, mapping,
            parseRows(rows, mapping, defaultCurrency, defaultIsExpense, rowNumbers),
        )
    }

    fun inferColumns(headers: List<String>): StatementColumnMapping {
        val debit = findHeader(headers, setOf("debit", "withdrawal", "outflow", "debitamount"), setOf("debit", "withdrawal", "outflow"))
        val credit = findHeader(headers, setOf("credit", "deposit", "inflow", "creditamount"), setOf("credit", "deposit", "inflow"))
        val amount = findAmountHeader(headers)
        return StatementColumnMapping(
            dateIndex = findHeader(headers, setOf("date", "transactiondate", "posteddate", "valuedate", "timestamp"), setOf("date", "posted", "created", "timestamp")),
            descriptionIndex = findHeader(headers, setOf("description", "note", "memo", "merchant", "payee", "title", "details", "narrative"), setOf("description", "memo", "merchant", "payee", "narrative")),
            amountIndex = amount,
            debitIndex = debit,
            creditIndex = credit,
            currencyIndex = findHeader(headers, setOf("currency", "currencycode", "ccy", "curr"), setOf("currency", "currencycode")),
            categoryIndex = findHeader(headers, setOf("category", "subcategory", "group", "tag"), setOf("category", "subcategory")),
            typeIndex = findHeader(headers, setOf("type", "kind", "direction", "flow", "transactiontype"), setOf("transactiontype", "recordtype", "direction", "flow")),
            accountIndex = findHeader(headers, setOf("account", "wallet", "card", "sourceaccount"), setOf("account", "wallet", "card")),
        )
    }

    fun inferColumnHeaders(headers: List<String>): StatementColumnHeaders {
        val mapping = inferColumns(headers)
        return StatementColumnHeaders(
            headerAt(headers, mapping.dateIndex), headerAt(headers, mapping.descriptionIndex),
            headerAt(headers, mapping.amountIndex), headerAt(headers, mapping.debitIndex),
            headerAt(headers, mapping.creditIndex), headerAt(headers, mapping.currencyIndex),
            headerAt(headers, mapping.categoryIndex), headerAt(headers, mapping.typeIndex),
            headerAt(headers, mapping.accountIndex),
        )
    }

    fun parseRows(
        rows: List<List<String>>,
        mapping: StatementColumnMapping,
        defaultCurrency: String = "USD",
        defaultIsExpense: Boolean = true,
        rowNumbers: List<Int> = emptyList(),
    ): List<ParsedStatementRow> {
        val seen = mutableSetOf<String>()
        return rows.mapIndexedNotNull { index, row ->
            if (row.all { it.isBlank() }) return@mapIndexedNotNull null
            parseRow(rowNumbers.getOrNull(index) ?: index + 2, row, mapping, defaultCurrency, defaultIsExpense, seen)
        }
    }

    fun parseDate(raw: String): CalendarDate? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        value.toDoubleOrNull()?.let { serial ->
            if (serial in 20_000.0..80_000.0) return dateFromEpochDay(serial.toLong() - 25_569L)
        }
        val date = value.substringBefore('T').substringBefore(' ')
        val parts = date.split('/', '-', '.')
        if (parts.size != 3) return null
        return dateFromParts(parts)
    }

    fun parseAmountMinor(raw: String, currency: String): Long? = parseMoney(raw, currency)?.minorUnits

    private fun emptyPreview(delimiter: Char) = StatementPreview(
        delimiter.toString(), emptyList(), emptyList(), emptyList(), StatementColumnMapping(), emptyList(),
    )

    private fun parseRow(
        rowNumber: Int,
        row: List<String>,
        mapping: StatementColumnMapping,
        defaultCurrency: String,
        defaultIsExpense: Boolean,
        seen: MutableSet<String>,
    ): ParsedStatementRow {
        val currency = resolvedCurrency(cell(row, mapping.currencyIndex), defaultCurrency)
        val amount = resolveAmount(row, mapping, currency, defaultIsExpense)
        val rawDate = cell(row, mapping.dateIndex)
        val date = rawDate.takeIf { it.isNotEmpty() }?.let { parseDate(it) }
        val dateError = if (mapping.dateIndex != null && date == null) "Unrecognized date: '$rawDate'." else null
        val duplicate = !seen.add(row.joinToString("\u0000") { it.trim().lowercase() })
        val description = cell(row, mapping.descriptionIndex)
        val category = cell(row, mapping.categoryIndex).ifEmpty { null }
        return ParsedStatementRow(
            rowNumber, row, date, amount?.amountMinorUnits, amount?.isExpense, currency,
            description, category, amount?.error ?: dateError, duplicate,
        )
    }

    private fun resolveAmount(
        row: List<String>,
        mapping: StatementColumnMapping,
        currency: String,
        defaultIsExpense: Boolean,
    ): AmountResolution {
        val debit = cell(row, mapping.debitIndex)
        val credit = cell(row, mapping.creditIndex)
        if (debit.isNotEmpty() || credit.isNotEmpty()) {
            return resolveDebitCredit(row, mapping, currency, defaultIsExpense, debit, credit)
        }
        val raw = cell(row, mapping.amountIndex)
        val parsed = parseMoney(raw, currency) ?: return AmountResolution.error("Invalid amount: '$raw'.")
        return resolvedAmount(parsed, cell(row, mapping.typeIndex), null, defaultIsExpense)
    }

    private fun resolveDebitCredit(
        row: List<String>,
        mapping: StatementColumnMapping,
        currency: String,
        defaultIsExpense: Boolean,
        debit: String,
        credit: String,
    ): AmountResolution {
        val debitMoney = debit.takeIf { it.isNotEmpty() }?.let { parseMoney(it, currency) }
        val creditMoney = credit.takeIf { it.isNotEmpty() }?.let { parseMoney(it, currency) }
        if (debit.isNotEmpty() && debitMoney == null) return AmountResolution.error("Invalid amount: '$debit'.")
        if (credit.isNotEmpty() && creditMoney == null) return AmountResolution.error("Invalid amount: '$credit'.")
        if (debitMoney?.minorUnits?.let { it != 0L } == true && creditMoney?.minorUnits?.let { it != 0L } == true) {
            return AmountResolution.error("Both debit and credit amounts are set.")
        }
        val selected = debitMoney?.takeIf { it.minorUnits != 0L }?.let { it to true }
            ?: creditMoney?.takeIf { it.minorUnits != 0L }?.let { it to false }
        if (selected == null) return resolveFallbackAmount(row, mapping, currency, defaultIsExpense)
        return resolvedAmount(selected.first, cell(row, mapping.typeIndex), selected.second, defaultIsExpense)
    }

    private fun resolveFallbackAmount(
        row: List<String>,
        mapping: StatementColumnMapping,
        currency: String,
        defaultIsExpense: Boolean,
    ): AmountResolution {
        val raw = cell(row, mapping.amountIndex)
        val parsed = parseMoney(raw, currency) ?: return AmountResolution.error("Invalid amount: '$raw'.")
        return resolvedAmount(parsed, cell(row, mapping.typeIndex), null, defaultIsExpense)
    }

    private fun resolvedAmount(
        money: ParsedMoney,
        type: String,
        columnExpense: Boolean?,
        defaultIsExpense: Boolean,
    ): AmountResolution {
        if (money.minorUnits == 0L) return AmountResolution.error("Amount must be non-zero.")
        if (money.minorUnits == Long.MIN_VALUE) return AmountResolution.error("Amount is too large.")
        val explicitType = expenseType(type)
        val expense = explicitType ?: columnExpense ?: when (money.sign) {
            '-' -> true
            '+' -> false
            else -> defaultIsExpense
        }
        return AmountResolution(kotlin.math.abs(money.minorUnits), expense, null)
    }

    private fun parseMoney(raw: String, currency: String): ParsedMoney? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val parenthesized = trimmed.startsWith('(') && trimmed.endsWith(')')
        val unwrapped = if (parenthesized) trimmed.drop(1).dropLast(1).trim() else trimmed
        val clean = removeCurrency(unwrapped)
        val sign = clean.firstOrNull()?.takeIf { it == '-' || it == '+' || it == '\u2212' }
        val negative = parenthesized || sign == '-' || sign == '\u2212'
        val unsigned = clean.removePrefix("-").removePrefix("+").removePrefix("\u2212")
        val normalized = normalizeAmountSeparators(unsigned, currency)
        val signed = if (negative) "-$normalized" else normalized
        val minor = LedgerMoney.parseMinorUnits(signed, currency) ?: return null
        return ParsedMoney(minor, sign ?: if (parenthesized) '-' else null)
    }

    private fun removeCurrency(value: String): String = value
        .replace("USD", "", ignoreCase = true)
        .replace("EUR", "", ignoreCase = true)
        .replace("LBP", "", ignoreCase = true)
        .filterNot { it.isWhitespace() || it == '\u00A0' || it == '\u202F' || it == '$' || it == '\u20AC' }

    private fun normalizeAmountSeparators(value: String, currency: String): String {
        val dot = value.lastIndexOf('.')
        val comma = value.lastIndexOf(',')
        if (dot >= 0 && comma >= 0) {
            return if (dot > comma) value.replace(",", "") else value.replace(".", "").replace(',', '.')
        }
        if (comma < 0) return value
        val decimalComma = currency != "LBP" && value.length - comma - 1 in 1..2
        return if (decimalComma) value.replace(',', '.') else value.replace(",", "")
    }

    private fun expenseType(raw: String): Boolean? = when (raw.trim().lowercase()) {
        "income", "credit", "deposit", "in", "salary", "refund" -> false
        "expense", "debit", "withdrawal", "out", "purchase", "payment" -> true
        else -> null
    }

    private fun resolvedCurrency(raw: String, defaultCurrency: String): String {
        val fallback = defaultCurrency.uppercase().takeIf { it in supportedCurrencies } ?: "USD"
        return raw.trim().uppercase().takeIf { it in supportedCurrencies } ?: fallback
    }

    private fun dateFromParts(parts: List<String>): CalendarDate? {
        val first = parts[0].toIntOrNull() ?: return null
        val second = parts[1].toIntOrNull() ?: return null
        val third = parts[2].toIntOrNull() ?: return null
        val year = when {
            first >= 1000 -> first
            third < 70 -> 2000 + third
            third < 100 -> 1900 + third
            else -> third
        }
        val month = if (first >= 1000 || first > 12) second else first
        val day = if (first >= 1000) third else if (first > 12) first else second
        return CalendarDate(year, month, day).takeIf(::isValidDate)
    }

    private fun isValidDate(date: CalendarDate): Boolean {
        if (date.year < 1 || date.month !in 1..12) return false
        val leap = date.year % 4 == 0 && (date.year % 100 != 0 || date.year % 400 == 0)
        val days = when (date.month) {
            2 -> if (leap) 29 else 28
            4, 6, 9, 11 -> 30
            else -> 31
        }
        return date.day in 1..days
    }

    private fun dateFromEpochDay(epochDay: Long): CalendarDate? {
        val z = epochDay + 719_468L
        val era = z / 146_097L
        val dayOfEra = (z - era * 146_097L).toInt()
        val yearOfEra = (dayOfEra - dayOfEra / 1_460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365
        val year = yearOfEra + (era * 400L).toInt()
        val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
        val monthPrime = (5 * dayOfYear + 2) / 153
        val day = dayOfYear - (153 * monthPrime + 2) / 5 + 1
        val month = monthPrime + if (monthPrime < 10) 3 else -9
        return CalendarDate(year + if (month <= 2) 1 else 0, month, day)
    }

    private fun findAmountHeader(headers: List<String>): Int? {
        val candidates = headers.map(::normalizeHeader)
        return candidates.indexOfFirst { it in setOf("amount", "money", "value", "total", "price", "sum", "transactionamount") }
            .takeIf { it >= 0 }
            ?: candidates.indexOfFirst { candidate ->
                candidate.contains("amount") && listOf("debit", "credit", "outflow", "inflow").none(candidate::contains)
            }.takeIf { it >= 0 }
    }

    private fun findHeader(headers: List<String>, exact: Set<String>, partial: Set<String>): Int? {
        val normalized = headers.map(::normalizeHeader)
        return normalized.indexOfFirst { it in exact }.takeIf { it >= 0 }
            ?: normalized.indexOfFirst { header -> partial.any(header::contains) }.takeIf { it >= 0 }
    }

    private fun normalizeHeader(value: String): String = value.lowercase().filter { it.isLetterOrDigit() }

    private fun headerAt(headers: List<String>, index: Int?): String? {
        if (index == null || index !in headers.indices) return null
        return headers[index]
    }

    private fun detectDelimiter(text: String): Char = delimiters.maxByOrNull { delimiterScore(CsvReader(text, it).read()) } ?: ','

    private fun delimiterScore(records: List<IndexedRow>): Int {
        val widths = records.filterNot { row -> row.values.all { it.isBlank() } }.take(20).map { it.values.size }
        val widest = widths.maxOrNull() ?: 1
        return widest * 100 + widths.count { it == widest }
    }

    private fun normalizeHeaders(row: List<String>): List<String> = row.mapIndexed { index, cell ->
        cell.trim().ifEmpty { "Column ${index + 1}" }
    }

    private fun normalizeRowWidth(row: List<String>, width: Int): List<String> = when {
        row.size >= width -> row.take(width)
        else -> row + List(width - row.size) { "" }
    }

    private fun cell(row: List<String>, index: Int?): String {
        if (index == null || index !in row.indices) return ""
        return row[index].trim()
    }

    private data class IndexedRow(val number: Int, val values: List<String>)
    private data class ParsedMoney(val minorUnits: Long, val sign: Char?)
    private data class AmountResolution(val amountMinorUnits: Long?, val isExpense: Boolean?, val error: String?) {
        companion object {
            fun error(message: String) = AmountResolution(null, null, message)
        }
    }

    private class CsvReader(private val text: String, private val delimiter: Char) {
        private val records = mutableListOf<IndexedRow>()
        private val row = mutableListOf<String>()
        private val field = StringBuilder()
        private var quoted = false
        private var index = 0
        private var lineNumber = 1
        private var recordStart = 1

        fun read(): List<IndexedRow> {
            while (index < text.length) {
                if (quoted) consumeQuoted() else consumeUnquoted()
            }
            if (field.isNotEmpty() || row.isNotEmpty()) finishRecord()
            return records
        }

        private fun consumeQuoted() {
            val char = text[index]
            if (char == '"' && text.getOrNull(index + 1) == '"') {
                field.append('"')
                index += 2
            } else if (char == '"') {
                quoted = false
                index++
            } else {
                if (char == '\n' || (char == '\r' && text.getOrNull(index + 1) != '\n')) lineNumber++
                field.append(char); index++
            }
        }

        private fun consumeUnquoted() {
            val char = text[index]
            when {
                char == '"' && field.isEmpty() -> {
                    quoted = true
                    index++
                }
                char == delimiter -> {
                    finishField()
                    index++
                }
                char == '\r' || char == '\n' -> finishLine(char)
                else -> {
                    field.append(char)
                    index++
                }
            }
        }

        private fun finishLine(char: Char) {
            finishRecord()
            lineNumber++
            recordStart = lineNumber
            index += if (char == '\r' && text.getOrNull(index + 1) == '\n') 2 else 1
        }

        private fun finishRecord() {
            finishField()
            records += IndexedRow(recordStart, row.toList())
            row.clear()
        }

        private fun finishField() {
            row += field.toString()
            field.clear()
        }
    }
}
