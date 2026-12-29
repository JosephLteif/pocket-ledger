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

private fun ContentResolver.readDocument(uri: Uri, limit: Int): ByteArray {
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

@Composable
fun ImportBackupScreen(
    snapshot: LedgerSnapshot,
    onImportJson: suspend (String) -> String,
    onEraseLedger: () -> Unit = {},
) {
    val colors = LocalLedgerColors.current
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<Pair<String, LedgerSnapshot>?>(null) }
    var confirmEraseStep by remember { mutableStateOf(0) }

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
            Button(onClick = { save.launch("PocketLedger.pocketledger") }, enabled = !busy) {
                Text("Save full backup")
            }
        }
        LedgerCard {
            Text("Restore from backup", color = colors.textPrimary, fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            androidx.compose.foundation.layout.Spacer(Modifier.height(4.dp))
            Text(
                "Restore a complete v1 backup (.pocketledger or .json) into an empty ledger. Maximum 12 MiB total.",
                color = colors.textSecondary,
                fontSize = 13.sp,
            )
            androidx.compose.foundation.layout.Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = { restore.launch(arrayOf("*/*")) }, enabled = !busy && snapshot.isEmptyForImport()) {
                Text("Choose backup file")
            }
            if (!snapshot.isEmptyForImport()) {
                androidx.compose.foundation.layout.Spacer(Modifier.height(6.dp))
                Text("Erase existing ledger data below before restoring a backup.", color = colors.textSecondary, fontSize = 12.sp)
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

    pendingRestore?.let { (json, preview) ->
        LedgerConfirmDialog(
            title = "Restore backup?",
            body = "Ready to restore ${preview.accounts.size} accounts, ${preview.entries.size} entries, ${preview.loans.size} loans, ${preview.budgets.size} budgets, and ${preview.receipts.size} receipts.",
            confirmLabel = "Restore",
            onConfirm = {
                pendingRestore = null
                scope.launch {
                    busy = true
                    status = onImportJson(json)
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
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var error by remember(entry.id) { mutableStateOf("") }
    var selected by rememberSaveable(entry.id) { mutableStateOf<String?>(null) }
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
                    LedgerReceiptEntity(UUID.randomUUID().toString(), entry.id,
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
        Text("Receipts · Changes save immediately")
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
