package com.josephlteif.pocketledger.shared

object LedgerMoney {
    fun recast(minorUnits: Long, fromCurrency: String, toCurrency: String): Long? {
        val fromScale = scaleFor(fromCurrency) ?: return null
        val toScale = scaleFor(toCurrency) ?: return null
        if (fromScale == toScale) return minorUnits

        if (fromScale < toScale) {
            val factor = toScale / fromScale
            if (minorUnits > Long.MAX_VALUE / factor || minorUnits < Long.MIN_VALUE / factor) return null
            return minorUnits * factor
        }

        val factor = fromScale / toScale
        val quotient = minorUnits / factor
        val remainder = minorUnits % factor
        return when {
            remainder >= factor / 2 -> quotient + 1
            remainder <= -factor / 2 -> quotient - 1
            else -> quotient
        }
    }

    /** Parses trimmed ASCII decimal input with an optional sign and no grouping. */
    fun parseMinorUnits(text: String, currency: String): Long? {
        val scale = scaleFor(currency) ?: return null
        val fractionDigits = if (scale == 100L) 2 else 0
        val input = text.trim()
        if (input.isEmpty()) return null

        val whole = input.substringBefore('.')
        val digits = if (whole.startsWith('-') || whole.startsWith('+')) whole.drop(1) else whole
        if (digits.isEmpty() || digits.any { it !in '0'..'9' }) return null
        val fraction = input.substringAfter('.', "")
        if ('.' in input && fraction.isEmpty()) return null
        if (fraction.length > fractionDigits || fraction.any { it !in '0'..'9' }) return null
        return (whole + fraction.padEnd(fractionDigits, '0')).toLongOrNull()
    }

    private fun scaleFor(currency: String): Long? = when (currency) {
        "LBP" -> 1L
        "USD", "EUR" -> 100L
        else -> null
    }
}
