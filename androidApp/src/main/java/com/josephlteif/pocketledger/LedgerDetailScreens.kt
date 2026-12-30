package com.josephlteif.pocketledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import com.josephlteif.pocketledger.shared.CashFlowMovement
import com.josephlteif.pocketledger.shared.LedgerMoney
import com.josephlteif.pocketledger.shared.LedgerSummary
import com.josephlteif.pocketledger.shared.LedgerTotals
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TransactionsSummaryCard(
    entries: List<LedgerEntry>,
    accountsById: Map<String, LedgerAccount>,
    balancesHidden: Boolean,
    typeFilter: TxTypeFilter = TxTypeFilter.ALL,
) {
    val colors = LocalLedgerColors.current
    val flows = remember(entries, accountsById) {
        val movements = entries.mapNotNull { entry ->
            val account = accountsById[entry.accountId] ?: return@mapNotNull null
            CashFlowMovement(account.currency, entry.amountMinor, entry.isExpense, entry.isTransfer, includeInTotals = true)
        }
        LedgerSummary.cashFlowByCurrency(movements)
    }
    LedgerCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Summary", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("${entries.size} ${if (entries.size == 1) "entry" else "entries"}", color = colors.textSecondary, fontSize = 12.sp)
        }
        if (typeFilter == TxTypeFilter.TRANSFER) {
            Spacer(Modifier.height(6.dp))
            Text("Transfers move money between accounts and are excluded from income/expense totals.", color = colors.textSecondary, fontSize = 12.sp)
        } else if (flows.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            flows.entries.forEachIndexed { index, (currency, flow) ->
                if (index > 0) HorizontalDivider(color = colors.divider)
                if (flow != null) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(currency, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (typeFilter != TxTypeFilter.EXPENSE) {
                                TabularAmountText("+${formatCurrencyAmount(flow.incomeMinorUnits, currency, balancesHidden)}", colors.income, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                            if (typeFilter != TxTypeFilter.INCOME) {
                                TabularAmountText("−${formatCurrencyAmount(flow.expenseMinorUnits, currency, balancesHidden)}", colors.expense, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CashFlowSummaryCard(
    entries: List<LedgerEntry>,
    accountsById: Map<String, LedgerAccount>,
    balancesHidden: Boolean,
) {
    val colors = LocalLedgerColors.current
    val flows = remember(entries, accountsById) {
        val movements = entries.mapNotNull { entry ->
            val account = accountsById[entry.accountId] ?: return@mapNotNull null
            CashFlowMovement(
                currency = account.currency,
                minorUnits = entry.amountMinor,
                isOutflow = entry.isExpense,
                isTransfer = entry.isTransfer,
                includeInTotals = account.includeInTotals && !account.isArchived,
            )
        }
        LedgerSummary.cashFlowByCurrency(movements)
    }
    if (flows.isEmpty()) return

    LedgerCard {
        Text("Cash flow", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text("Income and expenses (excluding transfers)", color = colors.textSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        flows.entries.forEachIndexed { index, (currency, flow) ->
            if (index > 0) HorizontalDivider(color = colors.divider)
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(currency, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                if (flow == null) {
                    Text("Unavailable", color = colors.textSecondary, fontSize = 14.sp)
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Income", color = colors.textSecondary, fontSize = 11.sp)
                            Text(formatCurrencyAmount(flow.incomeMinorUnits, currency, balancesHidden), color = colors.income, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Expenses", color = colors.textSecondary, fontSize = 11.sp)
                            Text(formatCurrencyAmount(flow.expenseMinorUnits, currency, balancesHidden), color = colors.expense, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Net", color = colors.textSecondary, fontSize = 11.sp)
                            val netColor = if (flow.netMinorUnits >= 0) colors.positive else colors.expense
                            Text(formatCurrencyAmount(flow.netMinorUnits, currency, balancesHidden), color = netColor, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AccountDetailContent(
    account: LedgerAccount,
    balance: Long,
    entries: List<LedgerEntry>,
    snapshot: LedgerSnapshot,
    assetActions: AssetActions,
    hasSameCurrencyPeer: Boolean,
    balancesHidden: Boolean,
    onOpenEditor: (Editor) -> Unit,
    onAdjustBalance: (LedgerAccount, Long, Boolean, String) -> Unit,
    onToggleIncludeInTotals: (LedgerAccount) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var showAdjustDialog by rememberSaveable(account.id) { mutableStateOf(false) }
    val accountEntries = remember(entries, account.id) { entries.filter { it.accountId == account.id } }
    val incoming = remember(accountEntries) {
        LedgerTotals.sumMinorUnits(accountEntries.filter { !it.isExpense }.map { it.amountMinor })
    }
    val outgoing = remember(accountEntries) {
        LedgerTotals.sumMinorUnits(accountEntries.filter { it.isExpense }.map { it.amountMinor })
    }
    val valued = accountEstimatedValueMinor(account, balance, snapshot)
    val totalGainLoss = accountTotalGainLossMinor(account, balance, snapshot)
    val isTrackedAsset = account.type == "physicalAsset" || account.type == "investment"
    val subtitleType = if (account.type == "physicalAsset") {
        val sub = account.effectivePhysicalSubtype(snapshot).replaceFirstChar { it.uppercase() }
        "Physical asset · $sub · ${account.currency}"
    } else {
        "${accountTypeLabel(account.type)} · ${account.currency}"
    }

    LedgerCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(subtitleType, color = colors.textSecondary, fontSize = 13.sp)
                TabularAmountText(
                    formatCurrencyAmount(valued, account.currency, balancesHidden),
                    colors.textPrimary,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (account.isArchived) {
                    Text("Archived account", color = colors.warning, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
            TextButton(onClick = { onOpenEditor(Editor(EditorMode.EDIT_ACCOUNT, account)) }) {
                Text("Edit", color = colors.accent, fontWeight = FontWeight.SemiBold)
            }
        }
        if (isTrackedAsset) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = colors.divider)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Recorded balance", color = colors.textSecondary, fontSize = 13.sp)
                TabularAmountText(formatCurrencyAmount(balance, account.currency, balancesHidden), colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Total gain/loss", color = colors.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                if (totalGainLoss == null) {
                    Text("Not available", color = colors.textSecondary, fontSize = 13.sp)
                } else {
                    val prefix = if (totalGainLoss > 0L) "+" else ""
                    TabularAmountText(
                        if (balancesHidden) "••••" else "$prefix${formatCurrencyAmount(totalGainLoss, account.currency)}",
                        if (totalGainLoss >= 0L) colors.positive else colors.expense,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        if (!account.isArchived) {
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = { showAdjustDialog = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = Color.White),
            ) {
                Text(if (isTrackedAsset) "Adjust recorded balance" else "Adjust current balance")
            }
        }
    }

    if (account.type == "physicalAsset") {
        PhysicalAssetGainHistoryCard(
            account = account,
            snapshot = snapshot,
            balancesHidden = balancesHidden,
        )
        PhysicalAssetTrackingSection(
            account = account,
            recordedBalance = balance,
            snapshot = snapshot,
            balancesHidden = balancesHidden,
            actions = assetActions,
        )
    } else if (account.type == "investment") {
        InvestmentTrackingSection(
            account = account,
            recordedBalance = balance,
            snapshot = snapshot,
            balancesHidden = balancesHidden,
            actions = assetActions,
        )
    }

    // Totals scope card (matching iOS totalsScopeCard)
    LedgerCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Include in totals", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(
                    if (account.includeInTotals) "Counted in Home included balances & cash flow"
                    else "Excluded from Home totals and cash flow",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                )
            }
            Switch(checked = account.includeInTotals, onCheckedChange = { onToggleIncludeInTotals(account) })
        }
    }

    val hidesGenericActivity = account.type == "physicalAsset" &&
        (snapshot.metalPurchases.any { it.accountId == account.id } || account.effectivePhysicalSubtype(snapshot) == "other")

    if (!hidesGenericActivity) {
        // 3-tile account activity metrics (matching iOS accountActivityMetrics)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AccountMetricTile(
                title = "TRANSACTIONS",
                value = accountEntries.size.toString(),
                valueColor = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            AccountMetricTile(
                title = "MONEY IN",
                value = incoming?.let { formatCurrencyAmount(it, account.currency, balancesHidden) } ?: "—",
                valueColor = colors.income,
                modifier = Modifier.weight(1f),
            )
            AccountMetricTile(
                title = "MONEY OUT",
                value = outgoing?.let { formatCurrencyAmount(it, account.currency, balancesHidden) } ?: "—",
                valueColor = colors.expense,
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (!account.isArchived) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { onOpenEditor(Editor(EditorMode.EXPENSE, account)) },
                modifier = Modifier.weight(1f),
                border = BorderStroke(1.dp, colors.divider),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            ) { Text("Expense", color = colors.accent, fontSize = 13.sp, maxLines = 1) }
            OutlinedButton(
                onClick = { onOpenEditor(Editor(EditorMode.INCOME, account)) },
                modifier = Modifier.weight(1f),
                border = BorderStroke(1.dp, colors.divider),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            ) { Text("Income", color = colors.accent, fontSize = 13.sp, maxLines = 1) }
            if (hasSameCurrencyPeer) {
                OutlinedButton(
                    onClick = { onOpenEditor(Editor(EditorMode.TRANSFER, account)) },
                    modifier = Modifier.weight(1f),
                    border = BorderStroke(1.dp, colors.divider),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                ) { Text("Transfer", color = colors.accent, fontSize = 13.sp, maxLines = 1) }
            }
        }
    }

    LedgerCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Account activity", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text("All time", color = colors.textSecondary, fontSize = 12.sp)
        }
        Spacer(Modifier.height(6.dp))
        if (accountEntries.isEmpty()) {
            Text("No transactions for this account yet.", color = colors.textSecondary, fontSize = 13.sp)
        } else {
            accountEntries.forEachIndexed { index, entry ->
                if (index > 0) HorizontalDivider(color = colors.divider)
                EntryRow(
                    entry = entry,
                    account = account,
                    balancesHidden = balancesHidden,
                    onClick = { onOpenEditor(Editor(EditorMode.EDIT_ENTRY, account, entry)) },
                )
            }
        }
    }
    if (showAdjustDialog) {
        AdjustBalanceDialog(
            account = account,
            currentBalance = balance,
            onDismiss = { showAdjustDialog = false },
            onConfirm = { targetMinor, countAsTx, note ->
                onAdjustBalance(account, targetMinor, countAsTx, note)
                showAdjustDialog = false
            },
        )
    }
}

@Composable
private fun AccountMetricTile(
    title: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = LocalLedgerColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.divider),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, color = valueColor, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(title, color = colors.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun AdjustBalanceDialog(
    account: LedgerAccount,
    currentBalance: Long,
    onDismiss: () -> Unit,
    onConfirm: (Long, Boolean, String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var text by rememberSaveable { mutableStateOf(formatAmount(currentBalance, account.currency).replace(",", "")) }
    var countAsTransaction by rememberSaveable { mutableStateOf(true) }
    var note by rememberSaveable { mutableStateOf("Balance adjustment") }
    val sep = DecimalFormatSymbols.getInstance().decimalSeparator
    val target = LedgerMoney.parseMinorUnits(text.replace(sep, '.'), account.currency)
    val delta = target?.let { it - currentBalance }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("Adjust balance", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Current: ${formatCurrencyAmount(currentBalance, account.currency)}", color = colors.textSecondary, fontSize = 13.sp)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Actual balance") },
                    prefix = { Text("${account.currency} ") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Count as transaction", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            if (countAsTransaction) "Records a balance adjustment entry" else "Updates opening balance silently",
                            color = colors.textSecondary,
                            fontSize = 11.sp,
                        )
                    }
                    Switch(checked = countAsTransaction, onCheckedChange = { countAsTransaction = it })
                }
                if (countAsTransaction) {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Note (optional)") },
                        singleLine = true,
                    )
                }
                if (delta != null && delta != 0L) {
                    val sign = if (delta > 0) "+" else ""
                    Text("Adjustment: $sign${formatCurrencyAmount(delta, account.currency)}", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = target != null && delta != 0L,
                onClick = { onConfirm(requireNotNull(target), countAsTransaction, note.trim().ifBlank { "Balance adjustment" }) },
            ) {
                Text("Save", color = colors.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun UndoDeleteBanner(entry: LedgerEntry, onUndo: () -> Unit, onDismiss: () -> Unit) {
    val colors = LocalLedgerColors.current
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.divider),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Deleted ${entry.note.ifBlank { if (entry.isExpense) "expense" else "income" }}",
                color = colors.textPrimary,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(onClick = onUndo) { Text("Undo", color = colors.accent, fontWeight = FontWeight.SemiBold) }
            TextButton(onClick = onDismiss) { Text("Dismiss", color = colors.textSecondary) }
        }
    }
}

@Composable
fun EntryRow(
    entry: LedgerEntry,
    account: LedgerAccount?,
    balancesHidden: Boolean,
    categoryPath: String? = null,
    onClick: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    val currency = account?.currency ?: "USD"
    val type = when {
        entry.loanId != null -> "Loan"
        entry.isTransfer -> "Transfer"
        entry.isExpense -> "Expense"
        else -> "Income"
    }
    val title = entry.note.trim().ifEmpty { type }
    val date = remember(entry.createdAt) { SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(entry.createdAt)) }
    val tint = if (entry.isExpense) colors.expense else colors.income
    val signedAmount = if (balancesHidden) "••••"
        else (if (entry.isExpense) "−" else "+") + formatCurrencyAmount(entry.amountMinor, currency)

    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(shape = CircleShape, color = tint.copy(alpha = 0.12f)) {
            Icon(
                if (entry.isExpense) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.padding(9.dp).size(18.dp),
                tint = tint,
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val badge = when {
                entry.loanId != null -> "Loan"
                entry.isTransfer -> "Transfer"
                else -> categoryPath
            }
            val subtitle = listOfNotNull(account?.name, badge, date).joinToString(" · ")
            Text(subtitle, color = colors.textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TabularAmountText(signedAmount, tint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun LedgerCard(content: @Composable () -> Unit) {
    val colors = LocalLedgerColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surface,
        shadowElevation = 2.dp,
        border = BorderStroke(0.75.dp, colors.divider.copy(alpha = 0.7f)),
    ) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}
