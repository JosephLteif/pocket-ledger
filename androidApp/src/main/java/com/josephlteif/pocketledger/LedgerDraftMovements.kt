package com.josephlteif.pocketledger

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

// The first payment stays in the existing columns. Only additional payments need a payload.
internal data class DraftMovement(
    val accountId: String,
    val amountMinor: Long,
    val isExpense: Boolean,
    val categoryId: String?,
    val transfer: Boolean,
)

internal fun List<DraftMovement>.encodeMovements(): String? = if (isEmpty()) null else JSONArray(map {
    JSONObject().put("account", it.accountId).put("amount", it.amountMinor)
        .put("expense", it.isExpense).put("category", it.categoryId).put("transfer", it.transfer)
}).toString()

internal fun String?.extraMovements(): List<DraftMovement> {
    if (this == null) return emptyList()
    val rows = JSONArray(this)
    return List(rows.length()) { index ->
        val row = rows.getJSONObject(index)
        DraftMovement(row.getString("account"), row.getLong("amount"), row.getBoolean("expense"),
            if (row.isNull("category")) null else row.getString("category"), row.getBoolean("transfer"))
    }
}

internal fun String?.draftLabel(expense: Boolean): String = when {
    this == null -> if (expense) "Expense" else "Income"
    extraMovements().first().transfer -> "Transfer"
    expense -> "Split expense"
    else -> "Split income"
}

internal fun List<LedgerEntry>.encodeExtraMovements(): String? {
    require(isNotEmpty())
    if (first().isTransfer) require(any { it.isExpense } && any { !it.isExpense })
    return drop(1).map { DraftMovement(it.accountId, it.amountMinor, it.isExpense, it.categoryId, it.isTransfer) }.encodeMovements()
}

internal fun LedgerEntry.withDraftMovements(json: String?): List<LedgerEntry> {
    if (json == null) return listOf(this)
    val extra = json.extraMovements()
    val main = copy(transactionId = UUID.randomUUID().toString(), isTransfer = extra.first().transfer)
    return listOf(main) + extra.map { leg ->
        main.copy(id = UUID.randomUUID().toString(), accountId = leg.accountId, amountMinor = leg.amountMinor,
            isExpense = leg.isExpense, categoryId = leg.categoryId)
    }
}

@Composable
internal fun DraftMovementFields(
    original: String?,
    accounts: List<LedgerAccount>,
    primary: LedgerAccount?,
    primaryAmount: Long?,
    expense: Boolean,
    categories: List<LedgerCategoryEntity>,
): List<DraftMovement>? {
    var json by rememberSaveable(original) { mutableStateOf(original) }
    val legs = remember(json) { json.extraMovements() }
    var keys by rememberSaveable(original) { mutableStateOf(ArrayList(legs.indices.map { UUID.randomUUID().toString() })) }
    val transfer = legs.firstOrNull()?.transfer == true
    val parsed = mutableListOf<DraftMovement>()
    if (legs.isNotEmpty()) Text(if (transfer) "Transfer" else "Split payments")
    legs.forEachIndexed { index, leg ->
        key(keys[index], leg.accountId) {
            val account = accounts.firstOrNull { it.id == leg.accountId }
            var amount by rememberSaveable {
                mutableStateOf(if (leg.amountMinor > 0 && account != null) formatRawMinorInput(leg.amountMinor, account.currency) else "")
            }
            Text(if (leg.isExpense) "Paid from" else "Received into")
            AccountChipSelector(accounts, leg.accountId, "Select an account") { id ->
                json = legs.toMutableList().apply { set(index, leg.copy(accountId = id, amountMinor = 0)) }.encodeMovements()
            }
            OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Amount (${account?.currency.orEmpty()})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            if (leg.isExpense && !transfer) CategoryBreadcrumbPickerField(
                label = "Category", categories = categories, selectedCategoryId = leg.categoryId, allowNone = true,
                onSelect = { category -> json = legs.toMutableList().apply { set(index, leg.copy(categoryId = category)) }.encodeMovements() },
            )
            TextButton(onClick = {
                keys = ArrayList(keys).apply { removeAt(index) }
                json = legs.filterIndexed { i, _ -> i != index }.encodeMovements()
            }) { Text("Remove payment") }
            val minor = account?.let { parseLocalizedMinor(amount, it.currency) }
            if (minor != null && minor > 0) parsed.add(leg.copy(amountMinor = minor))
        }
    }
    fun add(outgoing: Boolean, asTransfer: Boolean) {
        val account = accounts.firstOrNull { it.id != primary?.id } ?: primary ?: return
        keys = ArrayList(keys).apply { add(UUID.randomUUID().toString()) }
        json = (legs + DraftMovement(account.id, if (asTransfer && account.currency == primary?.currency) primaryAmount ?: 0 else 0,
            outgoing, null, asTransfer)).encodeMovements()
    }
    if (!transfer) {
        TextButton(onClick = { add(expense, false) }) { Text("Add split payment") }
        if (expense && legs.isEmpty() && accounts.size > 1) {
            TextButton(onClick = { add(false, true) }) { Text("Transfer to another account") }
        }
    }
    if (parsed.size != legs.size) return null
    if (transfer && (!expense || parsed.none { !it.isExpense && it.accountId != primary?.id } ||
            (parsed.size == 1 && accounts.firstOrNull { it.id == parsed.first().accountId }?.currency == primary?.currency &&
                parsed.first().amountMinor != primaryAmount))) {
        Text("Choose Expense as the source and a different destination. Same-currency transfer amounts must match.")
        return null
    }
    if (!expense && parsed.any { it.isExpense }) {
        Text("Remove outgoing payments before switching to income.")
        return null
    }
    return parsed
}
