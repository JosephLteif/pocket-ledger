package com.josephlteif.pocketledger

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.josephlteif.pocketledger.shared.LedgerMoney
import java.text.DecimalFormatSymbols

data class LoanContactUiItem(val id: String, val name: String)

private val LoanCurrencies = listOf("USD", "EUR", "LBP")

private enum class LoanDirection(val label: String, val isLent: Boolean) {
    LENT("Lent", true),
    BORROWED("Borrowed", false),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoanEditorSheet(
    accounts: List<LedgerAccount>,
    contacts: List<LoanContactUiItem>,
    busy: Boolean,
    error: String?,
    dismiss: () -> Unit,
    onAddContact: (name: String) -> Unit,
    onSaveLoan: (personName: String, currency: String, isLent: Boolean, principalMinor: Long, accountId: String?) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var direction by rememberSaveable { mutableStateOf(LoanDirection.LENT) }
    var selectedPerson by rememberSaveable { mutableStateOf(contacts.firstOrNull()?.name.orEmpty()) }
    var showAddPerson by rememberSaveable { mutableStateOf(false) }
    var newPersonName by rememberSaveable { mutableStateOf("") }
    var currency by rememberSaveable { mutableStateOf(LoanCurrencies.first()) }
    var amount by rememberSaveable { mutableStateOf("") }

    var accountId by rememberSaveable(currency) { mutableStateOf<String?>(null) }
    val resolvedPerson = selectedPerson.ifBlank { contacts.firstOrNull()?.name.orEmpty() }
    val separator = DecimalFormatSymbols.getInstance().decimalSeparator
    val minor = parseLoanAmount(amount, currency, separator)
    val amountError = validateLoanAmount(amount, currency, minor)
    val canSave = !busy && resolvedPerson.isNotBlank() && minor != null && minor > 0L && amountError == null

    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = sheetState,
        containerColor = colors.background,
    ) {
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
            LoanSheetHeaderRow(
                canSave = canSave,
                busy = busy,
                onCancel = dismiss,
                onSave = {
                    onSaveLoan(resolvedPerson.trim(), currency, direction.isLent, requireNotNull(minor), accountId)
                },
            )
            LoanDirectionSelector(selected = direction, onSelect = { direction = it })
            LoanPersonCard(
                contacts = contacts,
                selectedPerson = resolvedPerson,
                showAddPerson = showAddPerson || (contacts.isEmpty() && resolvedPerson.isBlank()),
                newPersonName = newPersonName,
                busy = busy,
                onSelectPerson = { selectedPerson = it },
                onToggleAddPerson = { showAddPerson = !showAddPerson },
                onNewPersonNameChange = { newPersonName = it },
                onSaveNewPerson = { trimmed ->
                    onAddContact(trimmed)
                    selectedPerson = trimmed
                    newPersonName = ""
                    showAddPerson = false
                },
            )
            LoanAmountCurrencyCard(
                currency = currency,
                amount = amount,
                separator = separator,
                amountError = amountError,
                onSelectCurrency = { currency = it },
                onAmountChange = { amount = it },
            )
            Text(if (direction.isLent) "Lend from" else "Receive into", color = colors.textPrimary)
            PaymentAccounts(accounts.filter { it.canSettle(currency) }, accountId, { accountId = it }, optional = true)
            if (error != null) {
                Text(error, color = colors.expense, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
    }
}

@Composable
fun LoanContactsCard(
    contacts: List<LoanContactUiItem>,
    onAddContact: (String) -> Unit,
    onDeleteContact: (LoanContactUiItem) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var showAddInput by rememberSaveable { mutableStateOf(false) }
    var draftName by rememberSaveable { mutableStateOf("") }

    LedgerCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("People", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { showAddInput = !showAddInput }) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.accent)
                Spacer(Modifier.width(4.dp))
                Text(if (showAddInput) "Close" else "Add person", color = colors.accent, fontWeight = FontWeight.SemiBold)
            }
        }
        if (showAddInput) {
            Spacer(Modifier.height(6.dp))
            InlineAddPersonRow(
                value = draftName,
                enabled = true,
                onValueChange = { draftName = it },
                onSave = { trimmed ->
                    onAddContact(trimmed)
                    draftName = ""
                    showAddInput = false
                },
            )
            Spacer(Modifier.height(8.dp))
        }
        if (contacts.isEmpty()) {
            Text("No people added yet.", color = colors.textSecondary, fontSize = 13.sp)
        } else {
            contacts.forEachIndexed { index, contact ->
                if (index > 0) HorizontalDivider(color = colors.divider)
                LoanContactRow(contact = contact, onDelete = { onDeleteContact(contact) })
            }
        }
    }
}

@Composable
private fun LoanContactRow(
    contact: LoanContactUiItem,
    onDelete: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(shape = CircleShape, color = colors.accent.copy(alpha = 0.12f)) {
            Icon(
                imageVector = Icons.Filled.Person,
                contentDescription = null,
                modifier = Modifier.padding(7.dp).size(16.dp),
                tint = colors.accent,
            )
        }
        Text(
            text = contact.name,
            color = colors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = "Delete ${contact.name}",
                tint = colors.textSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun LoanSheetHeaderRow(
    canSave: Boolean,
    busy: Boolean,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TextButton(enabled = !busy, onClick = onCancel) {
            Text("Cancel", color = colors.textSecondary)
        }
        Text(
            text = "New loan",
            color = colors.textPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        Button(
            enabled = canSave,
            onClick = onSave,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Text(if (busy) "Saving…" else "Save", fontWeight = FontWeight.SemiBold)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoanDirectionSelector(
    selected: LoanDirection,
    onSelect: (LoanDirection) -> Unit,
) {
    val colors = LocalLedgerColors.current
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        LoanDirection.entries.forEachIndexed { index, option ->
            SegmentedButton(
                selected = selected == option,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = LoanDirection.entries.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = colors.accent.copy(alpha = 0.16f),
                    activeContentColor = colors.accent,
                    activeBorderColor = colors.accent,
                    inactiveContainerColor = colors.surface,
                    inactiveContentColor = colors.textPrimary,
                    inactiveBorderColor = colors.divider,
                ),
                label = { Text(option.label, fontSize = 13.sp, fontWeight = FontWeight.Medium) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoanPersonCard(
    contacts: List<LoanContactUiItem>,
    selectedPerson: String,
    showAddPerson: Boolean,
    newPersonName: String,
    busy: Boolean,
    onSelectPerson: (String) -> Unit,
    onToggleAddPerson: () -> Unit,
    onNewPersonNameChange: (String) -> Unit,
    onSaveNewPerson: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var expanded by rememberSaveable { mutableStateOf(false) }

    LedgerCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Person", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            if (contacts.isNotEmpty()) {
                TextButton(enabled = !busy, onClick = onToggleAddPerson) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp), tint = colors.accent)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (showAddPerson) "Hide" else "Add person",
                        color = colors.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        if (contacts.isNotEmpty() || selectedPerson.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            ExposedDropdownMenuBox(
                expanded = expanded && contacts.isNotEmpty(),
                onExpandedChange = { if (contacts.isNotEmpty() && !busy) expanded = it },
            ) {
                OutlinedTextField(
                    value = selectedPerson,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    placeholder = { Text("Select person") },
                    leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null, tint = colors.accent) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded && contacts.isNotEmpty()) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                )
                ExposedDropdownMenu(
                    expanded = expanded && contacts.isNotEmpty(),
                    onDismissRequest = { expanded = false },
                ) {
                    contacts.forEach { contact ->
                        DropdownMenuItem(
                            text = { Text(contact.name) },
                            trailingIcon = if (contact.name == selectedPerson) {
                                { Icon(Icons.Filled.Check, contentDescription = null, tint = colors.accent) }
                            } else {
                                null
                            },
                            onClick = {
                                onSelectPerson(contact.name)
                                expanded = false
                            },
                        )
                    }
                }
            }
        }
        if (showAddPerson) {
            Spacer(Modifier.height(10.dp))
            InlineAddPersonRow(
                value = newPersonName,
                enabled = !busy,
                onValueChange = onNewPersonNameChange,
                onSave = onSaveNewPerson,
            )
        }
    }
}

@Composable
private fun InlineAddPersonRow(
    value: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    onSave: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val trimmed = value.trim()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            label = { Text("New person name") },
            leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null, tint = colors.textSecondary) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        )
        Button(
            onClick = { if (trimmed.isNotEmpty()) onSave(trimmed) },
            enabled = enabled && trimmed.isNotEmpty(),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Save person", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun LoanAmountCurrencyCard(
    currency: String,
    amount: String,
    separator: Char,
    amountError: String?,
    onSelectCurrency: (String) -> Unit,
    onAmountChange: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Text("Currency", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LoanCurrencies.forEach { code ->
                FilterChip(
                    selected = currency == code,
                    onClick = { onSelectCurrency(code) },
                    label = { Text(code) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.accent.copy(alpha = 0.16f),
                        selectedLabelColor = colors.accent,
                    ),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Principal amount", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = amount,
            onValueChange = onAmountChange,
            modifier = Modifier.fillMaxWidth(),
            textStyle = LocalTextStyle.current.copy(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
            prefix = {
                Text(
                    "$currency ",
                    color = colors.textSecondary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                )
            },
            placeholder = {
                Text(
                    if (currency == "LBP") "0" else "0${separator}00",
                    fontSize = 26.sp,
                    color = colors.textSecondary.copy(alpha = 0.5f),
                )
            },
            isError = amountError != null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        if (amountError != null) {
            Spacer(Modifier.height(6.dp))
            Text(amountError, color = colors.expense, fontSize = 12.sp)
        }
    }
}

private fun parseLoanAmount(amount: String, currency: String, separator: Char): Long? {
    if (amount.isBlank()) return null
    return LedgerMoney.parseMinorUnits(amount.replace(separator, '.'), currency)
}

private fun validateLoanAmount(amount: String, currency: String, minor: Long?): String? = when {
    amount.isBlank() -> null
    minor == null && currency == "LBP" -> "Enter a whole number in LBP."
    minor == null -> "Enter an amount with up to two decimal places."
    minor <= 0L -> "Enter an amount above zero."
    else -> null
}
