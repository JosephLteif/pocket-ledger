package com.josephlteif.pocketledger

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.josephlteif.pocketledger.shared.LedgerMetalQuotes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.net.HttpURLConnection
import java.net.URL

data class MetalSpotQuote(
    val metal: String,
    val usdPerTroyOunce: BigDecimal,
    val fetchedAtMillis: Long,
)

object LedgerMetalApi {
    private const val CACHE_TTL_MILLIS = 15L * 60L * 1000L
    private const val TIMEOUT_MS = 8_000
    private val cache = mutableMapOf<String, MetalSpotQuote>()

    suspend fun fetchUsdPerOunce(metal: String, force: Boolean = false): MetalSpotQuote? {
        val normalized = metal.lowercase()
        val symbol = LedgerMetalQuotes.symbolForMetal(normalized) ?: return null
        val endpointUrl = LedgerMetalQuotes.endpointUrl(normalized) ?: return null
        val now = System.currentTimeMillis()
        synchronized(cache) {
            val cached = cache[symbol]
            if (!force && cached != null && now - cached.fetchedAtMillis < CACHE_TTL_MILLIS) {
                return cached
            }
        }
        return withContext(Dispatchers.IO) {
            val conn = (URL(endpointUrl).openConnection() as? HttpURLConnection)
                ?: return@withContext null
            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = TIMEOUT_MS
                conn.readTimeout = TIMEOUT_MS
                conn.setRequestProperty("Accept", "application/json")
                if (conn.responseCode !in 200..299) return@withContext null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val usdPerOz = LedgerMetalQuotes.parseResponse(body, symbol)
                    ?.usdPricePerTroyOunceText?.toBigDecimalOrNull() ?: return@withContext null
                val quote = MetalSpotQuote(normalized, usdPerOz, System.currentTimeMillis())
                synchronized(cache) { cache[symbol] = quote }
                quote
            } catch (_: Exception) {
                null
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun fetchAndStoreUsdPerOunce(
        metal: String,
        dao: LedgerDao,
        force: Boolean = false,
    ): MetalSpotQuote? {
        val quote = fetchUsdPerOunce(metal, force) ?: return null
        dao.upsert(LedgerMetalQuoteEntity(quote.metal, quote.usdPerTroyOunce.toPlainString(), quote.fetchedAtMillis))
        return quote
    }
}

fun parseGoldApiPrice(jsonBody: String): BigDecimal? =
    LedgerMetalQuotes.parseResponse(jsonBody, null)
        ?.usdPricePerTroyOunceText?.toBigDecimalOrNull()
        ?.takeIf { it.signum() > 0 }

fun convertUsdPerOzToCurrencyPerGram(
    usdPerOz: BigDecimal,
    currency: String,
    exchangeRates: List<LedgerExchangeRateEntity>,
): BigDecimal? {
    if (usdPerOz.signum() <= 0) return null
    val usdPerGram = usdPerOz.divide(GRAMS_PER_TROY_OUNCE, MathContext(10, RoundingMode.HALF_UP))
    if (currency.equals("USD", ignoreCase = true)) {
        return usdPerGram.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros()
    }
    val rate = resolveRateMultiplier("USD", currency, exchangeRates) ?: return null
    return usdPerGram.multiply(rate).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros()
}

fun resolveRateMultiplier(
    fromCurrency: String,
    toCurrency: String,
    exchangeRates: List<LedgerExchangeRateEntity>,
): BigDecimal? {
    if (fromCurrency.equals(toCurrency, ignoreCase = true)) return BigDecimal.ONE
    val direct = exchangeRates.firstOrNull {
        it.baseCurrency.equals(fromCurrency, true) && it.quoteCurrency.equals(toCurrency, true)
    }?.rateText?.trim()?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
    if (direct != null) return direct
    val reverse = exchangeRates.firstOrNull {
        it.baseCurrency.equals(toCurrency, true) && it.quoteCurrency.equals(fromCurrency, true)
    }?.rateText?.trim()?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return null
    return BigDecimal.ONE.divide(reverse, MathContext(10, RoundingMode.HALF_UP))
}

data class GainHistoryPoint(
    val label: String,
    val valueMinor: Long,
)

@Composable
fun PhysicalAssetGainHistoryCard(
    account: LedgerAccount,
    snapshot: LedgerSnapshot,
    balancesHidden: Boolean,
    showAccountHeader: Boolean = false,
    onOpenAccount: (() -> Unit)? = null,
) {
    val colors = LocalLedgerColors.current
    val purchases = remember(snapshot.metalPurchases, account.id) {
        snapshot.metalPurchases.filter { it.accountId == account.id }
    }
    val availableMetals = remember(purchases) {
        purchases.map { it.metal.lowercase() }.distinct()
    }
    var selectedMetal by remember(account.id, availableMetals) { mutableStateOf<String?>(null) }
    val filteredPurchases = remember(purchases, selectedMetal) {
        if (selectedMetal == null) purchases else purchases.filter { it.metal.equals(selectedMetal, true) }
    }
    val hasPricedHolding = remember(filteredPurchases, snapshot.metalSales, snapshot.metalPrices) {
        filteredPurchases.any { lot -> lotEstimatedValueMinor(lot, snapshot.metalSales, snapshot.metalPrices) != null }
    }
    val chartPoints = remember(filteredPurchases, snapshot.metalSales, snapshot.metalPrices, hasPricedHolding) {
        if (!hasPricedHolding || filteredPurchases.isEmpty()) {
            emptyList()
        } else {
            val points = mutableListOf<GainHistoryPoint>()
            val firstDate = filteredPurchases.minOf { it.date }
            points.add(GainHistoryPoint(formatEpochDate(firstDate), 0L))
            var realizedCumulative = 0L
            snapshot.metalSales
                .filter { s -> filteredPurchases.any { it.id == s.purchaseId } }
                .sortedBy { it.date }
                .forEach { sale ->
                    realizedCumulative += (sale.proceedsMinor - sale.costMinor)
                    points.add(GainHistoryPoint(formatEpochDate(sale.date), realizedCumulative))
                }
            val currentUnrealized = filteredPurchases.sumOf { lot ->
                val est = lotEstimatedValueMinor(lot, snapshot.metalSales, snapshot.metalPrices) ?: return@sumOf 0L
                est - lot.remainingCostMinor(snapshot.metalSales)
            }
            points.add(GainHistoryPoint("Today", realizedCumulative + currentUnrealized))
            points
        }
    }

    LedgerCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (showAccountHeader) "Physical asset gain/loss · ${account.name}" else "Gain/loss over time",
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (availableMetals.size == 1) {
                Text(
                    availableMetals.first().replaceFirstChar { it.uppercase() },
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            } else if (onOpenAccount != null) {
                androidx.compose.material3.TextButton(onClick = onOpenAccount) {
                    Text("Details", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        if (availableMetals.size > 1) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedMetal == null,
                    onClick = { selectedMetal = null },
                    label = { Text("All metals", fontSize = 12.sp) },
                )
                availableMetals.forEach { metal ->
                    FilterChip(
                        selected = selectedMetal == metal,
                        onClick = { selectedMetal = metal },
                        label = { Text(metal.replaceFirstChar { it.uppercase() }, fontSize = 12.sp) },
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        when {
            balancesHidden -> {
                Text(
                    "Reveal balances to view this history chart.",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                )
            }
            availableMetals.isEmpty() -> {
                Text(
                    "Add a gold or silver holding to start daily tracking.",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                )
            }
            chartPoints.isEmpty() -> {
                Text(
                    "Daily history starts once a current metal price is available.",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                )
            }
            else -> {
                val latest = chartPoints.last()
                val sign = if (latest.valueMinor > 0L) "+" else ""
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Latest · ${latest.label}",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "$sign${formatCurrencyAmount(latest.valueMinor, account.currency)}",
                        color = if (latest.valueMinor >= 0L) colors.positive else colors.expense,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(8.dp))
                GainHistoryChartCanvas(
                    points = chartPoints,
                    currency = account.currency,
                    lineColor = colors.accent,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Daily snapshots · last 365 days",
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@Composable
private fun GainHistoryChartCanvas(
    points: List<GainHistoryPoint>,
    currency: String,
    lineColor: androidx.compose.ui.graphics.Color,
) {
    val colors = LocalLedgerColors.current
    val values = points.map { it.valueMinor.toFloat() }
    val rawMin = minOf(0f, values.min())
    val rawMax = maxOf(0f, values.max())
    val pad = maxOf((rawMax - rawMin) * 0.14f, 1f)
    val minVal = rawMin - pad
    val maxVal = rawMax + pad
    val span = (maxVal - minVal).coerceAtLeast(1f)
    val dividerColor = colors.divider

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(
            modifier = Modifier.width(68.dp).height(150.dp).padding(end = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(formatCurrencyAmount(rawMax.toLong(), currency), color = colors.textSecondary, fontSize = 10.sp, maxLines = 1)
            Text(formatCurrencyAmount(0L, currency), color = colors.textSecondary, fontSize = 10.sp, maxLines = 1)
            Text(formatCurrencyAmount(rawMin.toLong(), currency), color = colors.textSecondary, fontSize = 10.sp, maxLines = 1)
        }
        Box(Modifier.weight(1f).height(150.dp)) {
            Canvas(modifier = Modifier.fillMaxWidth().height(150.dp)) {
                val padY = 10f
                val chartH = (size.height - padY * 2f).coerceAtLeast(1f)
                fun yFor(v: Float): Float = padY + chartH * (1f - (v - minVal) / span)

                val topY = yFor(rawMax)
                val zeroY = yFor(0f)
                val botY = yFor(rawMin)
                drawLine(dividerColor.copy(alpha = 0.5f), Offset(0f, topY), Offset(size.width, topY), strokeWidth = 1.5f)
                drawLine(dividerColor, Offset(0f, zeroY), Offset(size.width, zeroY), strokeWidth = 2.5f)
                drawLine(dividerColor.copy(alpha = 0.5f), Offset(0f, botY), Offset(size.width, botY), strokeWidth = 1.5f)

                val stepX = size.width / (points.size - 1).coerceAtLeast(1)
                val offsets = points.mapIndexed { idx, pt ->
                    Offset(idx * stepX, yFor(pt.valueMinor.toFloat()))
                }
                val path = Path()
                offsets.forEachIndexed { idx, offset ->
                    if (idx == 0) path.moveTo(offset.x, offset.y) else path.lineTo(offset.x, offset.y)
                }
                drawPath(path, color = lineColor, style = Stroke(width = 5f, cap = StrokeCap.Round))
                offsets.forEach { pt ->
                    drawCircle(color = lineColor, radius = 6.5f, center = pt)
                }
            }
        }
    }
    Spacer(Modifier.height(4.dp))
    Row(Modifier.fillMaxWidth().padding(start = 68.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(points.first().label, color = colors.textSecondary, fontSize = 11.sp)
        Text(points.last().label, color = colors.textSecondary, fontSize = 11.sp)
    }
}

@Composable
fun GainLossHistoryChart(
    title: String,
    points: List<GainHistoryPoint>,
    currency: String,
    balancesHidden: Boolean,
) {
    if (points.size < 2) return
    val colors = LocalLedgerColors.current
    val latest = points.last().valueMinor
    val lineColor = if (latest >= 0L) colors.positive else colors.expense

    LedgerCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            val sign = if (latest > 0L) "+" else ""
            Text(
                if (balancesHidden) "••••" else "$sign${formatCurrencyAmount(latest, currency)}",
                color = lineColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(10.dp))
        if (balancesHidden) {
            Text("Reveal balances to view this history chart.", color = colors.textSecondary, fontSize = 12.sp)
        } else {
            GainHistoryChartCanvas(points = points, currency = currency, lineColor = lineColor)
        }
    }
}
