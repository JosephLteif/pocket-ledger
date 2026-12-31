package com.josephlteif.pocketledger.shared

import kotlin.math.abs

data class ExchangeRateSpec(
    val baseCurrency: String,
    val quoteCurrency: String,
    val quoteUnitsPerBaseUnit: String,
)

data class ResolvedExchangeRate(
    val baseCurrency: String,
    val quoteCurrency: String,
    val quoteUnitsPerBaseUnit: String,
    val isInverted: Boolean,
)

object LedgerConversion {
    /** Finds a saved rate for [baseCurrency] -> [quoteCurrency], inverting a reverse pair if needed. */
    fun findRate(
        baseCurrency: String,
        quoteCurrency: String,
        rates: List<ExchangeRateSpec>,
    ): ResolvedExchangeRate? {
        if (baseCurrency == quoteCurrency) return null
        rates.firstOrNull { it.baseCurrency == baseCurrency && it.quoteCurrency == quoteCurrency }?.let { exact ->
            parsePositiveDecimal(exact.quoteUnitsPerBaseUnit) ?: return null
            return ResolvedExchangeRate(baseCurrency, quoteCurrency, exact.quoteUnitsPerBaseUnit.trim(), false)
        }
        val reverse = rates.firstOrNull { it.baseCurrency == quoteCurrency && it.quoteCurrency == baseCurrency } ?: return null
        val (num, den) = parsePositiveDecimal(reverse.quoteUnitsPerBaseUnit) ?: return null
        val inverted = den.toDouble() / num.toDouble()
        if (!inverted.isFinite() || inverted <= 0.0) return null
        return ResolvedExchangeRate(baseCurrency, quoteCurrency, inverted.toString(), true)
    }

    /** Converts minor units using exact rational decimal math with round-half-away-from-zero. */
    fun convertMinorUnits(
        minorUnits: Long,
        fromCurrency: String,
        toCurrency: String,
        exchangeRate: ExchangeRateSpec?,
    ): Long? {
        val fromScale = scaleFor(fromCurrency) ?: return null
        val toScale = scaleFor(toCurrency) ?: return null
        if (fromCurrency == toCurrency) return minorUnits
        val rate = exchangeRate ?: return null
        val (rateNum, rateDen) = parsePositiveDecimal(rate.quoteUnitsPerBaseUnit) ?: return null

        val rawMul: Long
        val rawDen: Long
        when {
            fromCurrency == rate.baseCurrency && toCurrency == rate.quoteCurrency -> {
                rawMul = checkedMultiply(toScale, rateNum) ?: return null
                rawDen = checkedMultiply(fromScale, rateDen) ?: return null
            }
            fromCurrency == rate.quoteCurrency && toCurrency == rate.baseCurrency -> {
                rawMul = checkedMultiply(toScale, rateDen) ?: return null
                rawDen = checkedMultiply(fromScale, rateNum) ?: return null
            }
            else -> return null
        }

        return multiplyDivideRoundPlain(minorUnits, rawMul, rawDen)
    }

    /** Spot price must be in minor units per unit of the recorded quantity. */
    fun assetValueMinor(quantity: String, spotMinor: Long): Long? {
        if (spotMinor <= 0L) return null
        val (numerator, denominator) = parsePositiveDecimal(quantity) ?: return null
        return multiplyDivideRoundPlain(spotMinor, numerator, denominator)
    }

    /** Cost basis for a sale, using identical quantity units for the holding and the sale. */
    fun soldCostMinor(cost: Long, held: Long, sold: Long): Long? {
        if (cost < 0L || held <= 0L || sold !in 1..held) return null
        if (held == sold) return cost
        return multiplyDivideRoundPlain(cost, sold, held)
    }

    private fun multiplyDivideRoundPlain(value: Long, mul: Long, den: Long): Long? {
        if (value == 0L) return 0L
        val g1 = gcd(mul, den)
        val reducedMul = mul / g1
        var reducedDen = den / g1
        val g2 = gcd(value, reducedDen)
        val reducedValue = value / g2
        reducedDen /= g2

        val product = checkedMultiply(reducedValue, reducedMul)
        if (product != null) {
            val quotient = product / reducedDen
            val remainder = product % reducedDen
            val absRemainder = abs(remainder)
            val roundUp = absRemainder >= reducedDen - absRemainder && absRemainder > 0L
            return when {
                !roundUp -> quotient
                remainder > 0L -> if (quotient == Long.MAX_VALUE) null else quotient + 1L
                else -> if (quotient == Long.MIN_VALUE) null else quotient - 1L
            }
        }
        return mulDivDoubleFallback(reducedValue, reducedMul, reducedDen)
    }

    private fun mulDivDoubleFallback(value: Long, mul: Long, den: Long): Long? {
        val result = (value.toDouble() * mul.toDouble()) / den.toDouble()
        if (!result.isFinite()) return null
        val rounded = if (result >= 0.0) kotlin.math.floor(result + 0.5) else kotlin.math.ceil(result - 0.5)
        if (rounded < Long.MIN_VALUE.toDouble() || rounded > Long.MAX_VALUE.toDouble()) return null
        return rounded.toLong()
    }

    private fun parsePositiveDecimal(raw: String): Pair<Long, Long>? {
        val input = raw.trim()
        if (input.isEmpty() || input.startsWith('-')) return null
        val unsigned = if (input.startsWith('+')) input.drop(1) else input
        val expIdx = unsigned.indexOfFirst { it == 'e' || it == 'E' }
        val mantissa = if (expIdx >= 0) unsigned.substring(0, expIdx) else unsigned
        val exponent = if (expIdx >= 0) unsigned.substring(expIdx + 1).toIntOrNull() ?: return null else 0

        val whole = mantissa.substringBefore('.')
        val fraction = mantissa.substringAfter('.', "")
        if ('.' in mantissa && fraction.isEmpty()) return null
        if ((whole.isEmpty() && fraction.isEmpty()) ||
            whole.any { it !in '0'..'9' } ||
            fraction.any { it !in '0'..'9' }
        ) return null

        val rawDigits = (whole + fraction).trimStart('0')
        if (rawDigits.isEmpty()) return null
        var scale10 = exponent - fraction.length
        var sigDigits = rawDigits
        val maxDigits = 14
        val excessPrecision = maxOf(sigDigits.length - maxDigits, -scale10 - 16)
        if (excessPrecision > 0) {
            if (excessPrecision >= sigDigits.length) return null
            val keep = sigDigits.length - excessPrecision
            val roundUp = sigDigits[keep] >= '5'
            val base = sigDigits.substring(0, keep).toLong() + if (roundUp) 1L else 0L
            sigDigits = base.toString()
            scale10 += excessPrecision
        }
        while (sigDigits.length > 1 && sigDigits.endsWith('0')) {
            sigDigits = sigDigits.dropLast(1)
            scale10 += 1
        }
        var numerator = sigDigits.toLongOrNull() ?: return null
        var denominator = 1L
        if (scale10 > 0) {
            repeat(scale10) { numerator = checkedMultiply(numerator, 10L) ?: return null }
        } else if (scale10 < 0) {
            repeat(-scale10) { denominator = checkedMultiply(denominator, 10L) ?: return null }
        }
        val divisor = gcd(numerator, denominator)
        return (numerator / divisor) to (denominator / divisor)
    }

    private fun checkedMultiply(a: Long, b: Long): Long? {
        if (a == 0L || b == 0L) return 0L
        val result = a * b
        if (a == Long.MIN_VALUE && b == -1L) return null
        if (result / a != b) return null
        return result
    }

    private fun gcd(a: Long, b: Long): Long {
        var x = if (a == Long.MIN_VALUE) Long.MIN_VALUE else abs(a)
        var y = abs(b)
        if (x == Long.MIN_VALUE) {
            if (y == 0L) return 1L
            x = abs(x % y)
        }
        while (y != 0L) {
            val t = x % y
            x = y
            y = t
        }
        return if (x == 0L) 1L else x
    }

    private fun scaleFor(currency: String): Long? = when (currency) {
        "LBP" -> 1L
        "USD", "EUR" -> 100L
        else -> null
    }
}
