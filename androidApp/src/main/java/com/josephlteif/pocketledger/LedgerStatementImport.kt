package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.LedgerMoney
import java.io.ByteArrayInputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs
import org.w3c.dom.Element

enum class ImportColumnField(val label: String) {
    DATE("Date"),
    AMOUNT("Amount"),
    NOTE("Note / Description"),
    TYPE("Type (Expense / Income)"),
    CATEGORY("Category"),
    ACCOUNT("Account"),
    CURRENCY("Currency"),
}

data class ParsedSpreadsheetTable(
    val name: String,
    val headers: List<String>,
    val rows: List<List<String>>,
)

data class StatementImportOptions(
    val mapping: Map<ImportColumnField, Int?>,
    val defaultAccountId: String?,
    val defaultCurrency: String = "USD",
    val defaultIsExpense: Boolean = true,
    val createMissingCategories: Boolean = true,
    val skipDuplicates: Boolean = true,
)

data class PreparedImportRow(
    val rowNumber: Int,
    val accountId: String?,
    val accountName: String,
    val currency: String,
    val amountMinor: Long,
    val isExpense: Boolean,
    val note: String,
    val categoryName: String?,
    val createdAtMillis: Long,
    val isDuplicate: Boolean,
    val error: String? = null,
)

data class StatementImportPreview(
    val validRows: List<PreparedImportRow>,
    val duplicateRows: List<PreparedImportRow>,
    val skippedRows: List<PreparedImportRow>,
    val missingCategoryNames: List<String>,
)

object LedgerStatementImport {
    private val supportedCurrencies = setOf("USD", "LBP", "EUR")
    private val dateFormats = listOf(
        DateTimeFormatter.ISO_LOCAL_DATE,
        DateTimeFormatter.ofPattern("yyyy/M/d"),
        DateTimeFormatter.ofPattern("M/d/yyyy"),
        DateTimeFormatter.ofPattern("d/M/yyyy"),
        DateTimeFormatter.ofPattern("d-M-yyyy"),
        DateTimeFormatter.ofPattern("M-d-yyyy"),
    )

    fun parseCsv(content: String, tableName: String = "CSV"): ParsedSpreadsheetTable {
        val cleaned = content.removePrefix("\uFEFF")
        val records = parseCsvRecords(cleaned).filter { row -> row.any { it.isNotBlank() } }
        if (records.isEmpty()) return ParsedSpreadsheetTable(tableName, emptyList(), emptyList())
        val headers = records.first().mapIndexed { idx, cell -> cell.trim().ifEmpty { "Column ${idx + 1}" } }
        val rows = records.drop(1).map { normalizeRowWidth(it, headers.size) }
        return ParsedSpreadsheetTable(tableName, headers, rows)
    }

    fun parseXlsx(bytes: ByteArray): List<ParsedSpreadsheetTable> {
        val entries = unzipEntries(bytes)
        val sharedStrings = entries["xl/sharedStrings.xml"]?.let(::parseSharedStrings).orEmpty()
        val sheetPaths = entries.keys.filter { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }.sorted()
        val sheetNames = entries["xl/workbook.xml"]?.let(::parseSheetNames).orEmpty()
        return sheetPaths.mapIndexedNotNull { index, path ->
            val xmlBytes = entries[path] ?: return@mapIndexedNotNull null
            val rawRows = parseWorksheetRows(xmlBytes, sharedStrings).filter { r -> r.any { it.isNotBlank() } }
            if (rawRows.isEmpty()) return@mapIndexedNotNull null
            val headers = rawRows.first().mapIndexed { i, c -> c.trim().ifEmpty { "Column ${i + 1}" } }
            val name = sheetNames.getOrNull(index) ?: "Sheet ${index + 1}"
            ParsedSpreadsheetTable(name, headers, rawRows.drop(1).map { normalizeRowWidth(it, headers.size) })
        }
    }

    fun guessMapping(headers: List<String>): Map<ImportColumnField, Int?> {
        val normalized = headers.map { it.trim().lowercase(Locale.ROOT) }
        return mapOf(
            ImportColumnField.DATE to findHeader(normalized, listOf("date", "day", "time", "posted", "created")),
            ImportColumnField.AMOUNT to findHeader(normalized, listOf("amount", "total", "value", "sum", "price", "debit", "credit")),
            ImportColumnField.NOTE to findHeader(normalized, listOf("note", "description", "memo", "merchant", "payee", "title", "details")),
            ImportColumnField.TYPE to findHeader(normalized, listOf("type", "kind", "direction", "flow")),
            ImportColumnField.CATEGORY to findHeader(normalized, listOf("category", "group", "tag")),
            ImportColumnField.ACCOUNT to findHeader(normalized, listOf("account", "wallet", "card", "source")),
            ImportColumnField.CURRENCY to findHeader(normalized, listOf("currency", "ccy", "curr")),
        )
    }

    fun preparePreview(
        table: ParsedSpreadsheetTable,
        options: StatementImportOptions,
        existingAccounts: List<LedgerAccount>,
        existingCategories: List<LedgerCategoryEntity>,
        existingEntries: List<LedgerEntry>,
    ): StatementImportPreview {
        val valid = mutableListOf<PreparedImportRow>()
        val duplicates = mutableListOf<PreparedImportRow>()
        val skipped = mutableListOf<PreparedImportRow>()
        val existingCatNames = existingCategories.map { it.name.trim().lowercase(Locale.ROOT) }.toSet()
        val missingCats = linkedSetOf<String>()

        table.rows.forEachIndexed { index, row ->
            val prepared = prepareRow(index + 2, row, options, existingAccounts, existingEntries)
            when {
                prepared.error != null -> skipped += prepared
                prepared.isDuplicate && options.skipDuplicates -> duplicates += prepared
                else -> {
                    valid += prepared
                    val cat = prepared.categoryName?.trim().orEmpty()
                    if (cat.isNotEmpty() && cat.lowercase(Locale.ROOT) !in existingCatNames) missingCats += cat
                }
            }
        }
        return StatementImportPreview(valid, duplicates, skipped, missingCats.toList())
    }

    private fun prepareRow(
        rowNumber: Int,
        row: List<String>,
        options: StatementImportOptions,
        existingAccounts: List<LedgerAccount>,
        existingEntries: List<LedgerEntry>,
    ): PreparedImportRow {
        val rawAmount = cell(row, options.mapping[ImportColumnField.AMOUNT])
        val rawDate = cell(row, options.mapping[ImportColumnField.DATE])
        val rawNote = cell(row, options.mapping[ImportColumnField.NOTE])
        val rawType = cell(row, options.mapping[ImportColumnField.TYPE])
        val rawCategory = cell(row, options.mapping[ImportColumnField.CATEGORY]).ifBlank { null }
        val rawAccount = cell(row, options.mapping[ImportColumnField.ACCOUNT])
        val rawCurrency = cell(row, options.mapping[ImportColumnField.CURRENCY]).uppercase(Locale.ROOT)

        val account = resolveAccount(rawAccount, options.defaultAccountId, existingAccounts)
            ?: return skippedRow(rowNumber, "No target account selected.")
        val currency = rawCurrency.takeIf { it in supportedCurrencies } ?: account.currency.ifBlank { options.defaultCurrency }
        val parsedAmount = parseSignedMinor(rawAmount, currency)
            ?: return skippedRow(rowNumber, "Invalid amount: '$rawAmount'.")
        if (parsedAmount == 0L) return skippedRow(rowNumber, "Amount must be non-zero.")
        val isExpense = resolveIsExpense(rawType, parsedAmount, options.defaultIsExpense)
        val createdAtMillis = parseDateMillis(rawDate)
            ?: if (options.mapping[ImportColumnField.DATE] == null) System.currentTimeMillis()
            else return skippedRow(rowNumber, "Unrecognized date: '$rawDate'.")
        val absMinor = abs(parsedAmount)
        val note = rawNote.trim().ifEmpty { "Imported entry" }
        val isDup = isDuplicateEntry(existingEntries, account.id, absMinor, isExpense, note, createdAtMillis)
        return PreparedImportRow(
            rowNumber = rowNumber,
            accountId = account.id,
            accountName = account.name,
            currency = currency,
            amountMinor = absMinor,
            isExpense = isExpense,
            note = note,
            categoryName = rawCategory,
            createdAtMillis = createdAtMillis,
            isDuplicate = isDup,
        )
    }

    private fun resolveAccount(rawName: String, defaultId: String?, accounts: List<LedgerAccount>): LedgerAccount? {
        if (rawName.isNotBlank()) {
            accounts.firstOrNull { it.name.equals(rawName.trim(), ignoreCase = true) }?.let { return it }
        }
        return accounts.firstOrNull { it.id == defaultId } ?: accounts.firstOrNull { !it.isArchived }
    }

    private fun resolveIsExpense(rawType: String, signedAmount: Long, defaultIsExpense: Boolean): Boolean {
        val t = rawType.trim().lowercase(Locale.ROOT)
        return when {
            t in setOf("income", "credit", "deposit", "in", "salary", "refund") -> false
            t in setOf("expense", "debit", "withdrawal", "out", "purchase", "payment") -> true
            signedAmount < 0L -> true
            signedAmount > 0L && rawType.isBlank() -> defaultIsExpense
            else -> defaultIsExpense
        }
    }

    internal fun parseSignedMinor(raw: String, currency: String): Long? {
        val trimmed = raw.trim().replace("$", "").replace("€", "").replace("USD", "", ignoreCase = true)
            .replace("EUR", "", ignoreCase = true).replace("LBP", "", ignoreCase = true).trim()
        if (trimmed.isEmpty()) return null
        val isAccountingNeg = trimmed.startsWith("(") && trimmed.endsWith(")")
        val normalized = if (isAccountingNeg) trimmed.drop(1).dropLast(1).trim() else trimmed
        val negative = isAccountingNeg || normalized.startsWith("-") || normalized.startsWith("−")
        val unsigned = normalized.removePrefix("-").removePrefix("−").removePrefix("+").replace(",", "").replace(" ", "")
        val units = LedgerMoney.parseMinorUnits(unsigned, currency) ?: return null
        return if (negative) -units else units
    }

    internal fun parseDateMillis(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        trimmed.toDoubleOrNull()?.let { serial ->
            if (serial in 20000.0..80000.0) {
                val date = LocalDate.of(1899, 12, 30).plusDays(serial.toLong())
                return date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            }
        }
        val datePart = trimmed.substringBefore('T').substringBefore(' ')
        for (fmt in dateFormats) {
            runCatching { LocalDate.parse(datePart, fmt) }.getOrNull()?.let { date ->
                return date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            }
        }
        return runCatching { Instant.parse(trimmed).toEpochMilli() }.getOrNull()
    }

    private fun isDuplicateEntry(
        entries: List<LedgerEntry>,
        accountId: String,
        amountMinor: Long,
        isExpense: Boolean,
        note: String,
        createdAtMillis: Long,
    ): Boolean {
        val day = createdAtMillis / 86_400_000L
        return entries.any { e ->
            e.accountId == accountId &&
                e.amountMinor == amountMinor &&
                e.isExpense == isExpense &&
                e.createdAt / 86_400_000L == day &&
                e.note.trim().equals(note, ignoreCase = true)
        }
    }

    private fun skippedRow(rowNumber: Int, reason: String) = PreparedImportRow(
        rowNumber = rowNumber,
        accountId = null,
        accountName = "",
        currency = "USD",
        amountMinor = 0L,
        isExpense = true,
        note = "",
        categoryName = null,
        createdAtMillis = 0L,
        isDuplicate = false,
        error = reason,
    )

    private fun cell(row: List<String>, index: Int?): String =
        if (index != null && index in row.indices) row[index].trim() else ""

    private fun findHeader(headers: List<String>, keywords: List<String>): Int? =
        headers.indexOfFirst { h -> keywords.any { kw -> h == kw || h.contains(kw) } }.takeIf { it >= 0 }

    private fun normalizeRowWidth(row: List<String>, width: Int): List<String> =
        if (row.size >= width) row.take(width) else row + List(width - row.size) { "" }

    private fun parseCsvRecords(text: String): List<List<String>> {
        val records = mutableListOf<List<String>>()
        val current = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                inQuotes && ch == '"' && i + 1 < text.length && text[i + 1] == '"' -> {
                    field.append('"'); i++
                }
                ch == '"' -> inQuotes = !inQuotes
                !inQuotes && ch == ',' -> {
                    current += field.toString(); field.clear()
                }
                !inQuotes && (ch == '\n' || ch == '\r') -> {
                    if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    current += field.toString(); field.clear()
                    records += current.toList(); current.clear()
                }
                else -> field.append(ch)
            }
            i++
        }
        if (field.isNotEmpty() || current.isNotEmpty()) {
            current += field.toString(); records += current.toList()
        }
        return records
    }

    private fun unzipEntries(bytes: ByteArray): Map<String, ByteArray> {
        val result = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) result[entry.name] = zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return result
    }

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val doc = parseXml(xmlBytes) ?: return emptyList()
        val items = doc.getElementsByTagName("si")
        return List(items.length) { idx -> items.item(idx).textContent.orEmpty() }
    }

    private fun parseSheetNames(xmlBytes: ByteArray): List<String> {
        val doc = parseXml(xmlBytes) ?: return emptyList()
        val sheets = doc.getElementsByTagName("sheet")
        return List(sheets.length) { idx -> (sheets.item(idx) as? Element)?.getAttribute("name").orEmpty() }
    }

    private fun parseWorksheetRows(xmlBytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val doc = parseXml(xmlBytes) ?: return emptyList()
        val rowNodes = doc.getElementsByTagName("row")
        val rows = mutableListOf<List<String>>()
        for (r in 0 until rowNodes.length) {
            val rowEl = rowNodes.item(r) as? Element ?: continue
            val cells = rowEl.getElementsByTagName("c")
            val rowValues = mutableListOf<String>()
            for (c in 0 until cells.length) {
                val cellEl = cells.item(c) as? Element ?: continue
                val colIdx = columnIndexFromRef(cellEl.getAttribute("r")) ?: rowValues.size
                while (rowValues.size < colIdx) rowValues += ""
                rowValues += extractCellValue(cellEl, sharedStrings)
            }
            rows += rowValues
        }
        return rows
    }

    private fun extractCellValue(cellEl: Element, sharedStrings: List<String>): String {
        val type = cellEl.getAttribute("t")
        if (type == "inlineStr") {
            return cellEl.getElementsByTagName("t").item(0)?.textContent.orEmpty()
        }
        val raw = cellEl.getElementsByTagName("v").item(0)?.textContent.orEmpty()
        return if (type == "s") sharedStrings.getOrNull(raw.toIntOrNull() ?: -1).orEmpty() else raw
    }

    private fun columnIndexFromRef(ref: String): Int? {
        val letters = ref.takeWhile { it.isLetter() }.uppercase(Locale.ROOT)
        if (letters.isEmpty()) return null
        return letters.fold(0) { acc, ch -> acc * 26 + (ch - 'A' + 1) } - 1
    }

    private fun parseXml(bytes: ByteArray) = runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isExpandEntityReferences = false
        }
        factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }.getOrNull()
}
