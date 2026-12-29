package com.josephlteif.pocketledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.josephlteif.pocketledger.shared.LedgerConversion
import com.josephlteif.pocketledger.shared.LedgerMoney
import java.math.BigDecimal
import java.util.UUID

data class AssetTradeRequest(
    val assetId: String,
    val cashId: String,
    val sale: Boolean,
    val quantity: String,
    val amountMinor: Long,
)

data class AssetTrade(val account: LedgerAccount, val entries: List<LedgerEntry>)

internal fun tradeQuantity(text: String): BigDecimal? {
    if (text.length !in 1..19 || text.any { it !in '0'..'9' && it != '.' }) return null
    return text.toBigDecimalOrNull()?.takeIf { it.signum() > 0 && it.scale() <= 9 }
}

/** The Android holding is a single pool. Realize the gain before transferring the proceeds. */
fun LedgerSnapshot.assetTrade(request: AssetTradeRequest): AssetTrade? {
    val asset = accounts.find { it.id == request.assetId && it.type == "physicalAsset" && !it.isArchived } ?: return null
    val cash = accounts.find { it.id == request.cashId && it.canSettle(asset.currency) } ?: return null
    val paid = request.amountMinor.takeIf { it > 0 } ?: return null
    val held = asset.metalQuantity?.let { tradeQuantity(it) ?: return null } ?: BigDecimal.ZERO
    val quantity = tradeQuantity(request.quantity) ?: return null
    val basis = balances?.get(asset.id) ?: return null
    if (basis < 0L || (held.signum() == 0 && basis > 0L)) return null
    val after = if (request.sale) held - quantity else held + quantity
    if (after.signum() < 0 || after.toPlainString().length > 19) return null
    val tradeId = UUID.randomUUID().toString()
    val now = System.currentTimeMillis()
    val rows = mutableListOf<LedgerEntry>()
    if (request.sale) {
        val scale = maxOf(held.scale(), quantity.scale())
        val heldUnits = held.movePointRight(scale).toPlainString().toLongOrNull() ?: return null
        val soldUnits = quantity.movePointRight(scale).toPlainString().toLongOrNull() ?: return null
        val cost = LedgerConversion.soldCostMinor(basis, heldUnits, soldUnits) ?: return null
        val gain = paid - cost
        if (gain != 0L) {
            val action = if (gain > 0) "gain" else "loss"
            rows += LedgerEntry(
                UUID.randomUUID().toString(), asset.id, kotlin.math.abs(gain), gain < 0,
                "Asset sale $action - ${asset.name}", now, assetTradeId = tradeId,
            )
        }
    }
    val action = if (request.sale) "sale" else "purchase"
    val label = "Asset $action - ${asset.name} (${request.quantity} ${asset.metalUnit.orEmpty()})"
    for (account in listOf(asset, cash)) {
        val expense = (account.id == asset.id) == request.sale
        rows += LedgerEntry(
            UUID.randomUUID().toString(), account.id, paid, expense, label, now,
            isTransfer = true, transactionId = tradeId, assetTradeId = tradeId,
        )
    }
    val updated = asset.copy(metalQuantity = after.takeIf { it.signum() > 0 }?.stripTrailingZeros()?.toPlainString())
    return AssetTrade(updated, rows)
}

@Composable
fun AssetTradeActions(asset: LedgerAccount, accounts: List<LedgerAccount>, basis: Long, onSave: (AssetTradeRequest) -> Unit) {
    var sale by rememberSaveable(asset.id) { mutableStateOf<Boolean?>(null) }
    val cash = accounts.filter { it.canSettle(asset.currency) }
    if (cash.isEmpty() || (asset.metalQuantity == null && basis != 0L)) {
        Text(if (cash.isEmpty()) "Add a cash or bank account in ${asset.currency} to trade." else "Set the existing quantity before trading.")
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = { sale = false }) { Text("Buy") }
        OutlinedButton(onClick = { sale = true }, enabled = asset.metalQuantity != null) { Text("Sell") }
    }
    val selling = sale ?: return
    var cashId by rememberSaveable(asset.id) { mutableStateOf(cash.first().id) }
    var amount by rememberSaveable(asset.id) { mutableStateOf("") }
    var quantity by rememberSaveable(asset.id) { mutableStateOf("") }
    val minor = LedgerMoney.parseMinorUnits(amount.replace(',', '.'), asset.currency)
    val qty = tradeQuantity(quantity.replace(',', '.'))
    val valid = qty != null && (!selling || qty <= (asset.metalQuantity?.toBigDecimalOrNull() ?: BigDecimal.ZERO))
    AlertDialog(
        onDismissRequest = { sale = null },
        title = { Text(if (selling) "Sell ${asset.name}" else "Buy ${asset.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (selling) "Receive proceeds in" else "Pay from")
                PaymentAccounts(cash, cashId, { if (it != null) cashId = it }, optional = false)
                OutlinedTextField(
                    value = quantity, onValueChange = { quantity = it },
                    label = { Text("Quantity (${asset.metalUnit ?: "units"})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true,
                )
                OutlinedTextField(
                    value = amount, onValueChange = { amount = it },
                    label = { Text(if (selling) "Proceeds (${asset.currency})" else "Total cost (${asset.currency})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true,
                )
                if (selling) Text("Cost is allocated using the average cost of this holding.")
            }
        },
        confirmButton = {
            TextButton(enabled = valid && minor != null && minor > 0L, onClick = {
                onSave(AssetTradeRequest(asset.id, cashId, selling, quantity.replace(',', '.'), minor ?: return@TextButton))
                sale = null
            }) { Text("Record") }
        },
        dismissButton = { TextButton(onClick = { sale = null }) { Text("Cancel") } },
    )
}
