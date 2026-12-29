package com.josephlteif.pocketledger.shared

import kotlin.math.abs

data class ExchangeRateSpec(
    val baseCurrency: String,
    val quoteCurrency: String,
    val quoteUnitsPerBaseUnit: String,
)

object LedgerConversion {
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

        val product = checkedMultiply(reducedValue, reducedMul) ?: return null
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

    private fun parsePositiveDecimal(raw: String): Pair<Long, Long>? {
        val input = raw.trim()
        if (input.isEmpty() || input.startsWith('-')) return null
        val unsigned = if (input.startsWith('+')) input.drop(1) else input
        val whole = unsigned.substringBefore('.')
        val fraction = unsigned.substringAfter('.', "")
        if ('.' in unsigned && fraction.isEmpty()) return null
        if ((whole.isEmpty() && fraction.isEmpty()) ||
            whole.any { it !in '0'..'9' } ||
            fraction.any { it !in '0'..'9' }
        ) return null

        val digits = (whole + fraction).trimStart('0')
        if (digits.isEmpty()) return null
        val numerator = digits.toLongOrNull() ?: return null
        var denominator = 1L
        repeat(fraction.length) {
            denominator = checkedMultiply(denominator, 10L) ?: return null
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
