package com.josephlteif.pocketledger

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.josephlteif.pocketledger.shared.ExchangeRateSpec
import com.josephlteif.pocketledger.shared.LedgerConversion
import java.math.BigDecimal
import java.math.RoundingMode

private val RateCurrencies = listOf("USD", "LBP", "EUR")

@Composable
fun ExchangeRatesMainScreen(
    items: List<ExchangeRateUiItem>,
    onSave: (base: String, quote: String, rateText: String) -> Unit,
    onDelete: (ExchangeRateUiItem) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var showSheet by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ExchangeRateUiItem?>(null) }
    var deleteTarget by remember { mutableStateOf<ExchangeRateUiItem?>(null) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PlanningHeaderRow(
            title = "Exchange rates",
            subtitle = "Custom saved conversion rates",
            actionLabel = "Add",
            onAction = { editing = null; showSheet = true },
        )
        LedgerSectionHeader("Saved rates", "${items.size}")
        if (items.isEmpty()) {
            LedgerCard {
                Text("No custom rates", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Add a rate to reuse it as the starting value for mixed-currency transactions and loans.",
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                )
            }
        } else {
            LedgerCard {
                items.forEachIndexed { idx, rate ->
                    if (idx > 0) HorizontalDivider(color = colors.divider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editing = rate; showSheet = true }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(LedgerIcons.SwapHoriz, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "1 ${rate.baseCurrency} = ${rate.rateText} ${rate.quoteCurrency}",
                                color = colors.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text("Custom saved rate", color = colors.textSecondary, fontSize = 12.sp)
                        }
                        IconButton(onClick = { deleteTarget = rate }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete rate", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.textSecondary)
                    }
                }
            }
            Text(
                "A rate means how many quote-currency units equal one base-currency unit. Saving a reverse pair replaces the existing pair.",
                color = colors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        LedgerCard {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { editing = null; showSheet = true }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                Text("Add exchange rate", color = colors.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (showSheet) {
        ExchangeRateEditorSheet(
            existing = editing,
            existingRates = items,
            onDismiss = { showSheet = false; editing = null },
            onConfirm = { base, quote, rateText ->
                onSave(base, quote, rateText)
                showSheet = false
                editing = null
            },
        )
    }
    deleteTarget?.let { target ->
        LedgerConfirmDialog(
            title = "Delete exchange rate?",
            body = "Remove the saved rate for ${target.baseCurrency} → ${target.quoteCurrency}?",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = { onDelete(target); deleteTarget = null },
            onDismiss = { deleteTarget = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExchangeRateEditorSheet(
    existing: ExchangeRateUiItem?,
    existingRates: List<ExchangeRateUiItem>,
    onDismiss: () -> Unit,
    onConfirm: (base: String, quote: String, rateText: String) -> Unit,
) {
    val colors = LocalLedgerColors.current
    var base by rememberSaveable(existing?.id) { mutableStateOf(existing?.baseCurrency ?: "USD") }
    var quote by rememberSaveable(existing?.id) { mutableStateOf(existing?.quoteCurrency ?: "LBP") }
    var rateText by rememberSaveable(existing?.id) { mutableStateOf(existing?.rateText.orEmpty()) }
    var confirmOverwrite by remember { mutableStateOf(false) }

    val trimmed = rateText.trim()
    val parsed = remember(trimmed) { trimmed.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } }
    val inverse = remember(parsed) {
        parsed?.let {
            runCatching { BigDecimal.ONE.divide(it, 6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() }.getOrNull()
        }
    }
    val valid = remember(base, quote, trimmed) {
        base != quote && LedgerConversion.convertMinorUnits(
            if (base == "LBP") 1L else 100L, base, quote, ExchangeRateSpec(base, quote, trimmed),
        ) != null
    }
    val willReplace = existing == null && existingRates.any {
        (it.baseCurrency == base && it.quoteCurrency == quote) || (it.baseCurrency == quote && it.quoteCurrency == base)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberExpandedSheetState(),
        containerColor = colors.background,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onDismiss) { Text("Cancel", color = colors.textSecondary) }
                Text(
                    if (existing != null) "Edit exchange rate" else "Add exchange rate",
                    color = colors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    enabled = valid,
                    onClick = { if (willReplace) confirmOverwrite = true else onConfirm(base, quote, trimmed) },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = MaterialTheme.colorScheme.onPrimary),
                ) { Text("Save", fontWeight = FontWeight.SemiBold) }
            }

            LedgerCard {
                Text("Rate", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                if (existing != null) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Base currency", color = colors.textSecondary, fontSize = 13.sp)
                        Text(base, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Quote currency", color = colors.textSecondary, fontSize = 13.sp)
                        Text(quote, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Text("Base currency", color = colors.textSecondary, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RateCurrencies.forEach { code ->
                            FilterChip(
                                selected = base == code,
                                onClick = {
                                    if (base != code) {
                                        base = code
                                        if (quote == code) quote = RateCurrencies.first { it != code }
                                        rateText = ""
                                    }
                                },
                                label = { Text(code) },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Quote currency", color = colors.textSecondary, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RateCurrencies.forEach { code ->
                            FilterChip(
                                selected = quote == code,
                                onClick = {
                                    if (quote != code) {
                                        quote = code
                                        if (base == code) base = RateCurrencies.first { it != code }
                                        rateText = ""
                                    }
                                },
                                label = { Text(code) },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            val oldBase = base
                            base = quote
                            quote = oldBase
                            if (inverse != null) rateText = inverse
                        },
                        border = BorderStroke(1.dp, colors.divider),
                    ) { Text("Swap currencies", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = rateText,
                    onValueChange = { rateText = it },
                    label = { Text("Quote units per base unit") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (valid && inverse != null) {
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceElevated.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("1 $base", color = colors.textSecondary, fontSize = 13.sp)
                                TabularAmountText("= $trimmed $quote", colors.textPrimary, fontSize = 13.sp)
                            }
                            HorizontalDivider(color = colors.divider)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("1 $quote", color = colors.textSecondary, fontSize = 13.sp)
                                TabularAmountText("= $inverse $base", colors.textPrimary, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
            Text(
                "This saved rate is used as a starting value when a transaction includes these currencies. You can still override the rate on an individual transaction.",
                color = colors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }

    if (confirmOverwrite) {
        LedgerConfirmDialog(
            title = "Replace saved exchange rate?",
            body = "A rate for $base and $quote is already saved. This changes the default for new transactions using this pair.",
            confirmLabel = "Replace saved rate",
            destructive = true,
            onConfirm = { confirmOverwrite = false; onConfirm(base, quote, trimmed) },
            onDismiss = { confirmOverwrite = false },
        )
    }
}
