package `in`.codebihin.messaging.data

/**
 * Pure Kotlin utility for E.164 international phone normalization and
 * prefix-based packet bucket computation.
 *
 * IMPORTANT: Packet indexing is strictly an optimization helper.
 * Duplicate prevention is enforced atomically on the backend using
 * HMAC-SHA256 phone hashes inside a Firestore transaction.
 */
object PhoneUtils {
    fun normalizeToE164(raw: String, defaultCountryCode: String = "+91"): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val cleaned = trimmed.replace(Regex("[^\\d+]"), "")
        val e164 = when {
            cleaned.startsWith("+") -> cleaned
            cleaned.startsWith("00") && cleaned.length > 4 -> "+${cleaned.drop(2)}"
            cleaned.length == 10 && cleaned.all { it.isDigit() } -> {
                val cc = if (defaultCountryCode.startsWith("+")) defaultCountryCode else "+$defaultCountryCode"
                "$cc$cleaned"
            }
            cleaned.length == 11 && cleaned.startsWith("0") -> {
                val cc = if (defaultCountryCode.startsWith("+")) defaultCountryCode else "+$defaultCountryCode"
                "$cc${cleaned.drop(1)}"
            }
            else -> return null
        }
        val digits = e164.drop(1)
        return if (digits.matches(Regex("^[1-9]\\d{6,14}$"))) "+$digits" else null
    }

    fun isValidE164(e164: String): Boolean {
        return e164.matches(Regex("^\\+[1-9]\\d{6,14}$"))
    }

    /**
     * Example:
     * +919412345678 -> Packet "94"
     * +917612345678 -> Packet "76"
     * +918312345678 -> Packet "83"
     */
    fun computePrefixPacket(e164: String): String {
        val digits = e164.removePrefix("+").filter { it.isDigit() }
        val national = when {
            digits.startsWith("91") && digits.length == 12 -> digits.drop(2)
            digits.length > 10 -> digits.takeLast(10)
            else -> digits
        }
        return national.take(2).ifEmpty { "00" }
    }

    fun maskE164(e164: String): String {
        if (e164.length < 6) return "••••"
        return "${e164.take(3)}••••${e164.takeLast(3)}"
    }
}
