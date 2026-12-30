package com.josephlteif.pocketledger.shared

data class LedgerMetalQuoteResponse(
    val usdPricePerTroyOunceText: String,
    val symbol: String?,
    val currency: String?,
    val updatedAt: String?,
    val timestamp: String?,
)

object LedgerMetalQuotes {
    private const val MAX_PRICE_USD_PER_TROY_OUNCE = 1_000_000.0

    fun symbolForMetal(metal: String): String? = when (metal.lowercase()) {
        "gold" -> "XAU"
        "silver" -> "XAG"
        else -> null
    }

    fun endpointUrl(metal: String): String? =
        symbolForMetal(metal)?.let { "https://api.gold-api.com/price/$it/USD" }

    fun parseResponse(json: String, expectedSymbol: String?): LedgerMetalQuoteResponse? {
        val fields = runCatching { QuoteJsonReader(json).readRootObject() }.getOrNull() ?: return null
        val priceValue = fields["price"] ?: fields["usdPricePerTroyOunce"] ?: return null
        val priceText = (priceValue as? QuoteJsonValue.Scalar)?.value ?: return null
        val price = priceText.toDoubleOrNull()?.takeIf {
            it.isFinite() && it > 0.0 && it < MAX_PRICE_USD_PER_TROY_OUNCE
        } ?: return null
        if (!fields.hasValidOptionalString("symbol") || !fields.hasValidOptionalString("currency")) return null
        val symbol = (fields["symbol"] as? QuoteJsonValue.Scalar)?.value
        val currency = (fields["currency"] as? QuoteJsonValue.Scalar)?.value
        if (expectedSymbol != null && symbol != expectedSymbol) return null
        if (currency != null && currency != "USD") return null
        if (!fields.hasValidOptionalScalar("updatedAt") || !fields.hasValidOptionalScalar("timestamp")) return null
        val updatedAt = (fields["updatedAt"] as? QuoteJsonValue.Scalar)?.value
        val timestamp = (fields["timestamp"] as? QuoteJsonValue.Scalar)?.value
        return LedgerMetalQuoteResponse(priceText, symbol, currency, updatedAt, timestamp)
    }

    fun usdPerTroyOunceToUsdPerGram(usdPerTroyOunce: Double): Double? {
        if (!usdPerTroyOunce.isFinite() || usdPerTroyOunce <= 0.0) return null
        return (usdPerTroyOunce / GRAMS_PER_TROY_OUNCE).takeIf { it.isFinite() && it > 0.0 }
    }

    private fun Map<String, QuoteJsonValue>.hasValidOptionalString(key: String): Boolean =
        this[key]?.let { it is QuoteJsonValue.Scalar && it.isString } ?: true

    private fun Map<String, QuoteJsonValue>.hasValidOptionalScalar(key: String): Boolean =
        this[key]?.let { it is QuoteJsonValue.Scalar } ?: true
}

private sealed class QuoteJsonValue {
    data class Scalar(val value: String, val isString: Boolean) : QuoteJsonValue()
    data class ObjectValue(val fields: Map<String, QuoteJsonValue>) : QuoteJsonValue()
    object Other : QuoteJsonValue()
}

private class QuoteJsonReader(private val input: String) {
    private var index = 0

    fun readRootObject(): Map<String, QuoteJsonValue> {
        skipWhitespace()
        val value = readObject(0)
        skipWhitespace()
        require(index == input.length)
        return value
    }

    private fun readValue(depth: Int): QuoteJsonValue {
        require(depth <= MAX_DEPTH)
        skipWhitespace()
        return when (peek()) {
            '"' -> QuoteJsonValue.Scalar(readString(), true)
            '{' -> QuoteJsonValue.ObjectValue(readObject(depth + 1))
            '[' -> { readArray(depth + 1); QuoteJsonValue.Other }
            't' -> { readLiteral("true"); QuoteJsonValue.Other }
            'f' -> { readLiteral("false"); QuoteJsonValue.Other }
            'n' -> { readLiteral("null"); QuoteJsonValue.Other }
            else -> QuoteJsonValue.Scalar(readNumber(), false)
        }
    }

    private fun readObject(depth: Int): Map<String, QuoteJsonValue> {
        require(depth <= MAX_DEPTH)
        expect('{')
        skipWhitespace()
        val fields = mutableMapOf<String, QuoteJsonValue>()
        if (take('}')) return fields
        while (true) {
            skipWhitespace()
            val key = readString()
            skipWhitespace()
            expect(':')
            require(!fields.containsKey(key))
            fields[key] = readValue(depth + 1)
            skipWhitespace()
            if (take('}')) return fields
            expect(',')
        }
    }

    private fun readArray(depth: Int) {
        require(depth <= MAX_DEPTH)
        expect('[')
        skipWhitespace()
        if (take(']')) return
        while (true) {
            readValue(depth + 1)
            skipWhitespace()
            if (take(']')) return
            expect(',')
        }
    }

    private fun readString(): String {
        expect('"')
        val value = StringBuilder()
        while (index < input.length) {
            val char = input[index++]
            when (char) {
                '"' -> return value.toString()
                '\\' -> value.append(readEscape())
                else -> { require(char.code >= 0x20); value.append(char) }
            }
        }
        error("Unterminated JSON string")
    }

    private fun readEscape(): Char {
        require(index < input.length)
        return when (val char = input[index++]) {
            '"', '\\', '/' -> char
            'b' -> '\b'
            'f' -> '\u000C'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> readUnicodeEscape()
            else -> error("Invalid JSON escape")
        }
    }

    private fun readUnicodeEscape(): Char {
        require(index + 4 <= input.length)
        val codeUnit = input.substring(index, index + 4).toIntOrNull(16) ?: error("Invalid JSON escape")
        index += 4
        return codeUnit.toChar()
    }

    private fun readNumber(): String {
        val start = index
        take('-')
        if (take('0')) require(peekOrNull()?.isAsciiDigit() != true) else readIntegerDigits()
        if (take('.')) readRequiredDigits()
        if (take('e') || take('E')) {
            if (!take('+')) take('-')
            readRequiredDigits()
        }
        return input.substring(start, index).also { require(it.isNotEmpty()) }
    }

    private fun readIntegerDigits() {
        require(peekOrNull()?.let { it in '1'..'9' } == true)
        while (peekOrNull()?.isAsciiDigit() == true) index++
    }

    private fun readRequiredDigits() {
        require(peekOrNull()?.isAsciiDigit() == true)
        while (peekOrNull()?.isAsciiDigit() == true) index++
    }

    private fun readLiteral(literal: String) {
        require(index + literal.length <= input.length)
        require(input.substring(index, index + literal.length) == literal)
        index += literal.length
    }

    private fun skipWhitespace() {
        while (peekOrNull() == ' ' || peekOrNull() == '\n' || peekOrNull() == '\r' || peekOrNull() == '\t') index++
    }

    private fun expect(char: Char) { require(take(char)) }

    private fun take(char: Char): Boolean {
        if (peekOrNull() != char) return false
        index++
        return true
    }

    private fun peek(): Char = peekOrNull() ?: error("Unexpected end of JSON")

    private fun peekOrNull(): Char? = input.getOrNull(index)

    private fun Char.isAsciiDigit(): Boolean = this in '0'..'9'

    private companion object { const val MAX_DEPTH = 64 }
}
