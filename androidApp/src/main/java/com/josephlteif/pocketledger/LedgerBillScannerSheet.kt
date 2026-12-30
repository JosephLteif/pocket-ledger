package com.josephlteif.pocketledger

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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillScannerSheet(
    accounts: List<LedgerAccount>,
    categories: List<LedgerCategoryEntity>,
    onDismiss: () -> Unit,
    onSaveExpense: (account: LedgerAccount, amountMinor: Long, note: String, categoryId: String?) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val activeAccounts = remember(accounts) { accounts.filter { !it.isArchived } }
    var receiptText by remember { mutableStateOf("") }
    var selectedAccountId by remember { mutableStateOf(activeAccounts.firstOrNull()?.id) }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    var items by remember { mutableStateOf<List<BillLineItem>>(emptyList()) }

    val payment = remember(receiptText) { LedgerBillParser.parsePayment(receiptText) }
    val selectedAccount = activeAccounts.firstOrNull { it.id == selectedAccountId }
    val activeCurrency = selectedAccount?.currency ?: payment.primaryCurrency

    val selectedTotalMinor = remember(items, payment, activeCurrency) {
        val checkedSum = items.filter { it.isSelected }.mapNotNull { it.totalMinor(activeCurrency) }.sum()
        if (checkedSum > 0L) checkedSum
        else payment.totals.firstOrNull { it.currency == activeCurrency }?.minorUnits ?: 0L
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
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
                Text("Bill scanner", color = colors.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = onDismiss) { Text("Close") }
            }
            OutlinedTextField(
                value = receiptText,
                onValueChange = { updated ->
                    receiptText = updated
                    val parsedCurrency = LedgerBillParser.parsePayment(updated).primaryCurrency
                    items = LedgerBillParser.parseItems(updated, selectedAccount?.currency ?: parsedCurrency)
                },
                label = { Text("Paste or enter receipt text") },
                placeholder = { Text("2x Coffee 6.00\nCroissant 3.50\nTotal $9.50") },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )
            if (activeAccounts.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    activeAccounts.take(4).forEach { acc ->
                        FilterChip(
                            selected = acc.id == selectedAccountId,
                            onClick = {
                                selectedAccountId = acc.id
                                items = LedgerBillParser.parseItems(receiptText, acc.currency)
                            },
                            label = { Text("${acc.name} (${acc.currency})") },
                        )
                    }
                }
            }
            if (categories.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = selectedCategoryId == null, onClick = { selectedCategoryId = null }, label = { Text("Uncategorized") })
                    categories.filter { !it.isArchived }.take(4).forEach { cat ->
                        FilterChip(selected = selectedCategoryId == cat.id, onClick = { selectedCategoryId = cat.id }, label = { Text(cat.name) })
                    }
                }
            }
            if (items.isNotEmpty()) {
                LedgerCard {
                    Text("Detected items (${items.count { it.isSelected }}/${items.size})", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    items.forEachIndexed { idx, item ->
                        if (idx > 0) HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 4.dp))
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = item.isSelected,
                                onCheckedChange = { checked ->
                                    items = items.map { if (it.id == item.id) it.copy(isSelected = checked) else it }
                                },
                            )
                            Text(
                                if (item.quantity > 1) "${item.quantity}x ${item.name}" else item.name,
                                color = colors.textPrimary,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                item.totalMinor(activeCurrency)?.let { formatCurrencyAmount(it, activeCurrency) } ?: item.lineTotalText,
                                color = colors.expense,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
            if (payment.hasPrintedTotal) {
                val summaryText = payment.totals.joinToString(" · ") { formatCurrencyAmount(it.minorUnits, it.currency) }
                Text("Detected receipt total: $summaryText", color = colors.textSecondary, fontSize = 13.sp)
            }
            Button(
                onClick = {
                    val account = selectedAccount ?: return@Button
                    val note = items.filter { it.isSelected }.joinToString(", ") { it.name }.ifBlank { "Scanned bill" }
                    onSaveExpense(account, selectedTotalMinor, note, selectedCategoryId)
                    onDismiss()
                },
                enabled = selectedAccount != null && selectedTotalMinor > 0L,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (selectedTotalMinor > 0L) "Save expense (${formatCurrencyAmount(selectedTotalMinor, activeCurrency)})"
                    else "Save expense",
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
