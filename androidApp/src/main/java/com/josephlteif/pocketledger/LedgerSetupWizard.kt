package com.josephlteif.pocketledger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val StarterCategoryNames = listOf("Food", "Bills", "Transport", "Shopping")

data class SetupAccountDraft(
    val name: String,
    val type: String,
    val currency: String,
    val openingMinor: Long,
    val addStarterCategories: Boolean,
)

object LedgerSetupLogic {
    fun shouldShowSetupWizard(snapshot: LedgerSnapshot, setupCompleted: Boolean): Boolean =
        !setupCompleted &&
            snapshot.accounts.isEmpty() &&
            snapshot.categories.isEmpty() &&
            snapshot.entries.isEmpty()

    fun validateDraft(
        name: String,
        type: String,
        currency: String,
        openingBalanceText: String,
        addStarterCategories: Boolean,
    ): Pair<SetupAccountDraft?, String?> {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null to "Enter a name for your first account."
        val raw = openingBalanceText.trim().ifEmpty { "0" }
        val openingMinor = parseLocalizedMinor(raw, currency)
            ?: return null to "Enter a valid opening balance."
        return SetupAccountDraft(trimmed, type, currency, openingMinor, addStarterCategories) to null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupWizardScreen(
    onCreateFirstLedger: (SetupAccountDraft) -> Unit,
    onOpenImportBackup: () -> Unit,
    onSkip: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    var showAccountForm by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.background),
                title = {
                    Text(
                        if (showAccountForm) "First account" else "Welcome to Pocket Ledger",
                        color = colors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 20.sp,
                    )
                },
                navigationIcon = {
                    if (showAccountForm) {
                        TextButton(onClick = { showAccountForm = false }) { Text("Back") }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!showAccountForm) {
                SetupWelcomeStep(
                    onStartFresh = { showAccountForm = true },
                    onImport = onOpenImportBackup,
                    onSkip = onSkip,
                )
            } else {
                SetupAccountFormStep(onCreateFirstLedger = onCreateFirstLedger)
            }
        }
    }
}

@Composable
private fun SetupWelcomeStep(
    onStartFresh: () -> Unit,
    onImport: () -> Unit,
    onSkip: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Text("Get started", color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            "Track accounts, budgets, loans, physical assets, investments, and receipts completely offline.",
            color = colors.textSecondary,
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onStartFresh, modifier = Modifier.fillMaxWidth()) {
            Text("Create my first account", fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))
        androidx.compose.material3.FilledTonalButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
            Text("Import existing history")
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "You can review imported entries before adding them.",
            color = colors.textSecondary,
            fontSize = 12.sp,
        )
    }
    TextButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
        Text("Skip for now", color = colors.textSecondary)
    }
}

@Composable
private fun SetupAccountFormStep(onCreateFirstLedger: (SetupAccountDraft) -> Unit) {
    val colors = LocalLedgerColors.current
    var accountName by remember { mutableStateOf("Cash") }
    var accountType by remember { mutableStateOf("cash") }
    var currency by remember { mutableStateOf("USD") }
    var openingBalance by remember { mutableStateOf("0") }
    var addStarterCategories by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    val accountTypes = listOf("cash" to "Cash", "bankAccount" to "Bank", "physicalAsset" to "Asset", "investment" to "Investment")
    val currencies = listOf("USD", "LBP", "EUR")

    LedgerCard {
        Text("Start fresh", color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = accountName,
            onValueChange = { accountName = it; error = null },
            label = { Text("Account name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            accountTypes.forEach { (key, label) ->
                FilterChip(selected = accountType == key, onClick = { accountType = key }, label = { Text(label) })
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            currencies.forEach { c ->
                FilterChip(selected = currency == c, onClick = { currency = c; error = null }, label = { Text(c) })
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = openingBalance,
            onValueChange = { openingBalance = it; error = null },
            label = { Text("Opening balance ($currency)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    LedgerCard {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Add starter categories", color = colors.textPrimary, fontWeight = FontWeight.Medium, fontSize = 14.sp)
            Switch(checked = addStarterCategories, onCheckedChange = { addStarterCategories = it })
        }
        Text(
            "Food, Bills, Transport, and Shopping will be created as top-level categories.",
            color = colors.textSecondary,
            fontSize = 12.sp,
        )
    }

    if (error != null) {
        Text(error.orEmpty(), color = colors.expense, fontSize = 13.sp)
    }

    Button(
        onClick = {
            val (draft, validationError) = LedgerSetupLogic.validateDraft(
                accountName, accountType, currency, openingBalance, addStarterCategories,
            )
            if (draft != null) onCreateFirstLedger(draft) else error = validationError
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Create ledger")
    }
}
