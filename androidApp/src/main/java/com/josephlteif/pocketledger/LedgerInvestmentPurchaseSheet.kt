package com.josephlteif.pocketledger

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DecimalFormatSymbols
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvestmentPurchaseSheet(
    accounts: List<LedgerAccount>,
    busy: Boolean,
    error: String?,
    dismiss: () -> Unit,
    onCreateInvestmentAccount: () -> Unit,
    onSavePurchase: (from: LedgerAccount, investment: LedgerAccount, amountMinor: Long, note: String, createdAt: Long) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val sheetState = rememberExpandedSheetState()
    val investmentAccounts = remember(accounts) { accounts.filter { !it.isArchived && it.type == "investment" } }
    var selectedInvestmentId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedInvestment = investmentAccounts.firstOrNull { it.id == selectedInvestmentId }

    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = sheetState,
        containerColor = colors.background,
    ) {
        if (selectedInvestment == null) {
            InvestmentAccountChooserStep(
                investmentAccounts = investmentAccounts,
                onSelect = { selectedInvestmentId = it.id },
                onCreateAccount = onCreateInvestmentAccount,
                onCancel = dismiss,
            )
        } else {
            InvestmentPurchaseFormStep(
                investmentAccount = selectedInvestment,
                fundingAccounts = accounts.filter { !it.isArchived && it.isCashOrBank() && it.currency == selectedInvestment.currency },
                busy = busy,
                error = error,
                onBack = { selectedInvestmentId = null },
                onCancel = dismiss,
                onSave = { from, amountMinor, note, dateMillis ->
                    onSavePurchase(from, selectedInvestment, amountMinor, note, dateMillis)
                },
            )
        }
    }
}

@Composable
private fun InvestmentAccountChooserStep(
    investmentAccounts: List<LedgerAccount>,
    onSelect: (LedgerAccount) -> Unit,
    onCreateAccount: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel) { Text("Cancel", color = colors.textSecondary) }
            Text(
                "Investment purchase",
                color = colors.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.size(64.dp))
        }
        Text("Choose an account", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        LedgerCard {
            investmentAccounts.forEachIndexed { idx, acc ->
                if (idx > 0) HorizontalDivider(color = colors.divider)
                Row(
                    Modifier.fillMaxWidth().clickable { onSelect(acc) }.padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(LedgerIcons.TrendUp, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(20.dp))
                    Column(Modifier.weight(1f)) {
                        Text(acc.name, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text(acc.currency, color = colors.textSecondary, fontSize = 12.sp)
                    }
                }
            }
            if (investmentAccounts.isNotEmpty()) HorizontalDivider(color = colors.divider)
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onCreateAccount).padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(20.dp))
                Text("Create account", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
        Text(
            "A purchase moves money into an investment account. It is a transfer and does not count as spending.",
            color = colors.textSecondary,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InvestmentPurchaseFormStep(
    investmentAccount: LedgerAccount,
    fundingAccounts: List<LedgerAccount>,
    busy: Boolean,
    error: String?,
    onBack: () -> Unit,
    onCancel: () -> Unit,
    onSave: (from: LedgerAccount, amountMinor: Long, note: String, dateMillis: Long) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val separator = DecimalFormatSymbols.getInstance().decimalSeparator
    var amountText by rememberSaveable { mutableStateOf("") }
    var purchaseDate by remember { mutableStateOf(LocalDate.now()) }
    var note by rememberSaveable { mutableStateOf("") }
    var fromAccountId by rememberSaveable { mutableStateOf(fundingAccounts.firstOrNull()?.id.orEmpty()) }
    var fundingExpanded by remember { mutableStateOf(false) }

    val fromAccount = fundingAccounts.firstOrNull { it.id == fromAccountId }
    val amountMinor = remember(amountText, investmentAccount.currency) {
        parseLocalizedMinor(amountText, investmentAccount.currency, separator)
    }
    val canSave = !busy && amountMinor != null && amountMinor > 0L && fromAccount != null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(enabled = !busy, onClick = onBack) { Text("Back", color = colors.textSecondary) }
            Text("Investment purchase", color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Button(
                enabled = canSave,
                onClick = {
                    onSave(
                        requireNotNull(fromAccount),
                        requireNotNull(amountMinor),
                        note.trim().ifBlank { "Investment purchase" },
                        localDateToEpochMillis(purchaseDate),
                    )
                },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = MaterialTheme.colorScheme.onPrimary),
            ) { Text(if (busy) "Saving…" else "Save", fontWeight = FontWeight.SemiBold) }
        }
        Text("Investment purchase", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        LedgerCard {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Investment account", color = colors.textPrimary, fontSize = 15.sp)
                Text(investmentAccount.name, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Amount invested (${investmentAccount.currency})") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            LedgerDatePickerRow(label = "Purchase date", date = purchaseDate, onDateSelected = { purchaseDate = it })
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Note (optional)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text("Funding", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        LedgerCard {
            if (fundingAccounts.isEmpty()) {
                Text("No active ${investmentAccount.currency} cash or bank accounts available.", color = colors.warning, fontSize = 13.sp)
            } else {
                ExposedDropdownMenuBox(expanded = fundingExpanded, onExpandedChange = { fundingExpanded = it }) {
                    OutlinedTextField(
                        value = fromAccount?.let { "${it.name} (${it.currency})" } ?: "Choose account",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Paid from") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fundingExpanded) },
                        modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                    )
                    ExposedDropdownMenu(expanded = fundingExpanded, onDismissRequest = { fundingExpanded = false }) {
                        fundingAccounts.forEach { acc ->
                            DropdownMenuItem(
                                text = { Text("${acc.name} (${acc.currency})") },
                                onClick = { fromAccountId = acc.id; fundingExpanded = false },
                            )
                        }
                    }
                }
            }
        }
        Text(
            "Moves money from a cash or bank account in ${investmentAccount.currency} into this investment. This is a transfer, not an expense. Update gain/loss separately from the investment account.",
            color = colors.textSecondary,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        if (error != null) {
            Text(error, color = colors.expense, fontSize = 13.sp)
        }
    }
}
