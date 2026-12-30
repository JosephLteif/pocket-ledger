package com.josephlteif.pocketledger

import com.josephlteif.pocketledger.shared.LedgerStatementImport as SharedStatementImport
import com.josephlteif.pocketledger.shared.ParsedStatementRow
import com.josephlteif.pocketledger.shared.StatementColumnMapping
import java.io.ByteArrayInputStream
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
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

    fun parseCsv(content: String, tableName: String = "CSV"): ParsedSpreadsheetTable {
        val preview = SharedStatementImport.parseCsv(content)
        return ParsedSpreadsheetTable(tableName, preview.headers, preview.rows)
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
        val shared = SharedStatementImport.inferColumns(headers)
        return mapOf(
            ImportColumnField.DATE to shared.dateIndex,
            ImportColumnField.AMOUNT to (shared.amountIndex ?: shared.debitIndex ?: shared.creditIndex),
            ImportColumnField.NOTE to shared.descriptionIndex,
            ImportColumnField.TYPE to shared.typeIndex,
            ImportColumnField.CATEGORY to shared.categoryIndex,
            ImportColumnField.ACCOUNT to shared.accountIndex,
            ImportColumnField.CURRENCY to shared.currencyIndex,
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
        val inferred = SharedStatementImport.inferColumns(table.headers)
        val mapping = StatementColumnMapping(
            dateIndex = options.mapping[ImportColumnField.DATE],
            descriptionIndex = options.mapping[ImportColumnField.NOTE],
            amountIndex = options.mapping[ImportColumnField.AMOUNT],
            debitIndex = inferred.debitIndex,
            creditIndex = inferred.creditIndex,
            currencyIndex = options.mapping[ImportColumnField.CURRENCY],
            categoryIndex = options.mapping[ImportColumnField.CATEGORY],
            typeIndex = options.mapping[ImportColumnField.TYPE],
            accountIndex = options.mapping[ImportColumnField.ACCOUNT],
        )
        val parsedRows = SharedStatementImport.parseRows(
            table.rows, mapping, options.defaultCurrency, options.defaultIsExpense,
        ).associateBy { it.rowNumber }

        table.rows.forEachIndexed { index, row ->
            val rowNumber = index + 2
            val parsed = parsedRows[rowNumber] ?: return@forEachIndexed
            val prepared = prepareRow(rowNumber, row, parsed, options, existingAccounts, existingEntries)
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
        parsed: ParsedStatementRow,
        options: StatementImportOptions,
        existingAccounts: List<LedgerAccount>,
        existingEntries: List<LedgerEntry>,
    ): PreparedImportRow {
        val rawNote = cell(row, options.mapping[ImportColumnField.NOTE])
        val rawCategory = cell(row, options.mapping[ImportColumnField.CATEGORY]).ifBlank { null }
        val rawAccount = cell(row, options.mapping[ImportColumnField.ACCOUNT])
        val account = resolveAccount(rawAccount, options.defaultAccountId, existingAccounts)
            ?: return skippedRow(rowNumber, "No target account selected.")
        parsed.error?.let { return skippedRow(rowNumber, it) }
        val currency = parsed.currency.takeIf { it in supportedCurrencies } ?: account.currency.ifBlank { options.defaultCurrency }
        val amountMinor = parsed.amountMinorUnits ?: return skippedRow(rowNumber, "Invalid amount.")
        val isExpense = parsed.isExpense ?: options.defaultIsExpense
        val createdAtMillis = parsed.date?.let { date ->
            LocalDate.of(date.year, date.month, date.day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
            ?: if (options.mapping[ImportColumnField.DATE] == null) System.currentTimeMillis()
            else return skippedRow(rowNumber, "Unrecognized date.")
        val note = rawNote.trim().ifEmpty { parsed.description.ifEmpty { "Imported entry" } }
        val isDup = parsed.isDuplicate || isDuplicateEntry(existingEntries, account.id, amountMinor, isExpense, note, createdAtMillis)
        return PreparedImportRow(
            rowNumber = rowNumber,
            accountId = account.id,
            accountName = account.name,
            currency = currency,
            amountMinor = amountMinor,
            isExpense = isExpense,
            note = note,
            categoryName = rawCategory ?: parsed.category,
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

    internal fun parseSignedMinor(raw: String, currency: String): Long? = SharedStatementImport.parseAmountMinor(raw, currency)

    internal fun parseDateMillis(raw: String): Long? {
        val date = SharedStatementImport.parseDate(raw) ?: return null
        return LocalDate.of(date.year, date.month, date.day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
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

    private fun normalizeRowWidth(row: List<String>, width: Int): List<String> =
        if (row.size >= width) row.take(width) else row + List(width - row.size) { "" }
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
