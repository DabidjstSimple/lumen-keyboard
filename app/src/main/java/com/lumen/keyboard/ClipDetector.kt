package com.lumen.keyboard

import java.util.Locale

/** What a clipboard entry looks like, used for icons and smart suggestions. */
enum class ClipKind { TEXT, PHONE, ADDRESS, LINK, EMAIL, IMAGE }

/**
 * Pure, on-device classification of clipboard text. Nothing is sent anywhere.
 */
object ClipDetector {

    private val EMAIL = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val LINK = Regex("^(https?://|www\\.)\\S+$", RegexOption.IGNORE_CASE)
    private val DOMAIN = Regex("^[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)*\\.(com|org|net|io|dev|app|co|me|info|edu|gov|uk|de|fr|es|it|nl|ru|in|br|ca|au|jp|cn)(/\\S*)?$", RegexOption.IGNORE_CASE)
    private val PHONE_CHARS = Regex("^\\+?[0-9][0-9\\-(). ]{5,}$")
    private val STREET = Regex("\\b\\d{1,5}[A-Za-z]?\\s+[A-Za-z0-9.'-]+(\\s+[A-Za-z0-9.'-]+){0,4}\\s+(street|st|avenue|ave|road|rd|boulevard|blvd|lane|ln|drive|dr|court|ct|way|place|pl|terrace|ter|circle|cir|highway|hwy|square|sq)\\b", RegexOption.IGNORE_CASE)
    private val DIGITS_ONLY = Regex("^\\d{4,8}$")
    private val CARD_LIKE = Regex("^[0-9][0-9 -]{11,22}[0-9]$")
    private val PASSWORD_HINT = Regex("(password|passcode|pass phrase|passphrase|\\bpin\\s*:|one[- ]time code|verification code|2fa code|recovery code)", RegexOption.IGNORE_CASE)

    fun detect(text: String): ClipKind {
        val t = text.trim()
        if (t.isEmpty()) return ClipKind.TEXT
        if (t.length <= 320 && EMAIL.matches(t)) return ClipKind.EMAIL
        if (t.length <= 2048 && (LINK.matches(t) || (t.length <= 120 && DOMAIN.matches(t) && !t.contains(' ')))) return ClipKind.LINK
        if (isPhone(t)) return ClipKind.PHONE
        if (t.length <= 240 && STREET.containsMatchIn(t)) return ClipKind.ADDRESS
        return ClipKind.TEXT
    }

    /** True for values that look like a phone number (7-15 digits, phone punctuation allowed). */
    fun isPhone(text: String): Boolean {
        val t = text.trim()
        if (t.length < 7 || t.length > 24) return false
        if (!PHONE_CHARS.matches(t)) return false
        val digits = t.count { it.isDigit() }
        return digits in 7..15
    }

    /**
     * Clips that should never be stored: one-time codes, payment card numbers and anything
     * that looks like a password. Password fields are also skipped separately by the service.
     */
    fun looksSensitive(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        if (DIGITS_ONLY.matches(t)) return true
        if (CARD_LIKE.matches(t) && t.count { it.isDigit() } in 13..19) {
            // Card numbers pass the Luhn checksum; arbitrary order/reference numbers usually do not.
            if (passesLuhn(t.filter { it.isDigit() })) return true
        }
        if (PASSWORD_HINT.containsMatchIn(t)) return true
        return false
    }

    fun isScreenshotLabel(label: String?): Boolean {
        val l = label?.lowercase(Locale.US) ?: return false
        return l.contains("screenshot") || l.contains("screen shot") || l.contains("screen_capture") || l.contains("screencapture")
    }

    fun typeLabel(kind: ClipKind, text: String, screenshot: Boolean): String {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        return when (kind) {
            ClipKind.IMAGE -> if (screenshot) "📸 Screenshot" else "🖼 Image"
            ClipKind.PHONE -> "📞 $clean"
            ClipKind.ADDRESS -> "📍 $clean"
            ClipKind.LINK -> "🔗 $clean"
            ClipKind.EMAIL -> "✉ $clean"
            ClipKind.TEXT -> clean
        }
    }

    private fun passesLuhn(digits: String): Boolean {
        if (digits.length < 12) return false
        var sum = 0
        var double = false
        for (i in digits.length - 1 downTo 0) {
            var n = digits[i] - '0'
            if (double) {
                n *= 2
                if (n > 9) n -= 9
            }
            sum += n
            double = !double
        }
        return sum % 10 == 0
    }
}
