package com.josephlteif.pocketledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.josephlteif.pocketledger.shared.LedgerMoney
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import kotlin.math.abs

data class MetalPurchaseRequest(
    val accountId: String,
    val metal: String,
    val description: String,
    val dateMillis: Long,
    val quantity: String,
    val weightPerItem: String,
    val unit: String,
    val purityFraction: String,
    val totalCostMinor: Long,
    val historical: Boolean,
    val fundingAccountId: String?,
)

data class MetalSaleRequest(
    val accountId: String,
    val purchaseId: String,
    val weightGrams: String,
    val proceedsMinor: Long,
    val dateMillis: Long,
    val destAccountId: String,
)

data class OtherAssetSaleRequest(
    val accountId: String,
    val percent: String,
    val proceedsMinor: Long,
    val dateMillis: Long,
    val destAccountId: String,
)

data class AssetActions(
    val onAddMetalPurchase: (MetalPurchaseRequest) -> Unit,
    val onRecordMetalSale: (MetalSaleRequest) -> Unit,
    val onUpdateMetalPrice: (accountId: String, metal: String, pricePerGram: String?, asOfMillis: Long) -> Unit,
    val onRefreshMetalPrices: (accountId: String, metals: List<String>) -> Unit = { _, _ -> },
    val onUpdateInvestmentUnrealized: (accountId: String, newUnrealizedMinor: Long, dateMillis: Long) -> Unit,
    val onRealizeInvestmentGainLoss: (accountId: String, amountMinor: Long, dateMillis: Long) -> Unit,
    val onRecordOtherAssetSale: (OtherAssetSaleRequest) -> Unit,
)

@Composable
fun PhysicalAssetTrackingSection(
    account: LedgerAccount,
    recordedBalance: Long,
    snapshot: LedgerSnapshot,
    balancesHidden: Boolean,
    actions: AssetActions,
) {
    val subtype = account.effectivePhysicalSubtype(snapshot)
    if (subtype == "other") {
        OtherPhysicalAssetSection(account, recordedBalance, snapshot, balancesHidden, actions)
        return
    }
    val colors = LocalLedgerColors.current
    val purchases = remember(snapshot.metalPurchases, account.id) {
        snapshot.metalPurchases.filter { it.accountId == account.id }
    }
    val displayedMetals = remember(subtype, purchases) {
        val fromPurchases = purchases.map { it.metal }.distinct()
        when {
            fromPurchases.isNotEmpty() -> fromPurchases
            subtype == "silver" -> listOf("silver")
            subtype == "mixed" -> listOf("gold", "silver")
            else -> listOf("gold")
        }
    }
    val cashAccounts = remember(snapshot.accounts, account.currency) {
        snapshot.accounts.filter { it.isCashOrBank() && it.currency == account.currency }
    }

    var showAddPurchase by remember { mutableStateOf(false) }
    var pricingMetal by remember { mutableStateOf<String?>(null) }
    var detailPurchaseId by remember { mutableStateOf<String?>(null) }
    var showRefreshConsent by remember { mutableStateOf(false) }
    val detailPurchase = detailPurchaseId?.let { id -> purchases.firstOrNull { it.id == id } }
    val hasConsent = remember(snapshot.metalPrices, account.id) {
        snapshot.metalPrices.any { it.accountId == account.id && it.autoConsent }
    }

    LedgerCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = when (subtype) {
                        "gold" -> "Gold"
                        "silver" -> "Silver"
                        else -> "Metals"
                    },
                    color = colors.textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text("Track holdings by purchase, weight, and purity.", color = colors.textSecondary, fontSize = 12.sp)
            }
            if (!account.isArchived) {
                Button(
                    onClick = { showAddPurchase = true },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = MaterialTheme.colorScheme.onPrimary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        when (subtype) {
                            "gold" -> "Add gold"
                            "silver" -> "Add silver"
                            else -> "Add purchase"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    // Metal spot prices card
    LedgerCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Metal prices", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (!account.isArchived && displayedMetals.any { it == "gold" || it == "silver" }) {
                TextButton(onClick = {
                    if (hasConsent) actions.onRefreshMetalPrices(account.id, displayedMetals)
                    else showRefreshConsent = true
                }) {
                    Text("Refresh market", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        displayedMetals.forEachIndexed { idx, metal ->
            if (idx > 0) HorizontalDivider(color = colors.divider)
            val setting = snapshot.metalPrices.firstOrNull { it.accountId == account.id && it.metal.equals(metal, true) }
            val ppg = setting?.manualPricePerGram?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
            val metalName = metal.replaceFirstChar { it.uppercase() }
            val modeLabel = if (setting?.mode == "automatic") "Automatic" else "Manual"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !account.isArchived) { pricingMetal = metal }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("$metalName pricing", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(
                        text = if (ppg != null) {
                            val asOf = setting.asOf?.let { " · ${formatEpochDate(it)}" }.orEmpty()
                            "$modeLabel$asOf"
                        } else {
                            "Tap to set pure-metal price per gram or oz"
                        },
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                    )
                }
                Text(
                    text = if (ppg != null) "${ppg.stripTrailingZeros().toPlainString()} ${account.currency}/g" else "Price needed",
                    color = if (ppg != null) colors.accent else colors.warning,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
    val metalChartPoints = remember(purchases, snapshot.metalSales, snapshot.metalPrices, account.id) {
        buildMetalGainHistoryPoints(purchases, snapshot.metalSales, snapshot.metalPrices)
    }
    if (metalChartPoints.size >= 2) {
        GainLossHistoryChart("Gain / loss history", metalChartPoints, account.currency, balancesHidden)
    }

    if (purchases.isNotEmpty()) {
        LedgerSectionHeader("Purchases", "${purchases.size}")
        purchases.forEach { lot ->
            val remWeight = lot.remainingWeightGrams(snapshot.metalSales)
            val remQty = lot.remainingQuantity(snapshot.metalSales)
            val remCost = lot.remainingCostMinor(snapshot.metalSales)
            val valMinor = lotEstimatedValueMinor(lot, snapshot.metalSales, snapshot.metalPrices)
            val pnl = valMinor?.let { it - remCost }
            val metalName = lot.metal.replaceFirstChar { it.uppercase() }
            LedgerCard {
                Column(Modifier.fillMaxWidth().clickable { detailPurchaseId = lot.id }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                lot.description.ifBlank { "$metalName purchase" },
                                color = colors.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text("$metalName · ${formatEpochDate(lot.date)}", color = colors.textSecondary, fontSize = 12.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            TabularAmountText(
                                text = valMinor?.let { formatCurrencyAmount(it, account.currency, balancesHidden) } ?: "Price needed",
                                color = if (valMinor != null) colors.textPrimary else colors.warning,
                                fontSize = 15.sp,
                            )
                            if (pnl != null && remWeight.signum() > 0) {
                                val sign = if (pnl > 0L) "+" else ""
                                Text(
                                    if (balancesHidden) "••••" else "$sign${formatCurrencyAmount(pnl, account.currency)}",
                                    color = if (pnl >= 0L) colors.positive else colors.expense,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            if (remWeight.signum() <= 0) "Fully sold"
                            else "${remQty.toPlainString()} of ${lot.quantity} remaining · ${formatWeightGrams(remWeight)} g",
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                        )
                        Text(
                            "Cost ${formatCurrencyAmount(remCost, account.currency, balancesHidden)}",
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }

    if (showAddPurchase) {
        MetalPurchaseEditorSheet(
            account = account,
            defaultMetal = if (subtype == "silver") "silver" else "gold",
            allowMetalSwitch = subtype == "mixed" || account.physicalAssetSubtype == null,
            cashAccounts = cashAccounts,
            onDismiss = { showAddPurchase = false },
            onSave = { req ->
                actions.onAddMetalPurchase(req)
                showAddPurchase = false
            },
        )
    }
    if (showRefreshConsent) {
        LedgerConfirmDialog(
            title = "Fetch live metal prices?",
            body = "Pocket Ledger will request current gold and silver spot prices from api.gold-api.com and convert them using your saved exchange rates. No personal or ledger data is sent.",
            confirmLabel = "Fetch prices",
            onConfirm = {
                showRefreshConsent = false
                actions.onRefreshMetalPrices(account.id, displayedMetals)
            },
            onDismiss = { showRefreshConsent = false },
        )
    }
    pricingMetal?.let { metal ->
        val existing = snapshot.metalPrices.firstOrNull { it.accountId == account.id && it.metal.equals(metal, true) }
        MetalPricingEditorSheet(
            metal = metal,
            currency = account.currency,
            existingPricePerGram = existing?.manualPricePerGram,
            onDismiss = { pricingMetal = null },
            onSave = { ppg, asOf ->
                actions.onUpdateMetalPrice(account.id, metal, ppg, asOf)
                pricingMetal = null
            },
            onUseAutomatic = {
                pricingMetal = null
                if (hasConsent) actions.onRefreshMetalPrices(account.id, listOf(metal))
                else showRefreshConsent = true
            },
        )
    }
    detailPurchase?.let { lot ->
        MetalPurchaseDetailSheet(
            account = account,
            purchase = lot,
            sales = snapshot.metalSales.filter { it.purchaseId == lot.id },
            prices = snapshot.metalPrices,
            cashAccounts = cashAccounts,
            balancesHidden = balancesHidden,
            onDismiss = { detailPurchaseId = null },
            onRecordSale = { req -> actions.onRecordMetalSale(req) },
        )
    }
}

@Composable
private fun OtherPhysicalAssetSection(
    account: LedgerAccount,
    recordedBalance: Long,
    snapshot: LedgerSnapshot,
    balancesHidden: Boolean,
    actions: AssetActions,
) {
    val colors = LocalLedgerColors.current
    val entries = remember(snapshot.investmentEntries, account.id) {
        snapshot.investmentEntries.filter { it.accountId == account.id }
    }
    val unrealized = currentUnrealizedMinor(account.id, snapshot.investmentEntries)
    val valuation = recordedBalance + unrealized
    val cashAccounts = remember(snapshot.accounts, account.currency) {
        snapshot.accounts.filter { it.isCashOrBank() && it.currency == account.currency }
    }
    var showUpdateValue by remember { mutableStateOf(false) }
    var showSell by remember { mutableStateOf(false) }

    LedgerCard {
        Text("Other asset value", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        AssetRow("Remaining cost basis", formatCurrencyAmount(recordedBalance, account.currency, balancesHidden), colors.textPrimary)
        val sign = if (unrealized > 0L) "+" else ""
        AssetRow(
            "Unrealized gain/loss",
            if (balancesHidden) "••••" else "$sign${formatCurrencyAmount(unrealized, account.currency)}",
            if (unrealized >= 0L) colors.positive else colors.expense,
        )
        AssetRow("Estimated total value", formatCurrencyAmount(valuation, account.currency, balancesHidden), colors.textPrimary)
        if (!account.isArchived) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { showUpdateValue = true },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = MaterialTheme.colorScheme.onPrimary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) { Text("Update estimated value", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                OutlinedButton(
                    onClick = { showSell = true },
                    enabled = valuation > 0L && cashAccounts.isNotEmpty(),
                    border = BorderStroke(1.dp, colors.divider),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) { Text("Sell all or part", color = colors.accent, fontSize = 12.sp) }
            }
        }
    }
    val otherChartPoints = remember(entries) { buildInvestmentGainHistoryPoints(entries) }
    if (otherChartPoints.size >= 2) {
        GainLossHistoryChart("Gain / loss history", otherChartPoints, account.currency, balancesHidden)
    }
    PerformanceHistoryCard(entries, account.currency, balancesHidden)

    if (showUpdateValue) {
        UpdateOtherAssetValueSheet(
            currency = account.currency,
            recordedCost = recordedBalance,
            currentValuation = valuation,
            onDismiss = { showUpdateValue = false },
            onSave = { newUnrealized, date ->
                actions.onUpdateInvestmentUnrealized(account.id, newUnrealized, date)
                showUpdateValue = false
            },
        )
    }
    if (showSell) {
        OtherAssetSaleSheet(
            account = account,
            recordedCost = recordedBalance,
            currentValuation = valuation,
            cashAccounts = cashAccounts,
            onDismiss = { showSell = false },
            onSave = { req ->
                actions.onRecordOtherAssetSale(req)
                showSell = false
            },
        )
    }
}

@Composable
fun InvestmentTrackingSection(
    account: LedgerAccount,
    recordedBalance: Long,
    snapshot: LedgerSnapshot,
    balancesHidden: Boolean,
    actions: AssetActions,
) {
    val colors = LocalLedgerColors.current
    val entries = remember(snapshot.investmentEntries, account.id) {
        snapshot.investmentEntries.filter { it.accountId == account.id }
    }
    val unrealized = currentUnrealizedMinor(account.id, snapshot.investmentEntries)
    val valuation = recordedBalance + unrealized
    val lastValuation = entries.lastOrNull { it.kind == "valuation" }

    var showUpdatePnL by remember { mutableStateOf(false) }
    var showRealize by remember { mutableStateOf(false) }

    LedgerCard {
        Text("Investment performance", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        AssetRow("Recorded balance", formatCurrencyAmount(recordedBalance, account.currency, balancesHidden), colors.textPrimary)
        val sign = if (unrealized > 0L) "+" else ""
        AssetRow(
            "Unrealized gain/loss",
            if (balancesHidden) "••••" else "$sign${formatCurrencyAmount(unrealized, account.currency)}",
            if (unrealized >= 0L) colors.positive else colors.expense,
        )
        AssetRow("Estimated total value", formatCurrencyAmount(valuation, account.currency, balancesHidden), colors.textPrimary)
        if (lastValuation != null) {
            AssetRow("Last valuation", formatEpochDate(lastValuation.date), colors.textSecondary)
        } else {
            Text("No valuation entered yet.", color = colors.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        if (!account.isArchived) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { showUpdatePnL = true },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = MaterialTheme.colorScheme.onPrimary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) { Text("Update unrealized P&L", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                OutlinedButton(
                    onClick = { showRealize = true },
                    enabled = unrealized != 0L,
                    border = BorderStroke(1.dp, colors.divider),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) { Text("Realize gain/loss", color = colors.accent, fontSize = 12.sp) }
            }
        }
    }
    val invChartPoints = remember(entries) { buildInvestmentGainHistoryPoints(entries) }
    if (invChartPoints.size >= 2) {
        GainLossHistoryChart("Unrealized P&L history", invChartPoints, account.currency, balancesHidden)
    }
    PerformanceHistoryCard(entries, account.currency, balancesHidden)

    if (showUpdatePnL) {
        UpdateInvestmentPnLSheet(
            currency = account.currency,
            currentUnrealized = unrealized,
            onDismiss = { showUpdatePnL = false },
            onSave = { nextUnrealized, date ->
                actions.onUpdateInvestmentUnrealized(account.id, nextUnrealized, date)
                showUpdatePnL = false
            },
        )
    }
    if (showRealize) {
        RealizeInvestmentPnLSheet(
            currency = account.currency,
            currentUnrealized = unrealized,
            onDismiss = { showRealize = false },
            onSave = { amount, date ->
                actions.onRealizeInvestmentGainLoss(account.id, amount, date)
                showRealize = false
            },
        )
    }
}

@Composable
private fun PerformanceHistoryCard(
    entries: List<LedgerInvestmentEntryEntity>,
    currency: String,
    balancesHidden: Boolean,
) {
    if (entries.isEmpty()) return
    val colors = LocalLedgerColors.current
    LedgerCard {
        Text("Performance history", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        entries.asReversed().take(20).forEachIndexed { idx, entry ->
            if (idx > 0) HorizontalDivider(color = colors.divider)
            val label = when (entry.kind) {
                "realization" -> "Realized gain/loss"
                "sale" -> "Sale gain/loss"
                else -> "Unrealized valuation"
            }
            val sign = if (entry.amountMinor > 0L) "+" else ""
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(formatEpochDate(entry.date), color = colors.textSecondary, fontSize = 12.sp)
                }
                TabularAmountText(
                    text = if (balancesHidden) "••••" else "$sign${formatCurrencyAmount(entry.amountMinor, currency)}",
                    color = if (entry.amountMinor >= 0L) colors.positive else colors.expense,
                    fontSize = 14.sp,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MetalPurchaseEditorSheet(
    account: LedgerAccount,
    defaultMetal: String,
    allowMetalSwitch: Boolean,
    cashAccounts: List<LedgerAccount>,
    onDismiss: () -> Unit,
    onSave: (MetalPurchaseRequest) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val sep = DecimalFormatSymbols.getInstance().decimalSeparator
    var metal by rememberSaveable { mutableStateOf(defaultMetal) }
    var description by rememberSaveable { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var quantity by rememberSaveable { mutableStateOf("1") }
    var weightPerItem by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf("grams") }
    var fineness by rememberSaveable { mutableStateOf("999") }
    var costText by rememberSaveable { mutableStateOf("") }
    var historical by rememberSaveable { mutableStateOf(cashAccounts.isEmpty()) }
    var fundingAccountId by rememberSaveable { mutableStateOf(cashAccounts.firstOrNull()?.id) }

    val presets = if (metal == "silver") SilverPurityPresets else GoldPurityPresets
    val qtyDec = quantity.replace(sep, '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
    val weightDec = weightPerItem.replace(sep, '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
    val finenessDec = fineness.replace(sep, '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 && it <= BigDecimal(1000) }
    val costMinor = LedgerMoney.parseMinorUnits(costText.replace(sep, '.'), account.currency)?.takeIf { it > 0L }
    val canSave = qtyDec != null && weightDec != null && finenessDec != null && costMinor != null &&
        (historical || fundingAccountId != null)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.background,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AssetSheetHeader(
                title = "Add ${metal.replaceFirstChar { it.uppercase() }} purchase",
                canSave = canSave,
                onCancel = onDismiss,
                onSave = {
                    val purityFraction = finenessDec!!.divide(BigDecimal(1000), 6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
                    onSave(
                        MetalPurchaseRequest(
                            accountId = account.id,
                            metal = metal,
                            description = description.trim(),
                            dateMillis = localDateToEpochMillis(date),
                            quantity = qtyDec!!.stripTrailingZeros().toPlainString(),
                            weightPerItem = weightDec!!.stripTrailingZeros().toPlainString(),
                            unit = unit,
                            purityFraction = purityFraction,
                            totalCostMinor = costMinor!!,
                            historical = historical,
                            fundingAccountId = if (historical) null else fundingAccountId,
                        ),
                    )
                },
            )
            LedgerCard {
                if (allowMetalSwitch) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf("gold" to "Gold", "silver" to "Silver").forEachIndexed { idx, (code, label) ->
                            SegmentedButton(
                                selected = metal == code,
                                onClick = { metal = code },
                                shape = SegmentedButtonDefaults.itemShape(idx, 2),
                                label = { Text(label) },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                LedgerDatePickerRow("Purchase date", date, { date = it }, maxDate = LocalDate.now())
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = quantity,
                        onValueChange = { quantity = it },
                        label = { Text("Quantity") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = weightPerItem,
                        onValueChange = { weightPerItem = it },
                        label = { Text("Weight / item") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("grams" to "Grams (g)", "troyOunces" to "Troy oz").forEachIndexed { idx, (code, label) ->
                        SegmentedButton(
                            selected = unit == code,
                            onClick = { unit = code },
                            shape = SegmentedButtonDefaults.itemShape(idx, 2),
                            label = { Text(label, fontSize = 12.sp) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = costText,
                    onValueChange = { costText = it },
                    label = { Text("Total paid including fees (${account.currency})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            LedgerCard {
                Text("Purity / Fineness", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { preset ->
                        FilterChip(
                            selected = fineness == preset.finenessText,
                            onClick = { fineness = preset.finenessText },
                            label = { Text(preset.label, fontSize = 12.sp) },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = fineness,
                    onValueChange = { fineness = it },
                    label = { Text("Fineness out of 1,000") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            LedgerCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Historical holding", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            if (historical) "Adds to opening cost basis without debiting cash" else "Transfers purchase cost from selected account",
                            color = colors.textSecondary,
                            fontSize = 11.sp,
                        )
                    }
                    Switch(checked = historical, onCheckedChange = { historical = it })
                }
                if (!historical) {
                    Spacer(Modifier.height(8.dp))
                    if (cashAccounts.isEmpty()) {
                        Text("Add a cash or bank account in ${account.currency} first.", color = colors.expense, fontSize = 12.sp)
                    } else {
                        var expanded by remember { mutableStateOf(false) }
                        val sel = cashAccounts.firstOrNull { it.id == fundingAccountId } ?: cashAccounts.first()
                        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                            OutlinedTextField(
                                value = "${sel.name} (${sel.currency})",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Paid from") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                                modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                            )
                            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                cashAccounts.forEach { acc ->
                                    DropdownMenuItem(text = { Text("${acc.name} (${acc.currency})") }, onClick = { fundingAccountId = acc.id; expanded = false })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MetalPricingEditorSheet(
    metal: String,
    currency: String,
    existingPricePerGram: String?,
    onDismiss: () -> Unit,
    onSave: (pricePerGram: String?, asOfMillis: Long) -> Unit,
    onUseAutomatic: () -> Unit = {},
) {
    val colors = LocalLedgerColors.current
    val sep = DecimalFormatSymbols.getInstance().decimalSeparator
    var unit by rememberSaveable { mutableStateOf("grams") }
    var priceText by rememberSaveable { mutableStateOf(existingPricePerGram.orEmpty()) }
    var asOf by remember { mutableStateOf(LocalDate.now()) }
    val parsed = priceText.replace(sep, '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
    val valid = priceText.isBlank() || parsed != null

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.background,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AssetSheetHeader(
                title = "${metal.replaceFirstChar { it.uppercase() }} pricing",
                canSave = valid,
                onCancel = onDismiss,
                onSave = {
                    val ppg = parsed?.let {
                        val perGram = if (unit == "troyOunces") it.divide(GRAMS_PER_TROY_OUNCE, 6, RoundingMode.HALF_UP) else it
                        perGram.stripTrailingZeros().toPlainString()
                    }
                    onSave(ppg, localDateToEpochMillis(asOf))
                },
            )
            LedgerCard {
                Text("Price per", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("grams" to "Grams (g)", "troyOunces" to "Troy ounces (oz)").forEachIndexed { idx, (code, label) ->
                        SegmentedButton(
                            selected = unit == code,
                            onClick = {
                                if (unit != code) {
                                    parsed?.let { currentVal ->
                                        val converted = if (code == "troyOunces") currentVal.multiply(GRAMS_PER_TROY_OUNCE)
                                        else currentVal.divide(GRAMS_PER_TROY_OUNCE, 6, RoundingMode.HALF_UP)
                                        priceText = converted.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
                                    }
                                    unit = code
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(idx, 2),
                            label = { Text(label, fontSize = 12.sp) },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it },
                    label = { Text("Pure metal price ($currency / ${if (unit == "troyOunces") "oz" else "g"})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                LedgerDatePickerRow("As of", asOf, { asOf = it }, maxDate = LocalDate.now())
                if (metal.equals("gold", true) || metal.equals("silver", true)) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = onUseAutomatic, modifier = Modifier.fillMaxWidth()) {
                        Text("Use automatic market price (gold-api.com)")
                    }
                }
            }
        }
    }
}

private fun buildInvestmentGainHistoryPoints(entries: List<LedgerInvestmentEntryEntity>): List<GainHistoryPoint> {
    if (entries.isEmpty()) return emptyList()
    var running = 0L
    return entries.sortedBy { it.date }.map { entry ->
        running = when (entry.kind) {
            "valuation" -> entry.amountMinor
            "realization" -> running - entry.amountMinor
            "sale" -> running - (entry.unrealizedReductionMinor ?: 0L)
            else -> running
        }
        GainHistoryPoint(formatEpochDate(entry.date), running)
    }
}

private fun buildMetalGainHistoryPoints(
    purchases: List<LedgerMetalPurchaseEntity>,
    sales: List<LedgerMetalSaleEntity>,
    prices: List<LedgerMetalPriceEntity>,
): List<GainHistoryPoint> {
    if (purchases.isEmpty()) return emptyList()
    val points = mutableListOf<GainHistoryPoint>()
    val firstDate = purchases.minOf { it.date }
    points.add(GainHistoryPoint(formatEpochDate(firstDate), 0L))
    var realizedCumulative = 0L
    sales.filter { s -> purchases.any { it.id == s.purchaseId } }
        .sortedBy { it.date }
        .forEach { sale ->
            realizedCumulative += (sale.proceedsMinor - sale.costMinor)
            points.add(GainHistoryPoint(formatEpochDate(sale.date), realizedCumulative))
        }
    val currentUnrealized = purchases.sumOf { lot ->
        val est = lotEstimatedValueMinor(lot, sales, prices) ?: return@sumOf 0L
        est - lot.remainingCostMinor(sales)
    }
    points.add(GainHistoryPoint("Now", realizedCumulative + currentUnrealized))
    return points
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MetalPurchaseDetailSheet(
    account: LedgerAccount,
    purchase: LedgerMetalPurchaseEntity,
    sales: List<LedgerMetalSaleEntity>,
    prices: List<LedgerMetalPriceEntity>,
    cashAccounts: List<LedgerAccount>,
    balancesHidden: Boolean,
    onDismiss: () -> Unit,
    onRecordSale: (MetalSaleRequest) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val remWeight = purchase.remainingWeightGrams(sales)
    val pureRem = purchase.pureWeightGrams(sales)
    val remCost = purchase.remainingCostMinor(sales)
    val valMinor = lotEstimatedValueMinor(purchase, sales, prices)
    val pnl = valMinor?.let { it - remCost }
    var showSaleDialog by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.background,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(purchase.description.ifBlank { "${purchase.metal.replaceFirstChar { it.uppercase() }} purchase" }, color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = onDismiss) { Text("Done", color = colors.accent) }
            }
            LedgerCard {
                Text("Market value", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                AssetRow("Estimated metal value", valMinor?.let { formatCurrencyAmount(it, account.currency, balancesHidden) } ?: "Price needed", colors.textPrimary)
                AssetRow("Remaining cost basis", formatCurrencyAmount(remCost, account.currency, balancesHidden), colors.textPrimary)
                if (pnl != null) {
                    val sign = if (pnl > 0L) "+" else ""
                    AssetRow("Unrealized gain/loss", if (balancesHidden) "••••" else "$sign${formatCurrencyAmount(pnl, account.currency)}", if (pnl >= 0L) colors.positive else colors.expense)
                }
            }
            LedgerCard {
                Text("Remaining holding", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                AssetRow("Weight remaining", "${formatWeightGrams(remWeight)} g", colors.textPrimary)
                AssetRow("Pure-metal weight", "${formatWeightGrams(pureRem)} g", colors.textPrimary)
                AssetRow("Purity", "${(purchase.purity.toBigDecimalOrNull()?.multiply(BigDecimal(1000))?.stripTrailingZeros()?.toPlainString() ?: "999")} / 1000", colors.textPrimary)
                if (remWeight.signum() > 0 && !account.isArchived && cashAccounts.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { showSaleDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = MaterialTheme.colorScheme.onPrimary),
                    ) { Text("Record sale", fontWeight = FontWeight.SemiBold) }
                }
            }
            if (sales.isNotEmpty()) {
                LedgerCard {
                    Text("Sales", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    sales.forEachIndexed { idx, s ->
                        if (idx > 0) HorizontalDivider(color = colors.divider)
                        val gain = s.proceedsMinor - s.costMinor
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text("${formatWeightGrams(s.weightGrams.toBigDecimalOrNull() ?: BigDecimal.ZERO)} g sold", color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text(formatEpochDate(s.date), color = colors.textSecondary, fontSize = 11.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                TabularAmountText(formatCurrencyAmount(s.proceedsMinor, account.currency, balancesHidden), colors.textPrimary, fontSize = 13.sp)
                                val sign = if (gain > 0L) "+" else ""
                                Text(if (balancesHidden) "••••" else "Realized $sign${formatCurrencyAmount(gain, account.currency)}", color = if (gain >= 0L) colors.positive else colors.expense, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSaleDialog) {
        val sep = DecimalFormatSymbols.getInstance().decimalSeparator
        var sellAll by remember { mutableStateOf(true) }
        var weightText by remember { mutableStateOf(formatWeightGrams(remWeight)) }
        var proceedsText by remember { mutableStateOf("") }
        var destId by remember { mutableStateOf(cashAccounts.first().id) }
        var saleDate by remember { mutableStateOf(LocalDate.now()) }
        val wDec = if (sellAll) remWeight else weightText.replace(sep, '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 && it <= remWeight }
        val procMinor = LedgerMoney.parseMinorUnits(proceedsText.replace(sep, '.'), account.currency)?.takeIf { it > 0L }

        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showSaleDialog = false },
            containerColor = colors.surface,
            title = { Text("Record metal sale", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Sell all remaining (${formatWeightGrams(remWeight)} g)", fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Switch(checked = sellAll, onCheckedChange = { sellAll = it })
                    }
                    if (!sellAll) {
                        OutlinedTextField(
                            value = weightText,
                            onValueChange = { weightText = it },
                            label = { Text("Weight sold (g)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        )
                    }
                    OutlinedTextField(
                        value = proceedsText,
                        onValueChange = { proceedsText = it },
                        label = { Text("Actual net proceeds (${account.currency})") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    LedgerDatePickerRow("Sale date", saleDate, { saleDate = it }, maxDate = LocalDate.now())
                    Text("Receive in", color = colors.textSecondary, fontSize = 12.sp)
                    PaymentAccounts(cashAccounts, destId, { if (it != null) destId = it }, optional = false)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = wDec != null && procMinor != null,
                    onClick = {
                        onRecordSale(
                            MetalSaleRequest(
                                accountId = account.id,
                                purchaseId = purchase.id,
                                weightGrams = wDec!!.stripTrailingZeros().toPlainString(),
                                proceedsMinor = procMinor!!,
                                dateMillis = localDateToEpochMillis(saleDate),
                                destAccountId = destId,
                            ),
                        )
                        showSaleDialog = false
                    },
                ) { Text("Record", color = colors.accent, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { showSaleDialog = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpdateInvestmentPnLSheet(
    currency: String,
    currentUnrealized: Long,
    onDismiss: () -> Unit,
    onSave: (newUnrealizedMinor: Long, dateMillis: Long) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val sep = DecimalFormatSymbols.getInstance().decimalSeparator
    var isGain by rememberSaveable { mutableStateOf(currentUnrealized >= 0L) }
    var amountText by rememberSaveable {
        mutableStateOf(if (currentUnrealized == 0L) "" else formatAmount(abs(currentUnrealized), currency).replace(",", ""))
    }
    var date by remember { mutableStateOf(LocalDate.now()) }
    val parsed = if (amountText.isBlank()) 0L else LedgerMoney.parseMinorUnits(amountText.replace(sep, '.'), currency)
    val valid = parsed != null && parsed >= 0L

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.background,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AssetSheetHeader(
                title = "Update unrealized P&L",
                canSave = valid,
                onCancel = onDismiss,
                onSave = {
                    val signed = if (isGain) parsed!! else -parsed!!
                    onSave(signed, localDateToEpochMillis(date))
                },
            )
            LedgerCard {
                Text("Result", color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(true to "Gain", false to "Loss").forEachIndexed { idx, (gainFlag, label) ->
                        SegmentedButton(
                            selected = isGain == gainFlag,
                            onClick = { isGain = gainFlag },
                            shape = SegmentedButtonDefaults.itemShape(idx, 2),
                            label = { Text(label) },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("New unrealized amount ($currency, 0 clears)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                LedgerDatePickerRow("Effective date", date, { date = it }, maxDate = LocalDate.now())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RealizeInvestmentPnLSheet(
    currency: String,
    currentUnrealized: Long,
    onDismiss: () -> Unit,
    onSave: (signedAmountMinor: Long, dateMillis: Long) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val sep = DecimalFormatSymbols.getInstance().decimalSeparator
    val isGain = currentUnrealized >= 0L
    val maxAbs = abs(currentUnrealized)
    var amountText by rememberSaveable { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now()) }
    val parsed = LedgerMoney.parseMinorUnits(amountText.replace(sep, '.'), currency)
    val valid = parsed != null && parsed in 1L..maxAbs

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.background,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AssetSheetHeader(
                title = if (isGain) "Realize gain" else "Realize loss",
                canSave = valid,
                onCancel = onDismiss,
                onSave = {
                    val signed = if (isGain) parsed!! else -parsed!!
                    onSave(signed, localDateToEpochMillis(date))
                },
            )
            LedgerCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Current unrealized", color = colors.textSecondary, fontSize = 13.sp)
                    TextButton(onClick = { amountText = formatAmount(maxAbs, currency).replace(",", "") }) {
                        Text("Realize all", color = colors.accent, fontWeight = FontWeight.SemiBold)
                    }
                }
                TabularAmountText(formatCurrencyAmount(currentUnrealized, currency), if (isGain) colors.positive else colors.expense, fontSize = 20.sp)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount to realize ($currency)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                LedgerDatePickerRow("Effective date", date, { date = it }, maxDate = LocalDate.now())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpdateOtherAssetValueSheet(
    currency: String,
    recordedCost: Long,
    currentValuation: Long,
    onDismiss: () -> Unit,
    onSave: (newUnrealizedMinor: Long, dateMillis: Long) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val sep = DecimalFormatSymbols.getInstance().decimalSeparator
    var estText by rememberSaveable { mutableStateOf(formatAmount(currentValuation, currency).replace(",", "")) }
    var date by remember { mutableStateOf(LocalDate.now()) }
    val estMinor = LedgerMoney.parseMinorUnits(estText.replace(sep, '.'), currency)
    val delta = estMinor?.let { it - recordedCost }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.background,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AssetSheetHeader(
                title = "Update asset value",
                canSave = estMinor != null && estMinor >= 0L,
                onCancel = onDismiss,
                onSave = { onSave(delta!!, localDateToEpochMillis(date)) },
            )
            LedgerCard {
                AssetRow("Recorded cost", formatCurrencyAmount(recordedCost, currency), colors.textPrimary)
                if (delta != null) {
                    val sign = if (delta > 0L) "+" else ""
                    AssetRow("Unrealized gain/loss", "$sign${formatCurrencyAmount(delta, currency)}", if (delta >= 0L) colors.positive else colors.expense)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = estText,
                    onValueChange = { estText = it },
                    label = { Text("Current estimated value ($currency)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                LedgerDatePickerRow("Effective date", date, { date = it }, maxDate = LocalDate.now())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OtherAssetSaleSheet(
    account: LedgerAccount,
    recordedCost: Long,
    currentValuation: Long,
    cashAccounts: List<LedgerAccount>,
    onDismiss: () -> Unit,
    onSave: (OtherAssetSaleRequest) -> Unit,
) {
    val colors = LocalLedgerColors.current
    val sep = DecimalFormatSymbols.getInstance().decimalSeparator
    var pctText by rememberSaveable { mutableStateOf("100") }
    var proceedsText by rememberSaveable { mutableStateOf("") }
    var destId by rememberSaveable { mutableStateOf(cashAccounts.first().id) }
    var date by remember { mutableStateOf(LocalDate.now()) }
    val pct = pctText.replace(sep, '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 && it <= BigDecimal(100) }
    val procMinor = LedgerMoney.parseMinorUnits(proceedsText.replace(sep, '.'), account.currency)?.takeIf { it > 0L }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.background,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AssetSheetHeader(
                title = "Sell other asset",
                canSave = pct != null && procMinor != null,
                onCancel = onDismiss,
                onSave = {
                    onSave(OtherAssetSaleRequest(account.id, pct!!.stripTrailingZeros().toPlainString(), procMinor!!, localDateToEpochMillis(date), destId))
                },
            )
            LedgerCard {
                AssetRow("Current estimated value", formatCurrencyAmount(currentValuation, account.currency), colors.textPrimary)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pctText,
                    onValueChange = { pctText = it },
                    label = { Text("Percent of remaining asset (1–100)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = proceedsText,
                    onValueChange = { proceedsText = it },
                    label = { Text("Actual net proceeds (${account.currency})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                LedgerDatePickerRow("Sale date", date, { date = it }, maxDate = LocalDate.now())
                Spacer(Modifier.height(8.dp))
                Text("Receive in", color = colors.textSecondary, fontSize = 12.sp)
                PaymentAccounts(cashAccounts, destId, { if (it != null) destId = it }, optional = false)
            }
        }
    }
}

@Composable
private fun AssetSheetHeader(title: String, canSave: Boolean, onCancel: () -> Unit, onSave: () -> Unit) {
    val colors = LocalLedgerColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = onCancel) { Text("Cancel", color = colors.textSecondary) }
        Text(title, color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        Button(
            enabled = canSave,
            onClick = onSave,
            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = MaterialTheme.colorScheme.onPrimary),
        ) { Text("Save", fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun AssetRow(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    val colors = LocalLedgerColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = colors.textSecondary, fontSize = 13.sp)
        TabularAmountText(value, color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
