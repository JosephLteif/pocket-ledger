package com.josephlteif.pocketledger

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_STATEMENT_BYTES = 12 * 1024 * 1024

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatementImportWizardSheet(
    snapshot: LedgerSnapshot,
    onDismiss: () -> Unit,
    onCommitImport: suspend (List<PreparedImportRow>, Boolean) -> String,
) {
    val colors = LocalLedgerColors.current
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val activeAccounts = remember(snapshot.accounts) { snapshot.accounts.filter { !it.isArchived } }

    var tables by remember { mutableStateOf<List<ParsedSpreadsheetTable>>(emptyList()) }
    var selectedTableIndex by remember { mutableStateOf(0) }
    var mapping by remember { mutableStateOf<Map<ImportColumnField, Int?>>(emptyMap()) }
    var selectedAccountId by remember { mutableStateOf(activeAccounts.firstOrNull()?.id) }
    var defaultIsExpense by remember { mutableStateOf(true) }
    var createMissingCategories by remember { mutableStateOf(true) }
    var skipDuplicates by remember { mutableStateOf(true) }
    var step by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            status = ""
            try {
                val parsedTables = withContext(Dispatchers.IO) {
                    val bytes = resolver.readDocument(uri, MAX_STATEMENT_BYTES)
                    val isZip = bytes.size >= 2 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
                    if (isZip) LedgerStatementImport.parseXlsx(bytes)
                    else listOf(LedgerStatementImport.parseCsv(bytes.decodeToString()))
                }.filter { it.headers.isNotEmpty() && it.rows.isNotEmpty() }
                if (parsedTables.isEmpty()) {
                    status = "No readable rows found in this file."
                } else {
                    tables = parsedTables
                    selectedTableIndex = 0
                    mapping = LedgerStatementImport.guessMapping(parsedTables.first().headers)
                    step = 1
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = "Could not read this CSV or XLSX file."
            } finally {
                busy = false
            }
        }
    }

    val currentTable = tables.getOrNull(selectedTableIndex)
    val accountColumn = mapping[ImportColumnField.ACCOUNT]
    var aliases by remember(currentTable, accountColumn) { mutableStateOf(emptyMap<String, String>()) }
    val preview = remember(currentTable, mapping, aliases, selectedAccountId, defaultIsExpense, createMissingCategories, skipDuplicates, snapshot) {
        currentTable?.let {
            LedgerStatementImport.preparePreview(
                table = if (accountColumn == null || aliases.isEmpty()) it else it.copy(rows = it.rows.map { row ->
                    val target = aliases[row.getOrNull(accountColumn)?.trim()]
                    if (target == null) row else row.toMutableList().apply { this[accountColumn] = target }
                }),
                options = StatementImportOptions(
                    mapping = mapping,
                    defaultAccountId = selectedAccountId,
                    defaultCurrency = activeAccounts.firstOrNull { a -> a.id == selectedAccountId }?.currency ?: "USD",
                    defaultIsExpense = defaultIsExpense,
                    createMissingCategories = createMissingCategories,
                    skipDuplicates = skipDuplicates,
                ),
                existingAccounts = snapshot.accounts,
                existingCategories = snapshot.categories,
                existingEntries = snapshot.entries,
            )
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = rememberExpandedSheetState(),
        containerColor = colors.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Import CSV / XLSX", color = colors.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = onDismiss, enabled = !busy) { Text("Close") }
            }
            if (activeAccounts.isEmpty()) {
                Text("Create at least one account before importing statement rows.", color = colors.expense, fontSize = 13.sp)
            } else if (step == 0 || currentTable == null) {
                StatementPickFileStep(busy = busy, onPick = { picker.launch(arrayOf("text/*", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "*/*")) })
            } else if (step == 1) {
                if (accountColumn != null) {
                    val names = remember(currentTable, accountColumn, activeAccounts) {
                        currentTable.rows.asSequence().mapNotNull { it.getOrNull(accountColumn)?.trim() }
                            .filter { name -> name.isNotEmpty() && activeAccounts.none { it.name.equals(name, true) } }
                            .distinct().take(30).toList()
                    }
                    if (names.isNotEmpty()) {
                        val sources = names.mapIndexed { i, name -> "$i: ${name.take(80)}" }
                        val targets = activeAccounts.mapIndexed { i, acc -> "$i: ${acc.name} (${acc.currency})" }
                        LocalSuggestion("Suggest account matches on device",
                            "Match similar account names. Return only source index=target index, one pair per line. Skip uncertain matches. Sources $sources Targets $targets",
                        ) { answer ->
                            aliases = answer.lines().mapNotNull { line ->
                                val pair = line.split('=')
                                if (pair.size != 2) return@mapNotNull null
                                val name = names.getOrNull(pair[0].trim().toIntOrNull() ?: -1) ?: return@mapNotNull null
                                val target = activeAccounts.getOrNull(pair[1].trim().toIntOrNull() ?: -1) ?: return@mapNotNull null
                                if (snapshot.accounts.count { it.name.equals(target.name, true) } != 1) return@mapNotNull null
                                name to target.name
                            }.toMap()
                            aliases.isNotEmpty()
                        }
                        aliases.forEach { (name, target) ->
                            TextButton(onClick = { aliases = aliases - name }) { Text("$name → $target · Remove") }
                        }
                    }
                }
                StatementMappingStep(
                    tables = tables,
                    selectedTableIndex = selectedTableIndex,
                    onSelectTable = { idx ->
                        selectedTableIndex = idx
                        mapping = LedgerStatementImport.guessMapping(tables[idx].headers)
                    },
                    headers = currentTable.headers,
                    mapping = mapping,
                    onUpdateMapping = { field, col -> mapping = mapping + (field to col) },
                    accounts = activeAccounts,
                    selectedAccountId = selectedAccountId,
                    onSelectAccount = { selectedAccountId = it },
                    defaultIsExpense = defaultIsExpense,
                    onToggleDefaultExpense = { defaultIsExpense = it },
                    createMissingCategories = createMissingCategories,
                    onToggleCreateCategories = { createMissingCategories = it },
                    skipDuplicates = skipDuplicates,
                    onToggleSkipDuplicates = { skipDuplicates = it },
                    onNext = { step = 2 },
                )
            } else if (preview != null) {
                StatementReviewStep(
                    preview = preview,
                    busy = busy,
                    onBack = { step = 1 },
                    onImport = {
                        scope.launch {
                            busy = true
                            status = try {
                                onCommitImport(preview.validRows, createMissingCategories)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                "Import failed. No entries were added."
                            } finally {
                                busy = false
                            }
                            if (status.startsWith("Imported")) onDismiss()
                        }
                    },
                )
            }
            if (status.isNotEmpty()) {
                Text(status, color = colors.textSecondary, fontSize = 13.sp)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun StatementPickFileStep(busy: Boolean, onPick: () -> Unit) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Text("Choose a CSV or Excel (.xlsx) file", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Spacer(Modifier.height(4.dp))
        Text("You will map columns and review valid, duplicate, and skipped rows before anything is saved.", color = colors.textSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        Button(onClick = onPick, enabled = !busy) { Text(if (busy) "Reading..." else "Choose CSV or XLSX file") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatementMappingStep(
    tables: List<ParsedSpreadsheetTable>,
    selectedTableIndex: Int,
    onSelectTable: (Int) -> Unit,
    headers: List<String>,
    mapping: Map<ImportColumnField, Int?>,
    onUpdateMapping: (ImportColumnField, Int?) -> Unit,
    accounts: List<LedgerAccount>,
    selectedAccountId: String?,
    onSelectAccount: (String) -> Unit,
    defaultIsExpense: Boolean,
    onToggleDefaultExpense: (Boolean) -> Unit,
    createMissingCategories: Boolean,
    onToggleCreateCategories: (Boolean) -> Unit,
    skipDuplicates: Boolean,
    onToggleSkipDuplicates: (Boolean) -> Unit,
    onNext: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    if (tables.size > 1) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tables.forEachIndexed { idx, t ->
                FilterChip(selected = idx == selectedTableIndex, onClick = { onSelectTable(idx) }, label = { Text(t.name) })
            }
        }
    }
    LedgerCard {
        Text("Target account & defaults", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Spacer(Modifier.height(8.dp))
        SimpleDropdown(
            label = "Default account",
            selectedLabel = accounts.firstOrNull { it.id == selectedAccountId }?.let { "${it.name} (${it.currency})" } ?: "Select",
            options = accounts.map { "${it.name} (${it.currency})" },
            onSelect = { idx -> onSelectAccount(accounts[idx].id) },
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = defaultIsExpense, onClick = { onToggleDefaultExpense(true) }, label = { Text("Default: Expense") })
            FilterChip(selected = !defaultIsExpense, onClick = { onToggleDefaultExpense(false) }, label = { Text("Default: Income") })
        }
        ToggleLine("Create missing categories", createMissingCategories, onToggleCreateCategories)
        ToggleLine("Skip duplicate rows", skipDuplicates, onToggleSkipDuplicates)
    }
    LedgerCard {
        Text("Column mapping", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Spacer(Modifier.height(8.dp))
        ImportColumnField.entries.forEach { field ->
            val currentIdx = mapping[field]
            val labels = listOf("Not mapped") + headers
            SimpleDropdown(
                label = field.label,
                selectedLabel = currentIdx?.let { headers.getOrNull(it) } ?: "Not mapped",
                options = labels,
                onSelect = { choice -> onUpdateMapping(field, if (choice == 0) null else choice - 1) },
            )
            Spacer(Modifier.height(6.dp))
        }
    }
    Button(
        onClick = onNext,
        enabled = mapping[ImportColumnField.AMOUNT] != null && selectedAccountId != null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Review rows")
    }
}

@Composable
private fun StatementReviewStep(
    preview: StatementImportPreview,
    busy: Boolean,
    onBack: () -> Unit,
    onImport: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Text("Import summary", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Spacer(Modifier.height(6.dp))
        Text("Ready to import: ${preview.validRows.size}", color = colors.income, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text("Duplicates skipped: ${preview.duplicateRows.size}", color = colors.textSecondary, fontSize = 13.sp)
        Text("Invalid / skipped: ${preview.skippedRows.size}", color = if (preview.skippedRows.isEmpty()) colors.textSecondary else colors.expense, fontSize = 13.sp)
        if (preview.missingCategoryNames.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text("New categories: ${preview.missingCategoryNames.joinToString(", ")}", color = colors.textSecondary, fontSize = 12.sp)
        }
    }
    if (preview.validRows.isNotEmpty()) {
        LedgerCard {
            Text("Preview (first ${minOf(preview.validRows.size, 8)} rows)", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            preview.validRows.take(8).forEachIndexed { idx, row ->
                if (idx > 0) HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(row.note, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("${row.accountName}${row.categoryName?.let { " · $it" }.orEmpty()}", color = colors.textSecondary, fontSize = 11.sp)
                    }
                    Text(
                        formatCurrencyAmount(if (row.isExpense) -row.amountMinor else row.amountMinor, row.currency),
                        color = if (row.isExpense) colors.expense else colors.income,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onBack, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Back") }
        Button(onClick = onImport, enabled = !busy && preview.validRows.isNotEmpty(), modifier = Modifier.weight(1f)) {
            Text(if (busy) "Importing..." else "Import ${preview.validRows.size}")
        }
    }
}

@Composable
private fun ToggleLine(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = LocalLedgerColors.current.textPrimary, fontSize = 13.sp)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SimpleDropdown(
    label: String,
    selectedLabel: String,
    options: List<String>,
    onSelect: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEachIndexed { idx, opt ->
                DropdownMenuItem(text = { Text(opt) }, onClick = { expanded = false; onSelect(idx) })
            }
        }
    }
}
