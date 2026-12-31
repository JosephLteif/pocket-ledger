package com.josephlteif.pocketledger

import java.util.UUID

internal data class TransactionEditResult(
    val snapshot: LedgerSnapshot,
    val updatedEntries: List<LedgerEntry>,
    val insertedEntries: List<LedgerEntry>,
    val deletedEntries: List<LedgerEntry>,
    val updatedReceipts: List<LedgerReceiptEntity>,
)

internal fun applyTransferUpdate(
    current: LedgerSnapshot,
    existing: LedgerEntry,
    from: LedgerAccount,
    to: LedgerAccount,
    fromMinor: Long,
    toMinor: Long,
    note: String,
    createdAt: Long,
): TransactionEditResult? {
    if (!existing.isTransfer || existing.transactionId == null) return null
    val group = current.entries.filter { it.transactionId == existing.transactionId }
    if (group.size < 2 || group.any { it.loanId != null || it.savingsGoalId != null || it.assetTradeId != null }) return null
    val outLeg = group.firstOrNull { it.isExpense } ?: return null
    val inLeg = group.firstOrNull { !it.isExpense } ?: return null
    val updatedOut = outLeg.copy(
        accountId = from.id, amountMinor = fromMinor, isExpense = true,
        note = note.ifBlank { "Transfer to ${to.name}" }, createdAt = createdAt,
    )
    val updatedIn = inLeg.copy(
        accountId = to.id, amountMinor = toMinor, isExpense = false,
        note = note.ifBlank { "Transfer from ${from.name}" }, createdAt = createdAt,
    )
    val extrasToDelete = group.filter { it.id != outLeg.id && it.id != inLeg.id }
    val deletedIds = extrasToDelete.map { it.id }.toSet()
    val updatedReceipts = reassignReceipts(current.receipts, deletedIds, updatedOut.id)
    val nextEntries = (current.entries.filterNot { it.id in deletedIds }.map {
        when (it.id) {
            updatedOut.id -> updatedOut
            updatedIn.id -> updatedIn
            else -> it
        }
    }).sortedByDescending { it.createdAt }
    val nextReceipts = applyReceiptUpdates(current.receipts, updatedReceipts)
    return TransactionEditResult(
        snapshot = current.copy(entries = nextEntries, receipts = nextReceipts),
        updatedEntries = listOf(updatedOut, updatedIn),
        insertedEntries = emptyList(),
        deletedEntries = extrasToDelete,
        updatedReceipts = updatedReceipts,
    )
}

internal fun applySplitTransactionUpdate(
    current: LedgerSnapshot,
    existing: LedgerEntry,
    legs: List<SplitLegInput>,
    note: String,
    createdAt: Long,
): TransactionEditResult? {
    if (legs.isEmpty() || legs.any { it.amountMinor <= 0L }) return null
    val group = if (existing.transactionId != null) {
        current.entries.filter { it.transactionId == existing.transactionId }
    } else {
        listOf(existing)
    }
    if (group.isEmpty() || group.any { it.isTransfer || it.loanId != null || it.savingsGoalId != null || it.assetTradeId != null }) {
        return null
    }
    val txId = if (legs.size > 1) existing.transactionId ?: UUID.randomUUID().toString() else null
    val updated = mutableListOf<LedgerEntry>()
    val inserted = mutableListOf<LedgerEntry>()
    legs.forEachIndexed { index, leg ->
        val reused = group.getOrNull(index)
        if (reused != null) {
            updated.add(reused.copy(
                accountId = leg.account.id, amountMinor = leg.amountMinor, isExpense = leg.isExpense,
                note = note, categoryId = leg.categoryId, createdAt = createdAt, transactionId = txId,
            ))
        } else {
            inserted.add(LedgerEntry(
                id = UUID.randomUUID().toString(), accountId = leg.account.id, amountMinor = leg.amountMinor,
                isExpense = leg.isExpense, note = note, createdAt = createdAt,
                isTransfer = false, categoryId = leg.categoryId, transactionId = txId,
            ))
        }
    }
    val deleted = group.drop(legs.size)
    val deletedIds = deleted.map { it.id }.toSet()
    val anchorId = (updated.firstOrNull() ?: inserted.first()).id
    val updatedReceipts = reassignReceipts(current.receipts, deletedIds, anchorId)
    val updatedById = updated.associateBy { it.id }
    val nextEntries = (current.entries.filterNot { it.id in deletedIds }.map { updatedById[it.id] ?: it } + inserted)
        .sortedByDescending { it.createdAt }
    return TransactionEditResult(
        snapshot = current.copy(entries = nextEntries, receipts = applyReceiptUpdates(current.receipts, updatedReceipts)),
        updatedEntries = updated,
        insertedEntries = inserted,
        deletedEntries = deleted,
        updatedReceipts = updatedReceipts,
    )
}

private fun reassignReceipts(
    receipts: List<LedgerReceiptEntity>,
    deletedEntryIds: Set<String>,
    anchorEntryId: String,
): List<LedgerReceiptEntity> {
    if (deletedEntryIds.isEmpty()) return emptyList()
    return receipts.filter { it.entryId in deletedEntryIds }.map { it.copy(entryId = anchorEntryId) }
}

private fun applyReceiptUpdates(
    receipts: List<LedgerReceiptEntity>,
    updated: List<LedgerReceiptEntity>,
): List<LedgerReceiptEntity> {
    if (updated.isEmpty()) return receipts
    val byId = updated.associateBy { it.id }
    return receipts.map { byId[it.id] ?: it }
}
