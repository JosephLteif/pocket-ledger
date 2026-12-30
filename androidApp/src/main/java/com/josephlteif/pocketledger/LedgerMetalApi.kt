package com.josephlteif.pocketledger

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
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
        val symbol = when (normalized) {
            "gold" -> "XAU"
            "silver" -> "XAG"
            else -> return null
        }
        val now = System.currentTimeMillis()
        synchronized(cache) {
            val cached = cache[symbol]
            if (!force && cached != null && now - cached.fetchedAtMillis < CACHE_TTL_MILLIS) {
                return cached
            }
        }
        return withContext(Dispatchers.IO) {
            val conn = (URL("https://api.gold-api.com/price/$symbol/USD").openConnection() as? HttpURLConnection)
                ?: return@withContext null
            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = TIMEOUT_MS
                conn.readTimeout = TIMEOUT_MS
                conn.setRequestProperty("Accept", "application/json")
                if (conn.responseCode !in 200..299) return@withContext null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val usdPerOz = parseGoldApiPrice(body) ?: return@withContext null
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
}

fun parseGoldApiPrice(jsonBody: String): BigDecimal? = runCatching {
    val obj = JSONObject(jsonBody)
    val raw = obj.opt("price")?.toString()?.trim() ?: return null
    BigDecimal(raw).takeIf { it.signum() > 0 }
}.getOrNull()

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
fun GainLossHistoryChart(
    title: String,
    points: List<GainHistoryPoint>,
    currency: String,
    balancesHidden: Boolean,
) {
    if (points.size < 2) return
    val colors = LocalLedgerColors.current
    val values = points.map { it.valueMinor.toFloat() }
    val minVal = minOf(0f, values.min())
    val maxVal = maxOf(0f, values.max())
    val span = (maxVal - minVal).takeIf { it > 0f } ?: 1f
    val latest = points.last().valueMinor
    val lineColor = if (latest >= 0L) colors.positive else colors.expense
    val baselineColor = colors.divider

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
        Canvas(modifier = Modifier.fillMaxWidth().height(110.dp)) {
            val padY = 12f
            val chartH = (size.height - padY * 2f).coerceAtLeast(1f)
            fun yFor(v: Float): Float = padY + chartH * (1f - (v - minVal) / span)
            val zeroY = yFor(0f)
            drawLine(
                color = baselineColor,
                start = Offset(0f, zeroY),
                end = Offset(size.width, zeroY),
                strokeWidth = 2f,
            )
            val stepX = size.width / (points.size - 1).coerceAtLeast(1)
            val path = Path()
            val offsets = points.mapIndexed { idx, pt ->
                Offset(idx * stepX, yFor(pt.valueMinor.toFloat()))
            }
            offsets.forEachIndexed { idx, offset ->
                if (idx == 0) path.moveTo(offset.x, offset.y) else path.lineTo(offset.x, offset.y)
            }
            drawPath(path, color = lineColor, style = Stroke(width = 5f, cap = StrokeCap.Round))
            offsets.forEach { pt ->
                drawCircle(color = lineColor, radius = 6f, center = pt)
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(points.first().label, color = colors.textSecondary, fontSize = 11.sp)
            Text(points.last().label, color = colors.textSecondary, fontSize = 11.sp)
        }
    }
}
