package com.josephlteif.pocketledger

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerStatementImportTest {
    private val cashUsd = LedgerAccount("acc-1", "Cash", "USD", 0L, "cash")

    @Test
    fun parseCsvHandlesQuotedFieldsBomAndCommas() {
        val csv = "\uFEFFDate,Note,Amount,Category,Type\r\n" +
            "2026-12-10,\"Coffee, Bakery\",4.50,Food,Expense\r\n" +
            "2026-12-11,\"Bonus \"\"Q4\"\"\",120.00,Salary,Income\r\n"

        val table = LedgerStatementImport.parseCsv(csv)
        assertEquals(listOf("Date", "Note", "Amount", "Category", "Type"), table.headers)
        assertEquals(2, table.rows.size)
        assertEquals("Coffee, Bakery", table.rows[0][1])
        assertEquals("Bonus \"Q4\"", table.rows[1][1])
    }

    @Test
    fun guessMappingAndPreparePreviewHandlesValidDuplicatesAndInvalidRows() {
        val csv = "Date,Description,Amount,Category,Type\n" +
            "2026-12-10,Coffee,4.50,Food,Expense\n" +
            "2026-12-11,Freelance,250.00,Work,Income\n" +
            "bad-date,Broken,10.00,Food,Expense\n"
        val table = LedgerStatementImport.parseCsv(csv)
        val mapping = LedgerStatementImport.guessMapping(table.headers)
        assertEquals(0, mapping[ImportColumnField.DATE])
        assertEquals(1, mapping[ImportColumnField.NOTE])
        assertEquals(2, mapping[ImportColumnField.AMOUNT])
        assertEquals(3, mapping[ImportColumnField.CATEGORY])
        assertEquals(4, mapping[ImportColumnField.TYPE])

        val existingDay = LedgerStatementImport.parseDateMillis("2026-12-10")!!
        val existing = listOf(LedgerEntry("e-1", cashUsd.id, 450L, true, "Coffee", existingDay))
        val preview = LedgerStatementImport.preparePreview(
            table = table,
            options = StatementImportOptions(mapping, cashUsd.id),
            existingAccounts = listOf(cashUsd),
            existingCategories = emptyList(),
            existingEntries = existing,
        )

        assertEquals(1, preview.duplicateRows.size)
        assertEquals(1, preview.validRows.size)
        assertEquals(1, preview.skippedRows.size)
        assertEquals(25000L, preview.validRows[0].amountMinor)
        assertFalse(preview.validRows[0].isExpense)
        assertEquals(listOf("Work"), preview.missingCategoryNames)
    }

    @Test
    fun parseXlsxReadsSharedStringsAndExcelSerialDates() {
        val xlsxBytes = buildMinimalXlsx(
            sharedStrings = listOf("Date", "Note", "Amount", "Groceries"),
            sheetXml = """
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheetData>
                    <row r="1">
                      <c r="A1" t="s"><v>0</v></c>
                      <c r="B1" t="s"><v>1</v></c>
                      <c r="C1" t="s"><v>2</v></c>
                    </row>
                    <row r="2">
                      <c r="A2"><v>46000</v></c>
                      <c r="B2" t="s"><v>3</v></c>
                      <c r="C2"><v>19.95</v></c>
                    </row>
                  </sheetData>
                </worksheet>
            """.trimIndent(),
        )

        val tables = LedgerStatementImport.parseXlsx(xlsxBytes)
        assertEquals(1, tables.size)
        assertEquals("Transactions", tables[0].name)
        assertEquals(listOf("Date", "Note", "Amount"), tables[0].headers)
        assertEquals(1, tables[0].rows.size)
        assertEquals("Groceries", tables[0].rows[0][1])
        assertNotNull(LedgerStatementImport.parseDateMillis(tables[0].rows[0][0]))
        assertEquals(1995L, LedgerStatementImport.parseSignedMinor(tables[0].rows[0][2], "USD"))
        assertTrue(LedgerStatementImport.parseSignedMinor("(12.50)", "USD") == -1250L)
    }

    private fun buildMinimalXlsx(sharedStrings: List<String>, sheetXml: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            val workbookXml = """
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheets><sheet name="Transactions" sheetId="1" r:id="rId1"/></sheets>
                </workbook>
            """.trimIndent()
            val sstXml = buildString {
                append("""<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
                sharedStrings.forEach { append("<si><t>").append(it).append("</t></si>") }
                append("</sst>")
            }
            zos.putNextEntry(ZipEntry("xl/workbook.xml")); zos.write(workbookXml.toByteArray()); zos.closeEntry()
            zos.putNextEntry(ZipEntry("xl/sharedStrings.xml")); zos.write(sstXml.toByteArray()); zos.closeEntry()
            zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml")); zos.write(sheetXml.toByteArray()); zos.closeEntry()
        }
        return out.toByteArray()
    }
}
