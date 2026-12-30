package com.josephlteif.pocketledger.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LedgerStatementImportTest {
    @Test
    fun parsesQuotedFieldsEscapedQuotesAndMultilineRecords() {
        val preview = LedgerStatementImport.parseCsv(
            "Date,Description,Amount\r\n2024-01-02,\"Cafe, \"\"The Shop\"\"\r\nMain\",12.50\r\n",
        )

        assertEquals("Cafe, \"The Shop\"\r\nMain", preview.parsedRows.single().description)
        assertEquals(1_250L, preview.parsedRows.single().amountMinorUnits)
    }

    @Test
    fun detectsCommaSemicolonAndTabDelimiters() {
        val cases = listOf("," to "Date,Amount\n2024-01-01,1.00", ";" to "Date;Amount\n2024-01-01;1.00", "\t" to "Date\tAmount\n2024-01-01\t1.00")

        for ((delimiter, csv) in cases) assertEquals(delimiter, LedgerStatementImport.parseCsv(csv).delimiter)
    }

    @Test
    fun infersStatementColumnsFromCommonHeaderNames() {
        val mapping = LedgerStatementImport.inferColumns(listOf("Posted Date", "Narrative", "Debit", "Credit", "Currency", "Category", "Kind"))

        assertEquals(0, mapping.dateIndex)
        assertEquals(1, mapping.descriptionIndex)
        assertEquals(2, mapping.debitIndex)
        assertEquals(3, mapping.creditIndex)
        assertEquals(4, mapping.currencyIndex)
        assertEquals(5, mapping.categoryIndex)
        assertEquals(6, mapping.typeIndex)
    }

    @Test
    fun parsesDebitAsExpenseAndCreditAsIncome() {
        val mapping = StatementColumnMapping(dateIndex = 0, descriptionIndex = 1, amountIndex = 2, debitIndex = 2, creditIndex = 3)
        val rows = listOf(listOf("2024-01-01", "Groceries", "12.34", ""), listOf("2024-01-02", "Salary", "", "200.00"))
        val parsed = LedgerStatementImport.parseRows(rows, mapping)

        assertEquals(listOf(1_234L, 20_000L), parsed.map { it.amountMinorUnits })
        assertEquals(listOf(true, false), parsed.map { it.isExpense })
    }

    @Test
    fun infersSignedAmountDirectionAndKeepsUnsignedDefault() {
        val rows = listOf(listOf("-12.50"), listOf("+7.25"), listOf("8.00"))
        val parsed = LedgerStatementImport.parseRows(rows, StatementColumnMapping(amountIndex = 0))

        assertEquals(listOf(1_250L, 725L, 800L), parsed.map { it.amountMinorUnits })
        assertEquals(listOf(true, false, true), parsed.map { it.isExpense })
    }

    @Test
    fun normalizesSupportedDateFormatsAndRejectsInvalidDates() {
        val dates = listOf("2024-02-29", "31/12/2024", "12/31/2024", "2024/02/29T08:00:00Z")
        val normalized = dates.map { requireNotNull(LedgerStatementImport.parseDate(it)) }

        assertEquals(
            listOf(CalendarDate(2024, 2, 29), CalendarDate(2024, 12, 31), CalendarDate(2024, 12, 31), CalendarDate(2024, 2, 29)),
            normalized,
        )
        assertNull(LedgerStatementImport.parseDate("2023-02-29"))
        assertNull(LedgerStatementImport.parseDate("not a date"))
    }

    @Test
    fun marksDuplicateRowsAndFiltersEmptyRowsWhileReportingInvalidValues() {
        val rows = listOf(
            listOf("2024-01-01", "Coffee", "5.00"),
            listOf("2024-01-01", "Coffee", "5.00"),
            listOf("", "", ""),
            listOf("2024-01-02", "Broken amount", "five"),
            listOf("bad date", "Missing date", "4.00"),
        )
        val parsed = LedgerStatementImport.parseRows(rows, StatementColumnMapping(dateIndex = 0, descriptionIndex = 1, amountIndex = 2))

        assertEquals(4, parsed.size)
        assertFalse(parsed[0].isDuplicate)
        assertTrue(parsed[1].isDuplicate)
        assertTrue(parsed[2].error.orEmpty().contains("Invalid amount"))
        assertTrue(parsed[3].error.orEmpty().contains("Unrecognized date"))
    }

    @Test
    fun csvPreviewDropsBlankRowsAndRetainsSourceRowNumbers() {
        val preview = LedgerStatementImport.parseCsv("Date,Amount\n\n2024-01-01,1.00\n\n2024-01-02,2.00")

        assertEquals(listOf(3, 5), preview.rowNumbers)
        assertEquals(listOf(3, 5), preview.parsedRows.map { it.rowNumber })
        assertEquals(2, preview.rows.size)
    }
}
