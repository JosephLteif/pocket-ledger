package com.josephlteif.pocketledger.shared

const val CURRENT_PAYLOAD_VERSION: Int = 1

enum class BackupValidationError {
    EMPTY_PAYLOAD,
    INVALID_JSON_OBJECT,
    MISSING_PAYLOAD_VERSION,
    UNSUPPORTED_FUTURE_VERSION,
    INVALID_PAYLOAD_VERSION,
    MISSING_REQUIRED_SECTION,
}

data class BackupInspection(
    val payloadVersion: Int?,
    val error: BackupValidationError?,
)

object LedgerBackupSchema {
    const val CURRENT_PAYLOAD_VERSION: Int = com.josephlteif.pocketledger.shared.CURRENT_PAYLOAD_VERSION

    private val requiredSections = listOf("accounts", "transactions", "categories")

    /**
     * Validates a read-only backup JSON object without mutating or downgrading newer payloads.
     */
    fun inspectPayloadJson(json: String): BackupInspection {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) {
            return BackupInspection(null, BackupValidationError.EMPTY_PAYLOAD)
        }

        val fields = JsonObjectScanner(trimmed).parseTopLevelObject()
            ?: return BackupInspection(null, BackupValidationError.INVALID_JSON_OBJECT)

        val wrapped = "format" in fields
        if (wrapped && (fields["format"] !in listOf("\"pocket-ledger-backup\"", "\"pocket-ledger-backup-bundle\"") ||
                "payloadVersion" in fields)) {
            return BackupInspection(null, BackupValidationError.INVALID_JSON_OBJECT)
        }
        val rawVersion = fields[if (wrapped) "version" else "payloadVersion"]
            ?: return BackupInspection(null, BackupValidationError.MISSING_PAYLOAD_VERSION)

        val version = parseStrictInt(rawVersion)
            ?: return BackupInspection(null, BackupValidationError.INVALID_PAYLOAD_VERSION)

        if (version <= 0) {
            return BackupInspection(version, BackupValidationError.INVALID_PAYLOAD_VERSION)
        }
        if (version > CURRENT_PAYLOAD_VERSION) {
            return BackupInspection(version, BackupValidationError.UNSUPPORTED_FUTURE_VERSION)
        }

        val payload = if (wrapped) JsonObjectScanner(fields["data"].orEmpty()).parseTopLevelObject() else fields
        val hasAllSections = requiredSections.all { section ->
            payload?.get(section)?.startsWith('[') == true
        }
        if (!hasAllSections || (fields["format"] == "\"pocket-ledger-backup-bundle\"" &&
                fields["attachments"]?.startsWith('[') != true)) {
            return BackupInspection(version, BackupValidationError.MISSING_REQUIRED_SECTION)
        }

        return BackupInspection(version, null)
    }

    private fun parseStrictInt(raw: String): Int? {
        if (raw.isEmpty()) return null
        val start = if (raw[0] == '-') 1 else 0
        if (start >= raw.length) return null
        if (raw[start] == '0' && raw.length > start + 1) return null
        for (i in start until raw.length) {
            if (raw[i] !in '0'..'9') return null
        }
        return raw.toIntOrNull()
    }
}

private class JsonObjectScanner(private val input: String) {
    private var pos: Int = 0
    private val maxDepth: Int = 64

    fun parseTopLevelObject(): Map<String, String>? {
        skipWhitespace()
        if (pos >= input.length || input[pos] != '{') return null
        pos++
        skipWhitespace()

        val fields = LinkedHashMap<String, String>()
        if (pos < input.length && input[pos] == '}') {
            pos++
            skipWhitespace()
            return if (pos == input.length) fields else null
        }

        while (true) {
            val key = readString() ?: return null
            if (key in fields) return null
            skipWhitespace()
            if (pos >= input.length || input[pos] != ':') return null
            pos++
            skipWhitespace()

            val valueStart = pos
            val startsArray = pos < input.length && input[pos] == '['
            if (!skipValue(depth = 1)) return null
            // Avoid copying megabytes of Base64 attachments or large section arrays; only scalar
            // headers and the wrapped "data" object need their full text.
            fields[key] = if (startsArray) "[" else input.substring(valueStart, pos).trim()

            skipWhitespace()
            if (pos >= input.length) return null
            when (input[pos]) {
                ',' -> {
                    pos++
                    skipWhitespace()
                }
                '}' -> {
                    pos++
                    skipWhitespace()
                    return if (pos == input.length) fields else null
                }
                else -> return null
            }
        }
    }

    private fun skipValue(depth: Int): Boolean {
        if (depth > maxDepth || pos >= input.length) return false
        return when (input[pos]) {
            '"' -> readString(capture = false) != null
            '{' -> skipObject(depth + 1)
            '[' -> skipArray(depth + 1)
            't' -> matchLiteral("true")
            'f' -> matchLiteral("false")
            'n' -> matchLiteral("null")
            '-', in '0'..'9' -> skipNumber()
            else -> false
        }
    }

    private fun skipObject(depth: Int): Boolean {
        if (depth > maxDepth) return false
        pos++
        skipWhitespace()
        if (pos < input.length && input[pos] == '}') {
            pos++
            return true
        }
        val keys = mutableSetOf<String>()
        while (true) {
            if (!keys.add(readString() ?: return false)) return false
            skipWhitespace()
            if (pos >= input.length || input[pos] != ':') return false
            pos++
            skipWhitespace()
            if (!skipValue(depth)) return false
            skipWhitespace()
            if (pos >= input.length) return false
            when (input[pos]) {
                ',' -> {
                    pos++
                    skipWhitespace()
                }
                '}' -> {
                    pos++
                    return true
                }
                else -> return false
            }
        }
    }

    private fun skipArray(depth: Int): Boolean {
        if (depth > maxDepth) return false
        pos++
        skipWhitespace()
        if (pos < input.length && input[pos] == ']') {
            pos++
            return true
        }
        while (true) {
            if (!skipValue(depth)) return false
            skipWhitespace()
            if (pos >= input.length) return false
            when (input[pos]) {
                ',' -> {
                    pos++
                    skipWhitespace()
                }
                ']' -> {
                    pos++
                    return true
                }
                else -> return false
            }
        }
    }

    private fun readString(capture: Boolean = true): String? {
        if (pos >= input.length || input[pos] != '"') return null
        pos++
        // A receipt value can contain megabytes of Base64. Only keys require decoding.
        val builder = if (capture) StringBuilder() else null
        while (pos < input.length) {
            val ch = input[pos++]
            when {
                ch == '"' -> return builder?.toString().orEmpty()
                ch == '\\' -> {
                    val escaped = readEscapedChar() ?: return null
                    builder?.append(escaped)
                }
                ch.code < 0x20 -> return null
                else -> builder?.append(ch)
            }
        }
        return null
    }

    private fun readEscapedChar(): Char? {
        if (pos >= input.length) return null
        return when (val ch = input[pos++]) {
            '"', '\\', '/' -> ch
            'b' -> '\b'
            'f' -> '\u000C'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> readUnicodeEscape()
            else -> null
        }
    }

    private fun readUnicodeEscape(): Char? {
        if (pos + 4 > input.length) return null
        var value = 0
        repeat(4) {
            val hex = input[pos++]
            val digit = when (hex) {
                in '0'..'9' -> hex - '0'
                in 'a'..'f' -> hex - 'a' + 10
                in 'A'..'F' -> hex - 'A' + 10
                else -> return null
            }
            value = (value shl 4) or digit
        }
        return Char(value)
    }

    private fun skipNumber(): Boolean {
        if (pos < input.length && input[pos] == '-') pos++
        if (pos >= input.length) return false
        if (input[pos] == '0') {
            pos++
        } else if (input[pos] in '1'..'9') {
            skipDigits()
        } else {
            return false
        }
        if (pos < input.length && input[pos] == '.') {
            pos++
            if (!skipDigits()) return false
        }
        if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
            pos++
            if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
            if (!skipDigits()) return false
        }
        return true
    }

    private fun skipDigits(): Boolean {
        val start = pos
        while (pos < input.length && input[pos] in '0'..'9') {
            pos++
        }
        return pos > start
    }

    private fun matchLiteral(literal: String): Boolean {
        if (!input.startsWith(literal, pos)) return false
        pos += literal.length
        return true
    }

    private fun skipWhitespace() {
        while (pos < input.length && input[pos] in " \t\n\r") {
            pos++
        }
    }
}
