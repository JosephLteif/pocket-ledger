package com.josephlteif.pocketledger

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID

internal fun ContentResolver.readDocument(uri: Uri, limit: Int): ByteArray {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    val bytes = ByteArrayOutputStream()
    requireNotNull(openInputStream(uri)).use { input ->
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count == -1) break
            require(bytes.size() + count <= limit)
            bytes.write(buffer, 0, count)
        }
    }
    require(bytes.size() > 0)
    return bytes.toByteArray()
}

private fun ContentResolver.writeDocument(uri: Uri, bytes: ByteArray) {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    requireNotNull(openOutputStream(uri, "wt")).use { it.write(bytes) }
}

// The system file picker backgrounds the app, triggering the normal ledger lock.
@Composable
private fun <I> documentLauncher(contract: ActivityResultContract<I, Uri?>, onResult: (Uri) -> Unit):
    androidx.activity.compose.ManagedActivityResultLauncher<I, Uri?> {
    var pending by rememberSaveable { mutableStateOf<Uri?>(null) }
    val locked = LocalLedgerLocked.current
    LaunchedEffect(pending, locked) {
        if (!locked) pending?.let {
            pending = null
            onResult(it)
        }
    }
    return rememberLauncherForActivityResult(contract) { pending = it }
}

fun mergeSnapshots(current: LedgerSnapshot, incoming: LedgerSnapshot): LedgerSnapshot {
    fun <T, K> mergeBy(base: List<T>, extra: List<T>, key: (T) -> K): List<T> {
        val seen = base.map(key).toHashSet()
        return base + extra.filter { seen.add(key(it)) }
    }
    return LedgerSnapshot(
        accounts = mergeBy(current.accounts, incoming.accounts) { it.id },
        entries = mergeBy(current.entries, incoming.entries) { it.id }.sortedByDescending { it.createdAt },
        categories = mergeBy(current.categories, incoming.categories) { it.id },
        budgets = mergeBy(current.budgets, incoming.budgets) { it.id },
        loans = mergeBy(current.loans, incoming.loans) { it.id },
        loanPayments = mergeBy(current.loanPayments, incoming.loanPayments) { it.id },
        exchangeRates = mergeBy(current.exchangeRates, incoming.exchangeRates) { it.id },
        savingsGoals = mergeBy(current.savingsGoals, incoming.savingsGoals) { it.id },
        schedules = mergeBy(current.schedules, incoming.schedules) { it.id },
        templates = mergeBy(current.templates, incoming.templates) { it.id },
        loanContacts = mergeBy(current.loanContacts, incoming.loanContacts) { it.id },
        budgetHistory = mergeBy(current.budgetHistory, incoming.budgetHistory) { it.budgetId to it.month },
        budgetLimits = mergeBy(current.budgetLimits, incoming.budgetLimits) { it.budgetId to it.month },
        receipts = mergeBy(current.receipts, incoming.receipts) { it.id },
        archive = current.archive ?: incoming.archive,
        metalPurchases = mergeBy(current.metalPurchases, incoming.metalPurchases) { it.id },
        metalSales = mergeBy(current.metalSales, incoming.metalSales) { it.id },
        metalPrices = mergeBy(current.metalPrices, incoming.metalPrices) { it.accountId to it.metal.lowercase() },
        investmentEntries = mergeBy(current.investmentEntries, incoming.investmentEntries) { it.id },
    )
}

fun exportEntriesAsCsv(snapshot: LedgerSnapshot): String {
    val accountsById = snapshot.accounts.associateBy { it.id }
    val categoriesById = snapshot.categories.associateBy { it.id }
    val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
    val sb = StringBuilder()
    sb.appendLine("Date,Type,Account,Currency,Amount,Category,Note")
    snapshot.entries.sortedByDescending { it.createdAt }.forEach { entry ->
        val acc = accountsById[entry.accountId]
        val cur = acc?.currency ?: "USD"
        val type = when {
            entry.isTransfer -> "Transfer"
            entry.isExpense -> "Expense"
            else -> "Income"
        }
        val signedMinor = if (entry.isExpense) -entry.amountMinor else entry.amountMinor
        val amountStr = formatRawMinorInput(signedMinor, cur)
        val catName = entry.categoryId?.let { categoriesById[it]?.name }.orEmpty()
        val row = listOf(
            fmt.format(java.util.Date(entry.createdAt)),
            type,
            acc?.name.orEmpty(),
            cur,
            amountStr,
            catName,
            entry.note,
        ).joinToString(",") { csvEscape(it) }
        sb.appendLine(row)
    }
    return sb.toString()
}

private fun csvEscape(value: String): String {
    if (value.none { it == ',' || it == '"' || it == '\n' || it == '\r' }) return value
    return "\"" + value.replace("\"", "\"\"") + "\""
}

@Composable
fun ImportBackupScreen(
    snapshot: LedgerSnapshot,
    onImportJson: suspend (String) -> String,
    onMergeJson: suspend (String) -> String = onImportJson,
    onEraseLedger: () -> Unit = {},
    onImportStatementRows: suspend (List<PreparedImportRow>, Boolean) -> String = { _, _ -> "Statement import unavailable." },
) {
    val colors = LocalLedgerColors.current
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<Pair<String, LedgerSnapshot>?>(null) }
    var restoreAsMerge by remember { mutableStateOf(false) }
    var confirmEraseStep by remember { mutableStateOf(0) }
    var showStatementImport by remember { mutableStateOf(false) }

    val save = documentLauncher(CreateDocument("application/json")) { uri ->
        scope.launch {
            busy = true
            status = try {
                withContext(Dispatchers.IO) {
                    val bytes = exportSnapshotAsV1Json(snapshot).toByteArray()
                    require(bytes.size <= MAX_BACKUP_BYTES)
                    resolver.writeDocument(uri, bytes)
                }
                "Backup saved."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "Could not export this ledger. Check storage and backup size."
            } finally {
                busy = false
            }
        }
    }
    val saveCsv = documentLauncher(CreateDocument("text/csv")) { uri ->
        scope.launch {
            busy = true
            status = try {
                withContext(Dispatchers.IO) {
                    val bytes = exportEntriesAsCsv(snapshot).toByteArray()
                    resolver.writeDocument(uri, bytes)
                }
                "CSV exported (${snapshot.entries.size} rows)."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "Could not export CSV."
            } finally {
                busy = false
            }
        }
    }
    val restore = documentLauncher(OpenDocument()) { uri ->
        scope.launch {
            busy = true
            try {
                val json = withContext(Dispatchers.IO) {
                    resolver.readDocument(uri, MAX_BACKUP_BYTES).decodeToString(throwOnInvalidSequence = true)
                }
                val parsed = withContext(Dispatchers.Default) { parseV1BackupJson(json) }
                if (parsed == null) {
                    status = "Invalid or unsupported backup file. No data was changed."
                } else {
                    pendingRestore = json to parsed
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = "Could not read this backup. Check its size and format."
            } finally {
                busy = false
            }
        }
    }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
        LedgerCard {
            Text("Pocket Ledger backup", color = colors.textPrimary, fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            androidx.compose.foundation.layout.Spacer(Modifier.height(4.dp))
            Text(
                "Exports a full iOS-compatible backup bundle including accounts, transactions, budgets, loans, schedules, templates, and receipt files. The file is unencrypted — store it in a private location.",
                color = colors.textSecondary,
                fontSize = 13.sp,
            )
            androidx.compose.foundation.layout.Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                Button(onClick = { save.launch("PocketLedger.pocketledger") }, enabled = !busy) {
                    Text("Save full backup")
                }
                OutlinedButton(onClick = { saveCsv.launch("PocketLedger-Transactions.csv") }, enabled = !busy && snapshot.entries.isNotEmpty()) {
                    Text("Export CSV")
                }
            }
        }
        LedgerCard {
            Text("Restore from backup", color = colors.textPrimary, fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            androidx.compose.foundation.layout.Spacer(Modifier.height(4.dp))
            Text(
                if (snapshot.isEmptyForImport()) {
                    "Restore a complete v1 backup (.pocketledger or .json) into this empty ledger. Maximum 12 MiB total."
                } else {
                    "Merge a v1 backup (.pocketledger or .json) into your current ledger (skipping existing IDs), or erase first for a clean restore."
                },
                color = colors.textSecondary,
                fontSize = 13.sp,
            )
            androidx.compose.foundation.layout.Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    restoreAsMerge = !snapshot.isEmptyForImport()
                    restore.launch(arrayOf("*/*"))
                },
                enabled = !busy,
            ) {
                Text(if (snapshot.isEmptyForImport()) "Choose backup file" else "Merge backup file")
            }
        }
        LedgerCard {
            Text("Import CSV / XLSX statement", color = colors.textPrimary, fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            androidx.compose.foundation.layout.Spacer(Modifier.height(4.dp))
            Text(
                "Map columns from a CSV or Excel (.xlsx) statement, detect duplicates, and review rows before importing.",
                color = colors.textSecondary,
                fontSize = 13.sp,
            )
            androidx.compose.foundation.layout.Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = { showStatementImport = true }, enabled = !busy) {
                Text("Open statement import wizard")
            }
        }
        if (!snapshot.isEmptyForImport()) {
            LedgerCard {
                Text("Erase ledger data", color = colors.expense, fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                androidx.compose.foundation.layout.Spacer(Modifier.height(4.dp))
                Text(
                    "Permanently deletes all accounts, transactions, loans, budgets, and receipts on this device. Save a backup first.",
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                )
                androidx.compose.foundation.layout.Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { confirmEraseStep = 1 }, enabled = !busy) {
                    Text("Erase ledger data", color = colors.expense)
                }
            }
        }
        if (busy) {
            LedgerCard { Text("Working…", color = colors.textSecondary) }
        } else if (status.isNotEmpty()) {
            LedgerCard { Text(status, color = colors.textPrimary, fontSize = 13.sp) }
        }
    }

    if (showStatementImport) {
        StatementImportWizardSheet(
            snapshot = snapshot,
            onDismiss = { showStatementImport = false },
            onCommitImport = { rows, createCategories ->
                val result = onImportStatementRows(rows, createCategories)
                status = result
                result
            },
        )
    }

    pendingRestore?.let { (json, preview) ->
        LedgerConfirmDialog(
            title = if (restoreAsMerge) "Merge backup into ledger?" else "Restore backup?",
            body = if (restoreAsMerge) {
                "Will merge new records from ${preview.accounts.size} accounts, ${preview.entries.size} entries, ${preview.loans.size} loans, ${preview.budgets.size} budgets, and ${preview.receipts.size} receipts. Existing IDs are kept."
            } else {
                "Ready to restore ${preview.accounts.size} accounts, ${preview.entries.size} entries, ${preview.loans.size} loans, ${preview.budgets.size} budgets, and ${preview.receipts.size} receipts."
            },
            confirmLabel = if (restoreAsMerge) "Merge" else "Restore",
            onConfirm = {
                pendingRestore = null
                scope.launch {
                    busy = true
                    status = if (restoreAsMerge) onMergeJson(json) else onImportJson(json)
                    busy = false
                }
            },
            onDismiss = { pendingRestore = null },
        )
    }
    if (confirmEraseStep == 1) {
        LedgerConfirmDialog(
            title = "Erase all ledger data?",
            body = "This removes every account, transaction, loan, budget, and receipt stored on this device. Make sure you have saved a backup first.",
            confirmLabel = "Continue",
            destructive = true,
            onConfirm = { confirmEraseStep = 2 },
            onDismiss = { confirmEraseStep = 0 },
        )
    } else if (confirmEraseStep == 2) {
        LedgerConfirmDialog(
            title = "Confirm permanent erase",
            body = "This cannot be undone. Erase the local ledger now?",
            confirmLabel = "Erase everything",
            destructive = true,
            onConfirm = {
                confirmEraseStep = 0
                onEraseLedger()
                status = "Local ledger erased."
            },
            onDismiss = { confirmEraseStep = 0 },
        )
    }
}

@Composable
fun ReceiptAttachments(
    entry: LedgerEntry,
    receipts: List<LedgerReceiptEntity>,
    onAdd: (LedgerReceiptEntity) -> Unit,
    onRemove: (LedgerReceiptEntity) -> Unit,
) {
    ReceiptAttachments(
        entryId = entry.id,
        receipts = receipts,
        onAdd = onAdd,
        onRemove = onRemove,
        subtitle = "Receipts · Changes save immediately",
    )
}

@Composable
fun ReceiptAttachments(
    entryId: String,
    receipts: List<LedgerReceiptEntity>,
    onAdd: (LedgerReceiptEntity) -> Unit,
    onRemove: (LedgerReceiptEntity) -> Unit,
    subtitle: String = "Receipts · Changes save immediately",
) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var error by remember(entryId) { mutableStateOf("") }
    var selected by rememberSaveable(entryId) { mutableStateOf<String?>(null) }
    val save = documentLauncher(CreateDocument("application/octet-stream")) { uri ->
        val receipt = receipts.firstOrNull { it.id == selected }
        if (receipt != null) scope.launch {
            try {
                withContext(Dispatchers.IO) { resolver.writeDocument(uri, receipt.bytes) }
                error = ""
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Could not save this receipt."
            }
        }
    }
    val add = documentLauncher(OpenDocument()) { uri ->
        scope.launch {
            try {
                val receipt = withContext(Dispatchers.IO) {
                    val type = requireNotNull(resolver.getType(uri))
                    require(type == "application/pdf" || type.startsWith("image/"))
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }?.substringAfterLast('/')?.substringAfterLast('\\')?.take(255)
                    LedgerReceiptEntity(UUID.randomUUID().toString(), entryId,
                        name?.takeIf { it.isNotBlank() } ?: "Receipt", type,
                        resolver.readDocument(uri, MAX_RECEIPT_BYTES))
                }
                onAdd(receipt)
                error = ""
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Choose a readable image or PDF up to 1.5 MiB."
            }
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Text(subtitle)
        receipts.forEach { receipt ->
            Text(receipt.fileName)
            Row {
                TextButton(onClick = { selected = receipt.id; save.launch(receipt.fileName) }) { Text("Save a copy") }
                TextButton(onClick = { onRemove(receipt) }) { Text("Remove") }
            }
        }
        OutlinedButton(onClick = { add.launch(arrayOf("image/*", "application/pdf")) }) { Text("Attach receipt") }
        if (error.isNotEmpty()) Text(error)
    }
}
