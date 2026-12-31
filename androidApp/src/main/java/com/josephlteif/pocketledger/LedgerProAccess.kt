package com.josephlteif.pocketledger

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import java.time.LocalDate

enum class ProFeature(val title: String) {
    GENERAL("More room for your finances"),
    ACCOUNTS("Add more accounts"),
    ACCOUNT_TYPES("Unlock advanced account types"),
    SCHEDULES("Schedule more transactions"),
    BUDGETS("Create more budgets"),
    BUDGET_ROLLOVER("Use budget rollover"),
    NET_WORTH("Explore your net worth"),
    HISTORICAL_METRICS("Explore older financial history"),
    PDF_REPORTS("Export a PDF report"),
}

object PocketLedgerTierPolicy {
    const val PRO_PRODUCT_ID = "com.josephlteif.pocketledger.pro.lifetime"
    const val FREE_ACCOUNT_LIMIT = 5
    const val FREE_ENABLED_SCHEDULE_LIMIT = 10
    const val FREE_BUDGET_LIMIT = 5

    fun accountTypeRequiresPro(type: String): Boolean =
        type == "investment" || type == "physicalAsset"

    fun canCreateAccount(type: String, activeCount: Int, hasPro: Boolean): Boolean =
        hasPro || (!accountTypeRequiresPro(type) && activeCount < FREE_ACCOUNT_LIMIT)

    fun canActivateSchedule(
        isEnabled: Boolean,
        isAlreadyEnabled: Boolean,
        enabledCount: Int,
        hasPro: Boolean,
    ): Boolean = hasPro || !isEnabled || isAlreadyEnabled || enabledCount < FREE_ENABLED_SCHEDULE_LIMIT

    fun canCreateBudget(count: Int, hasPro: Boolean): Boolean =
        hasPro || count < FREE_BUDGET_LIMIT

    fun canUseRollover(isAlreadyEnabled: Boolean, hasPro: Boolean): Boolean =
        hasPro || isAlreadyEnabled

    fun canViewHistoricalPeriod(
        start: LocalDate,
        isCalendarYear: Boolean,
        now: LocalDate = LocalDate.now(),
    ): Boolean {
        if (isCalendarYear) return start.year == now.year
        val currentMonth = now.withDayOfMonth(1)
        val earliestMonth = currentMonth.minusMonths(11)
        val normalizedStart = start.withDayOfMonth(1)
        return !normalizedStart.isBefore(earliestMonth) && !normalizedStart.isAfter(currentMonth)
    }
}

class ProEntitlementManager(context: Context) : PurchasesUpdatedListener {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("pocket_ledger_pro", Context.MODE_PRIVATE)
    private var productDetails: ProductDetails? = null

    val canUseDeveloperProOverride: Boolean = BuildConfig.DEBUG

    var hasPlayProAccess by mutableStateOf(false)
        private set
    var developerProOverrideEnabled by mutableStateOf(
        canUseDeveloperProOverride && prefs.getBoolean(KEY_DEV_OVERRIDE, false),
    )
        private set
    var hasResolvedEntitlements by mutableStateOf(false)
        private set
    var isLoadingProduct by mutableStateOf(false)
        private set
    var isPurchasing by mutableStateOf(false)
        private set
    var isRestoring by mutableStateOf(false)
        private set
    var productPriceText by mutableStateOf<String?>(null)
        private set
    var requestedFeature by mutableStateOf(ProFeature.GENERAL)
        private set
    var showUpgradeDialog by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)

    val isDeveloperProOverrideActive: Boolean
        get() = canUseDeveloperProOverride && developerProOverrideEnabled

    val hasProAccess: Boolean
        get() = hasPlayProAccess || isDeveloperProOverrideActive

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder().enableOneTimeProducts().build(),
        )
        .build()

    init {
        connectAndRefresh()
    }

    fun requestUpgrade(feature: ProFeature = ProFeature.GENERAL) {
        if (hasProAccess) return
        requestedFeature = feature
        message = null
        showUpgradeDialog = true
        if (productDetails == null) connectAndRefresh()
    }

    fun dismissUpgrade() {
        showUpgradeDialog = false
    }

    fun setDeveloperProOverride(enabled: Boolean) {
        if (!canUseDeveloperProOverride) return
        developerProOverrideEnabled = enabled
        prefs.edit().putBoolean(KEY_DEV_OVERRIDE, enabled).apply()
    }

    fun connectAndRefresh() {
        if (billingClient.isReady) {
            queryEntitlements(isRestore = false)
            queryProductDetails()
            return
        }
        billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    queryEntitlements(isRestore = false)
                    queryProductDetails()
                } else {
                    hasResolvedEntitlements = true
                    isLoadingProduct = false
                }
            }

            override fun onBillingServiceDisconnected() {
                hasResolvedEntitlements = true
                isLoadingProduct = false
            }
        })
    }

    fun launchPurchase(activity: Activity) {
        val details = productDetails
        if (details == null || !billingClient.isReady) {
            message = "Pocket Ledger Pro is temporarily unavailable. Try again later."
            connectAndRefresh()
            return
        }
        isPurchasing = true
        message = null
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(details)
                        .build(),
                ),
            )
            .build()
        val result = billingClient.launchBillingFlow(activity, params)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            isPurchasing = false
            message = result.debugMessage.ifBlank { "Could not start Google Play checkout." }
        }
    }

    fun restorePurchases() {
        isRestoring = true
        message = null
        if (!billingClient.isReady) {
            connectAndRefresh()
            isRestoring = false
            message = "Google Play Billing is unavailable right now. Try again later."
            return
        }
        queryEntitlements(isRestore = true)
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        isPurchasing = false
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> handlePurchases(purchases.orEmpty(), isRestore = false)
            BillingClient.BillingResponseCode.USER_CANCELED -> Unit
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> queryEntitlements(isRestore = false)
            else -> message = result.debugMessage.ifBlank { "The purchase could not be completed." }
        }
    }

    private fun queryProductDetails() {
        if (isLoadingProduct || !billingClient.isReady) return
        isLoadingProduct = true
        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(PocketLedgerTierPolicy.PRO_PRODUCT_ID)
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()
        billingClient.queryProductDetailsAsync(params) { result, detailsList ->
            isLoadingProduct = false
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                productDetails = detailsList.firstOrNull { it.productId == PocketLedgerTierPolicy.PRO_PRODUCT_ID }
                productPriceText = productDetails?.oneTimePurchaseOfferDetails?.formattedPrice
            }
        }
    }

    private fun queryEntitlements(isRestore: Boolean) {
        val params = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        billingClient.queryPurchasesAsync(params) { result, purchases ->
            isRestoring = false
            hasResolvedEntitlements = true
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                handlePurchases(purchases, isRestore)
            } else if (isRestore) {
                message = "Could not check Google Play purchases right now."
            }
        }
    }

    private fun handlePurchases(purchases: List<Purchase>, isRestore: Boolean) {
        val matching = purchases.filter { PocketLedgerTierPolicy.PRO_PRODUCT_ID in it.products }
        val purchased = matching.firstOrNull { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        val pending = matching.any { it.purchaseState == Purchase.PurchaseState.PENDING }
        if (purchased != null) {
            hasPlayProAccess = true
            if (!purchased.isAcknowledged) {
                val ack = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchased.purchaseToken).build()
                billingClient.acknowledgePurchase(ack) {}
            }
            if (showUpgradeDialog) showUpgradeDialog = false
        } else {
            hasPlayProAccess = false
            if (pending) {
                message = "This purchase is pending approval. Pro will unlock once approved."
            } else if (isRestore) {
                message = "No Pocket Ledger Pro purchase was found for this Google account."
            }
        }
    }

    fun endConnection() {
        runCatching { billingClient.endConnection() }
    }

    private companion object {
        const val KEY_DEV_OVERRIDE = "developer_pro_override_enabled"
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ProUpgradeDialog(
    pro: ProEntitlementManager,
    activity: Activity?,
    onDismiss: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberExpandedSheetState(),
        containerColor = colors.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) { Text("Close", color = colors.textPrimary, fontWeight = FontWeight.SemiBold) }
                Text("Pocket Ledger Pro", color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(1.dp))
            }
            androidx.compose.material3.Icon(
                LedgerIcons.Diamond,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(28.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Pocket Ledger Pro", color = colors.textPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("More room for your finances", color = colors.textSecondary, fontSize = 15.sp)
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ProFeatureRow("Unlimited accounts, schedules, and budgets")
                ProFeatureRow("Investment and physical-asset accounts")
                ProFeatureRow("Net worth, rollover budgets, and older metrics")
                ProFeatureRow("Shareable PDF reports")
            }
            when {
                pro.hasPlayProAccess -> Text("Pro is active on this Google account.", color = colors.positive, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                pro.isDeveloperProOverrideActive -> Text("Developer Pro access is active", color = colors.positive, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                pro.productPriceText != null -> {
                    Button(
                        onClick = { activity?.let(pro::launchPurchase) },
                        enabled = !pro.isPurchasing && !pro.isRestoring && activity != null,
                        modifier = Modifier.fillMaxWidth(),
                        shape = androidx.compose.foundation.shape.CircleShape,
                    ) {
                        Text(if (pro.isPurchasing) "Purchasing…" else "Unlock Pro · ${pro.productPriceText}")
                    }
                    Text("One-time purchase. No subscription.", fontSize = 12.sp, color = colors.textSecondary)
                }
            }
            if (pro.canUseDeveloperProOverride) {
                LedgerCard {
                    androidx.compose.foundation.layout.Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Text("Enable developer Pro access", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        androidx.compose.material3.Switch(
                            checked = pro.developerProOverrideEnabled,
                            onCheckedChange = pro::setDeveloperProOverride,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "For this sideloaded build only. It does not create a Google Play purchase.",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                    )
                }
            }
            Button(
                onClick = pro::restorePurchases,
                enabled = !pro.isRestoring && !pro.isPurchasing,
                modifier = Modifier.fillMaxWidth(),
                shape = androidx.compose.foundation.shape.CircleShape,
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = colors.surfaceElevated,
                    contentColor = colors.textPrimary,
                ),
            ) {
                Text(if (pro.isRestoring) "Restoring…" else "Restore Purchases", fontWeight = FontWeight.SemiBold)
            }
            pro.message?.let { msg ->
                Text(msg, fontSize = 12.sp, color = colors.expense)
            }
        }
    }
}

@Composable
private fun ProFeatureRow(label: String) {
    val colors = LocalLedgerColors.current
    androidx.compose.foundation.layout.Row(
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        androidx.compose.material3.Icon(
            LedgerIcons.TrendUp,
            contentDescription = null,
            tint = colors.textPrimary,
            modifier = Modifier.size(16.dp),
        )
        Text(label, fontSize = 14.sp, color = colors.textPrimary)
    }
}
