package com.gympro.domain.validation

object IranianInputValidator {
    fun normalizeDigits(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - '\u06F0'.code)).toChar())
                in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - '\u0660'.code)).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun normalizeMobileOrNull(raw: String): String? {
        val normalized = normalizeDigits(raw).trim()
        if (normalized.length != 11) return null
        if (!normalized.startsWith("09")) return null
        for (ch in normalized) {
            if (ch !in '0'..'9') return null
        }
        return normalized
    }

    fun isValidMobile(raw: String): Boolean = normalizeMobileOrNull(raw) != null

    fun isStrongPassword(password: String): Boolean =
        password.length >= 8 && password.any { it.isLetter() } && password.any { it.isDigit() }
}
