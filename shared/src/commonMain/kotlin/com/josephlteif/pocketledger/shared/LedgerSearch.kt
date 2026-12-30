package com.josephlteif.pocketledger.shared

object LedgerSearch {
    private val folds = buildMap<Char, String> {
        listOf(
            "a" to "àáâãäåāăąǎǟǡǻȁȃạảấầẩẫậắằẳẵặ",
            "c" to "çćĉċč",
            "d" to "ďđð",
            "e" to "èéêëēĕėęěȅȇẹẻẽếềểễệ",
            "g" to "ĝğġģ",
            "h" to "ĥħ",
            "i" to "ìíîïĩīĭįıǐȉȋịỉ",
            "j" to "ĵ",
            "k" to "ķ",
            "l" to "ĺļľŀł",
            "n" to "ñńņňŉŋ",
            "o" to "òóôõöøōŏőǒǫǭȍȏơọỏốồổỗộớờởỡợ",
            "r" to "ŕŗř",
            "s" to "śŝşšș",
            "t" to "ţťŧț",
            "u" to "ùúûüũūŭůűųǔǖǘǚǜȕȗưụủứừửữự",
            "w" to "ŵ",
            "y" to "ýÿŷỳỵỷỹ",
            "z" to "źżž",
            "ae" to "æǽ",
            "oe" to "œ",
            "ss" to "ß",
            "th" to "þ",
        ).forEach { (replacement, characters) ->
            characters.forEach { put(it, replacement) }
        }
    }

    fun fold(value: String): String = buildString {
        value.lowercase().forEach { character ->
            if (character.category !in combiningMarkCategories) {
                val replacement = folds[character]
                if (replacement == null) append(character) else append(replacement)
            }
        }
    }

    fun tokens(query: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        fold(query).forEach { character ->
            if (character.isLetterOrDigit()) current.append(character)
            else if (current.isNotEmpty()) {
                result.add(current.toString())
                current.setLength(0)
            }
        }
        if (current.isNotEmpty()) result.add(current.toString())
        return result
    }

    /** Every query token must occur in at least one searchable field. */
    fun matches(query: String, fields: List<String>): Boolean {
        val queryTokens = tokens(query)
        if (queryTokens.isEmpty()) return query.isBlank()
        val normalizedFields = fields.map(::fold)
        return queryTokens.all { token -> normalizedFields.any { it.contains(token) } }
    }

    private val combiningMarkCategories = setOf(
        CharCategory.NON_SPACING_MARK,
        CharCategory.COMBINING_SPACING_MARK,
        CharCategory.ENCLOSING_MARK,
    )
}
