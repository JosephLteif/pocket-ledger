package com.josephlteif.pocketledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.josephlteif.pocketledger.shared.LedgerConversion
import com.josephlteif.pocketledger.shared.LedgerStoreReducers
import java.text.DecimalFormatSymbols
import kotlin.math.abs

private const val PhysicalAssetType = "physicalAsset"
private val AccountTypeChoices = listOf("cash", "bankAccount", "loan", PhysicalAssetType, "investment")
private val CurrencyChoices = listOf("USD", "EUR", "LBP")
private val MetalChoices = listOf("gold" to "Gold", "silver" to "Silver")
private val MetalUnitChoices = listOf("gram" to "Grams (g)", "ounce" to "Troy oz (oz)")

data class AccountSaveRequest(
    val existing: LedgerAccount?,
    val name: String,
    val openingMinor: Long,
    val currency: String,
    val type: String,
    val includeInTotals: Boolean,
    val isArchived: Boolean,
    val metalType: String? = null,
    val metalUnit: String? = null,
    val metalQuantity: String? = null,
    val metalSpotMinor: Long? = null,
    val physicalAssetSubtype: String? = null,
)

private data class MetalValuation(
    val spotMinor: Long?,
    val estimatedMinor: Long?,
    val gainLossMinor: Long?,
    val qtyError: String?,
    val spotError: String?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountEditorSheet(
    existing: LedgerAccount?,
    initialType: String = "cash",
    initialMetalType: String? = null,
    initialMetalUnit: String? = null,
    initialMetalQuantity: String? = null,
    initialMetalSpotMinor: Long? = null,
    busy: Boolean,
    error: String?,
    dismiss: () -> Unit,
    onSave: (AccountSaveRequest) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val sheetState = rememberExpandedSheetState()
    val separator = DecimalFormatSymbols.getInstance().decimalSeparator

    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var currency by rememberSaveable(existing?.id) { mutableStateOf(existing?.currency ?: "USD") }
    var accountType by rememberSaveable(existing?.id, initialType) { mutableStateOf(existing?.type ?: initialType) }
    var amount by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.let { formatRawAccountMinor(it.openingMinor, it.currency) }.orEmpty())
    }
    var includeInTotals by rememberSaveable(existing?.id) { mutableStateOf(existing?.includeInTotals ?: true) }
    var isArchived by rememberSaveable(existing?.id) { mutableStateOf(existing?.isArchived ?: false) }
    var metalType by rememberSaveable(existing?.id, initialMetalType) { mutableStateOf(initialMetalType ?: existing?.physicalAssetSubtype ?: "gold") }
    var physicalSubtype by rememberSaveable(existing?.id) {
        mutableStateOf(existing?.physicalAssetSubtype ?: initialMetalType ?: "gold")
    }
    var metalUnit by rememberSaveable(existing?.id, initialMetalUnit) { mutableStateOf(initialMetalUnit ?: "gram") }
    var metalQty by rememberSaveable(existing?.id, initialMetalQuantity) { mutableStateOf(initialMetalQuantity.orEmpty()) }
    var metalSpot by rememberSaveable(existing?.id, initialMetalSpotMinor) {
        mutableStateOf(initialMetalSpotMinor?.let { formatRawAccountMinor(it, existing?.currency ?: "USD") }.orEmpty())
    }

    val isPhysicalAsset = accountType == PhysicalAssetType
    val openingMinor = parseOpeningMinor(amount, currency, separator)
    val amountError = validateOpeningAmount(amount, currency, openingMinor)
    val valuation = evaluateMetalValuation(metalQty, metalSpot, currency, separator, openingMinor)
    val canSave = LedgerStoreReducers.validateAccountName(name) &&
        LedgerStoreReducers.validateAccountOpeningBalance(existing?.currency ?: currency, currency) &&
        isAccountFormValid(name, openingMinor, amountError, isPhysicalAsset, valuation) && !busy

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
            AccountSheetHeader(
                title = accountSheetTitle(existing, accountType),
                canSave = canSave,
                busy = busy,
                onCancel = dismiss,
                onSave = {
                    onSave(
                        buildSaveRequest(
                            existing = existing,
                            name = name,
                            openingMinor = requireNotNull(openingMinor),
                            currency = currency,
                            accountType = accountType,
                            includeInTotals = includeInTotals,
                            isArchived = isArchived,
                            metalType = metalType,
                            metalUnit = metalUnit,
                            metalQty = metalQty,
                            separator = separator,
                            spotMinor = valuation.spotMinor,
                        ).copy(physicalAssetSubtype = if (isPhysicalAsset) physicalSubtype else null),
                    )
                },
            )
            AccountDetailsCard(
                name = name,
                onNameChange = { name = it },
                currency = currency,
                currencyEditable = existing == null,
                onCurrencyChange = { currency = it },
                accountType = accountType,
                onAccountTypeChange = { accountType = it },
                amount = amount,
                onAmountChange = { amount = it },
                separator = separator,
                amountError = amountError,
            )
            if (isPhysicalAsset) {
                LedgerCard {
                    Text("Physical asset type", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf("gold" to "Gold", "silver" to "Silver", "other" to "Other").forEachIndexed { idx, (code, label) ->
                            SegmentedButton(
                                selected = physicalSubtype == code,
                                onClick = {
                                    physicalSubtype = code
                                    if (code == "gold" || code == "silver") metalType = code
                                },
                                shape = SegmentedButtonDefaults.itemShape(idx, 3),
                                label = { Text(label, fontSize = 12.sp) },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (physicalSubtype == "other") "Track estimated market value and partial % sales on the account screen."
                        else "Add purchases by weight, purity, and spot price on the account screen.",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                    )
                }
            }
            AccountSettingsCard(
                includeInTotals = includeInTotals,
                onIncludeInTotalsChange = { includeInTotals = it },
                showArchived = existing != null,
                isArchived = isArchived,
                onArchivedChange = { isArchived = it },
            )
            if (error != null) {
                Text(error, color = colors.expense, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
    }
}

@Composable
private fun AccountSheetHeader(
    title: String,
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
            text = title,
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

@Composable
private fun AccountDetailsCard(
    name: String,
    onNameChange: (String) -> Unit,
    currency: String,
    currencyEditable: Boolean,
    onCurrencyChange: (String) -> Unit,
    accountType: String,
    onAccountTypeChange: (String) -> Unit,
    amount: String,
    onAmountChange: (String) -> Unit,
    separator: Char,
    amountError: String?,
) {
    val colors = LocalLedgerColors.current
    val isPhysicalAsset = accountType == PhysicalAssetType
    LedgerCard {
        Text("Account details", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Account name") },
            placeholder = { Text(if (isPhysicalAsset) "Gold reserve" else "Cash") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            singleLine = true,
        )
        if (currencyEditable) {
            Spacer(Modifier.height(12.dp))
            CurrencySelectorRow(currency = currency, onSelect = onCurrencyChange)
        }
        Spacer(Modifier.height(12.dp))
        AccountTypeDropdown(selectedType = accountType, onSelect = onAccountTypeChange)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = amount,
            onValueChange = onAmountChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(if (isPhysicalAsset) "Cost basis / recorded balance" else "Opening balance") },
            prefix = { Text("$currency ") },
            placeholder = { Text(if (currency == "LBP") "0" else "0${separator}00") },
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

@Composable
private fun CurrencySelectorRow(currency: String, onSelect: (String) -> Unit) {
    val colors = LocalLedgerColors.current
    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = colors.accent.copy(alpha = 0.16f),
        selectedLabelColor = colors.accent,
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Currency", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CurrencyChoices.forEach { code ->
                FilterChip(
                    selected = currency == code,
                    onClick = { onSelect(code) },
                    label = { Text(code) },
                    colors = chipColors,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountTypeDropdown(
    selectedType: String,
    onSelect: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
    ) {
        OutlinedTextField(
            value = accountTypeLabel(selectedType),
            onValueChange = {},
            readOnly = true,
            label = { Text("Account type") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable),
            singleLine = true,
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = colors.surface,
        ) {
            AccountTypeChoices.forEach { type ->
                DropdownMenuItem(
                    text = { Text(accountTypeLabel(type), color = colors.textPrimary) },
                    onClick = {
                        onSelect(type)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun PreciousMetalCard(
    currency: String,
    separator: Char,
    metalType: String,
    onMetalTypeChange: (String) -> Unit,
    metalUnit: String,
    onMetalUnitChange: (String) -> Unit,
    quantity: String,
    onQuantityChange: (String) -> Unit,
    spotPrice: String,
    onSpotPriceChange: (String) -> Unit,
    valuation: MetalValuation,
) {
    val colors = LocalLedgerColors.current
    val unitSuffix = if (metalUnit == "ounce") "oz" else "g"
    LedgerCard {
        Text("Precious metal tracking", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        MetalSegmentedRow(selectedMetal = metalType, onSelect = onMetalTypeChange)
        Spacer(Modifier.height(10.dp))
        MetalUnitChipRow(selectedUnit = metalUnit, onSelect = onMetalUnitChange)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = quantity,
            onValueChange = onQuantityChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Quantity ($unitSuffix)") },
            placeholder = { Text("10${separator}5") },
            isError = valuation.qtyError != null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        if (valuation.qtyError != null) {
            Spacer(Modifier.height(4.dp))
            Text(valuation.qtyError, color = colors.expense, fontSize = 12.sp)
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = spotPrice,
            onValueChange = onSpotPriceChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Current spot price per unit") },
            prefix = { Text("$currency ") },
            placeholder = { Text(if (currency == "LBP") "0" else "0${separator}00") },
            isError = valuation.spotError != null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        if (valuation.spotError != null) {
            Spacer(Modifier.height(4.dp))
            Text(valuation.spotError, color = colors.expense, fontSize = 12.sp)
        }
        if (valuation.estimatedMinor != null) {
            Spacer(Modifier.height(12.dp))
            MetalValuationPreview(
                estimatedMinor = valuation.estimatedMinor,
                gainLossMinor = valuation.gainLossMinor,
                currency = currency,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MetalSegmentedRow(
    selectedMetal: String,
    onSelect: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        MetalChoices.forEachIndexed { index, (code, label) ->
            SegmentedButton(
                selected = selectedMetal == code,
                onClick = { onSelect(code) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = MetalChoices.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = colors.accent.copy(alpha = 0.16f),
                    activeContentColor = colors.accent,
                    activeBorderColor = colors.accent,
                    inactiveContainerColor = colors.surface,
                    inactiveContentColor = colors.textPrimary,
                    inactiveBorderColor = colors.divider,
                ),
                label = { Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium) },
            )
        }
    }
}

@Composable
private fun MetalUnitChipRow(
    selectedUnit: String,
    onSelect: (String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = colors.accent.copy(alpha = 0.16f),
        selectedLabelColor = colors.accent,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MetalUnitChoices.forEach { (code, label) ->
            FilterChip(
                selected = selectedUnit == code,
                onClick = { onSelect(code) },
                label = { Text(label) },
                colors = chipColors,
            )
        }
    }
}

@Composable
private fun MetalValuationPreview(
    estimatedMinor: Long,
    gainLossMinor: Long?,
    currency: String,
) {
    val colors = LocalLedgerColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.divider),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Estimated value", color = colors.textSecondary, fontSize = 12.sp)
                Text(
                    text = formatCurrencyAmount(estimatedMinor, currency),
                    color = colors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (gainLossMinor != null) {
                val isGain = gainLossMinor >= 0L
                val prefix = if (isGain) "+" else "−"
                val tint = if (isGain) colors.positive else colors.expense
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Gain / loss vs cost basis", color = colors.textSecondary, fontSize = 12.sp)
                    Text(
                        text = "$prefix${formatCurrencyAmount(abs(gainLossMinor), currency)}",
                        color = tint,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountSettingsCard(
    includeInTotals: Boolean,
    onIncludeInTotalsChange: (Boolean) -> Unit,
    showArchived: Boolean,
    isArchived: Boolean,
    onArchivedChange: (Boolean) -> Unit,
) {
    val colors = LocalLedgerColors.current
    LedgerCard {
        Text("Settings", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        SettingsSwitchRow("Include in totals", includeInTotals, onIncludeInTotalsChange)
        if (showArchived) {
            SettingsSwitchRow("Archived", isArchived, onArchivedChange)
        }
    }
}

@Composable
private fun SettingsSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val colors = LocalLedgerColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun accountSheetTitle(existing: LedgerAccount?, accountType: String): String = when {
    existing != null -> "Edit account"
    accountType == PhysicalAssetType -> "New physical asset"
    else -> "New account"
}

private fun parseOpeningMinor(amount: String, currency: String, separator: Char): Long? {
    if (amount.isBlank()) return 0L
    return parseLocalizedMinor(amount, currency, separator)
}

private fun validateOpeningAmount(amount: String, currency: String, minor: Long?): String? = when {
    amount.isBlank() -> null
    minor == null && currency == "LBP" -> "Enter a whole number in LBP."
    minor == null -> "Enter an amount with up to two decimal places."
    else -> null
}

private fun evaluateMetalValuation(
    qtyText: String,
    spotText: String,
    currency: String,
    separator: Char,
    costBasisMinor: Long?,
): MetalValuation {
    val parsedQty = tradeQuantity(qtyText.trim().replace(separator, '.'))
    val qtyError = if (qtyText.isNotBlank() && parsedQty == null) "Enter a positive quantity." else null
    val parsedSpot = if (spotText.isBlank()) null
        else parseLocalizedMinor(spotText, currency, separator)
    val spotError = when {
        spotText.isBlank() -> null
        parsedSpot == null && currency == "LBP" -> "Enter a whole number in LBP."
        parsedSpot == null -> "Enter a price with up to two decimal places."
        parsedSpot <= 0L -> "Enter a spot price above zero."
        else -> null
    }
    val validSpot = parsedSpot?.takeIf { it > 0L }
    val estimated = if (parsedQty != null && validSpot != null) {
        LedgerConversion.assetValueMinor(parsedQty.toPlainString(), validSpot)
            ?: return MetalValuation(validSpot, null, null, null, "Estimated value is out of range.")
    } else null
    val gainLoss = if (estimated != null && costBasisMinor != null) estimated - costBasisMinor else null
    return MetalValuation(validSpot, estimated, gainLoss, qtyError, spotError)
}

private fun isAccountFormValid(
    name: String,
    openingMinor: Long?,
    amountError: String?,
    isPhysicalAsset: Boolean,
    valuation: MetalValuation,
): Boolean {
    if (name.isBlank() || openingMinor == null || amountError != null) return false
    if (!isPhysicalAsset) return true
    return valuation.qtyError == null && valuation.spotError == null
}

private fun buildSaveRequest(
    existing: LedgerAccount?,
    name: String,
    openingMinor: Long,
    currency: String,
    accountType: String,
    includeInTotals: Boolean,
    isArchived: Boolean,
    metalType: String,
    metalUnit: String,
    metalQty: String,
    separator: Char,
    spotMinor: Long?,
): AccountSaveRequest {
    val isPhysicalAsset = accountType == PhysicalAssetType
    val normalizedQty = metalQty.trim().replace(separator, '.').takeIf { it.isNotEmpty() }
    return AccountSaveRequest(
        existing = existing,
        name = LedgerStoreReducers.normalizeAccountName(name),
        openingMinor = openingMinor,
        currency = currency,
        type = accountType,
        includeInTotals = includeInTotals,
        isArchived = isArchived,
        metalType = if (isPhysicalAsset) metalType else null,
        metalUnit = if (isPhysicalAsset) metalUnit else null,
        metalQuantity = if (isPhysicalAsset) normalizedQty else null,
        metalSpotMinor = if (isPhysicalAsset) spotMinor else null,
    )
}

private fun formatRawAccountMinor(minorUnits: Long, currency: String): String {
    if (currency == "LBP") return minorUnits.toString()
    val sign = if (minorUnits < 0L) "-" else ""
    val absVal = abs(minorUnits)
    val whole = absVal / 100L
    val frac = (absVal % 100L).toString().padStart(2, '0')
    return "$sign$whole.$frac"
}
