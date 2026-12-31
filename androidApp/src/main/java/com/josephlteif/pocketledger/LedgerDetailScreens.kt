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
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "${entries.size} ${if (entries.size == 1) "transaction" else "transactions"}",
            color = colors.textSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        if (typeFilter == TxTypeFilter.TRANSFER) {
            Text(
                "Transfers move money between accounts and are excluded from income/expense totals.",
                color = colors.textSecondary,
                fontSize = 12.sp,
            )
        } else {
            flows.entries.forEach { (currency, flow) ->
                if (flow != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        if (typeFilter != TxTypeFilter.INCOME) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("$currency spent", color = colors.textSecondary, fontSize = 12.sp)
                                TabularAmountText(
                                    formatCurrencyAmount(flow.expenseMinorUnits, currency, balancesHidden),
                                    colors.warning,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        if (typeFilter != TxTypeFilter.EXPENSE) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("$currency received", color = colors.textSecondary, fontSize = 12.sp)
                                TabularAmountText(
                                    formatCurrencyAmount(flow.incomeMinorUnits, currency, balancesHidden),
                                    colors.income,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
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
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(accountTypeIcon(account.type), contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                Text(accountTypeLabel(account.type), color = colors.textSecondary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
            Text(account.currency, color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            if (isTrackedAsset) "Estimated value" else "Current balance",
            color = colors.textSecondary,
            fontSize = 13.sp,
        )
        TabularAmountText(
            formatCurrencyAmount(valued, account.currency, balancesHidden),
            colors.textPrimary,
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
        )
        if (account.isArchived) {
            Text("Archived account", color = colors.warning, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        if (isTrackedAsset) {
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Recorded balance", color = colors.textPrimary, fontSize = 14.sp)
                TabularAmountText(formatCurrencyAmount(balance, account.currency, balancesHidden), colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Total gain/loss", color = colors.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                if (totalGainLoss == null) {
                    Text("Not available", color = colors.textSecondary, fontSize = 14.sp)
                } else {
                    val prefix = if (totalGainLoss > 0L) "+" else ""
                    TabularAmountText(
                        if (balancesHidden) "••••" else "$prefix${formatCurrencyAmount(totalGainLoss, account.currency)}",
                        if (totalGainLoss >= 0L) colors.positive else colors.expense,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        if (!account.isArchived) {
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { showAdjustDialog = true },
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = Color.White),
                contentPadding = PaddingValues(vertical = 12.dp),
            ) {
                Icon(LedgerIcons.Sliders, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(
                    if (isTrackedAsset) "Adjust recorded balance" else "Adjust current balance",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                )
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

    // Totals scope card (matching iOS totalsScopeCard IMG_1707 & IMG_1708)
    LedgerCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Include in totals and metrics", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (account.includeInTotals) "This account contributes to balances and spending metrics."
                    else "Excluded from Home totals and spending metrics.",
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
        val moneyInText = incoming?.let { formatCurrencyAmount(it, account.currency, balancesHidden) } ?: "—"
        val moneyOutText = outgoing?.let { formatCurrencyAmount(it, account.currency, balancesHidden) } ?: "—"
        val stackVertically = account.currency == "LBP" || moneyInText.length > 10 || moneyOutText.length > 10
        if (stackVertically) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AccountMetricTile(
                    icon = LedgerIcons.SwapHoriz,
                    iconTint = colors.accent,
                    title = "TRANSACTIONS",
                    value = accountEntries.size.toString(),
                    valueColor = colors.textPrimary,
                    modifier = Modifier.fillMaxWidth(),
                )
                AccountMetricTile(
                    icon = LedgerIcons.ArrowDownLeft,
                    iconTint = colors.income,
                    title = "MONEY IN",
                    value = moneyInText,
                    valueColor = colors.textPrimary,
                    modifier = Modifier.fillMaxWidth(),
                )
                AccountMetricTile(
                    icon = Icons.Filled.KeyboardArrowUp,
                    iconTint = colors.accent,
                    title = "MONEY OUT",
                    value = moneyOutText,
                    valueColor = colors.textPrimary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AccountMetricTile(
                    icon = LedgerIcons.SwapHoriz,
                    iconTint = colors.accent,
                    title = "TRANSACTIONS",
                    value = accountEntries.size.toString(),
                    valueColor = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                AccountMetricTile(
                    icon = LedgerIcons.ArrowDownLeft,
                    iconTint = colors.income,
                    title = "MONEY IN",
                    value = moneyInText,
                    valueColor = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                AccountMetricTile(
                    icon = Icons.Filled.KeyboardArrowUp,
                    iconTint = colors.accent,
                    title = "MONEY OUT",
                    value = moneyOutText,
                    valueColor = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
            }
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

    val accountsById = remember(snapshot.accounts) { snapshot.accounts.associateBy { it.id } }
    val entriesByTxId = remember(entries) { entries.filter { it.transactionId != null }.groupBy { it.transactionId!! } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LedgerSectionHeader("Account activity", "All time")
        LedgerCard {
            if (accountEntries.isEmpty()) {
                Text("No transactions for this account yet.", color = colors.textSecondary, fontSize = 13.sp)
            } else {
                accountEntries.forEachIndexed { index, entry ->
                    if (index > 0) HorizontalDivider(color = colors.divider)
                    val fxNote = remember(entry.id, entriesByTxId, accountsById) {
                        val siblings = entry.transactionId?.let { entriesByTxId[it] }.orEmpty()
                        val other = siblings.firstOrNull { sib ->
                            val otherCur = accountsById[sib.accountId]?.currency
                            otherCur != null && otherCur != account.currency && sib.amountMinor > 0L
                        }
                        if (other != null && entry.amountMinor > 0L) {
                            val otherCur = accountsById[other.accountId]!!.currency
                            val rate = impliedTransferRateText(entry.amountMinor, account.currency, other.amountMinor, otherCur)
                            if (rate.isNotEmpty()) "1 ${account.currency} = $rate $otherCur" else null
                        } else null
                    }
                    EntryRow(
                        entry = entry,
                        account = account,
                        balancesHidden = balancesHidden,
                        exchangeRateNote = fxNote,
                        onClick = { onOpenEditor(Editor(EditorMode.EDIT_ENTRY, account, entry)) },
                    )
                }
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
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    title: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = LocalLedgerColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = colors.surface,
        border = BorderStroke(0.75.dp, colors.divider),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
            Text(value, color = valueColor, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(title, color = colors.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    val target = parseLocalizedMinor(text, account.currency, sep)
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
fun UndoDeleteBanner(description: String, onUndo: () -> Unit, onDismiss: () -> Unit) {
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
                "Deleted $description",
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
    showTimeOnly: Boolean = false,
    exchangeRateNote: String? = null,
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
    val timestamp = remember(entry.createdAt, showTimeOnly) {
        val pattern = if (showTimeOnly) "h:mm a" else "MMM d · h:mm a"
        capitalizeDateText(SimpleDateFormat(pattern, Locale.getDefault()).format(Date(entry.createdAt)))
    }
    val icon = when {
        entry.loanId != null -> LedgerIcons.Cash
        entry.isTransfer -> LedgerIcons.SwapHoriz
        entry.isExpense -> LedgerIcons.Tag
        else -> LedgerIcons.ArrowDownLeft
    }
    val tint = when {
        entry.loanId != null -> colors.positive
        entry.isTransfer -> colors.positive
        entry.isExpense -> colors.warning
        else -> colors.income
    }
    val signedAmount = if (balancesHidden) "••••"
        else (if (entry.isExpense) "−" else "+") + formatCurrencyAmount(entry.amountMinor, currency)

    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(shape = CircleShape, color = colors.surfaceElevated) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.padding(10.dp).size(18.dp),
                tint = tint,
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val badge = when {
                entry.loanId != null -> "Loan"
                entry.isTransfer -> "Transfer"
                !categoryPath.isNullOrBlank() -> categoryPath
                else -> account?.name ?: type
            }
            val subtitle = listOfNotNull(badge, timestamp).joinToString(" · ")
            Text(subtitle, color = colors.textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!exchangeRateNote.isNullOrBlank()) {
                Text(exchangeRateNote, color = colors.textTertiary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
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
