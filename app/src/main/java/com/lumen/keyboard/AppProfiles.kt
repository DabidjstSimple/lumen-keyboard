package com.lumen.keyboard

import android.view.inputmethod.EditorInfo

/**
 * Lightweight per-app awareness. The IME can see the foreground app's package name and the
 * input field type, so the keyboard quietly adapts to where you are typing. Nothing leaves
 * the device and the current profile is always shown as a small chip above the keys.
 */
enum class AppProfile {
    GENERAL, MESSAGING, EMAIL, URL, CODE, PASSWORD;

    /** Short label shown in the strip so the adaptive behaviour is never a surprise. */
    val indicator: String get() = when (this) {
        GENERAL -> ""
        MESSAGING -> "CHAT"
        EMAIL -> "MAIL"
        URL -> "WEB"
        CODE -> "CODE"
        PASSWORD -> "PRIVATE"
    }

    /** Literal tokens offered as quick keys in the suggestion strip. */
    val quickKeys: List<String> get() = when (this) {
        EMAIL -> listOf("@", ".com", ".org")
        URL -> listOf(".com", ".net", "/")
        CODE -> listOf("{", "}", ";", "=")
        else -> emptyList()
    }

    val hideSuggestions: Boolean get() = this == PASSWORD
    val disableLearning: Boolean get() = this == PASSWORD || this == CODE
    val forceSendKey: Boolean get() = this == MESSAGING
}

object AppProfiles {

    private val MESSAGING_HINTS = listOf(
        "whatsapp", "messenger", "telegram", "discord", "slack", "signal",
        "sms", "mms", "message", "chat", "twitter", "instagram", "snapchat",
        "tiktok", "wechat", "viber", "skype", "reddit", "linkedin"
    )
    private val EMAIL_HINTS = listOf("gmail", "outlook", "mail", "inbox", "spark", "protonmail")
    private val CODE_HINTS = listOf("termux", "code", "ide", "aicode", "github", "git.")

    fun detect(packageName: String?, info: EditorInfo?): AppProfile {
        val pkg = (packageName ?: "").lowercase()
        val inputType = info?.inputType ?: 0
        val cls = inputType and EditorInfo.TYPE_MASK_CLASS
        val variation = inputType and EditorInfo.TYPE_MASK_VARIATION

        // Field type is the strongest signal — a password/email/url field is the same
        // everywhere, regardless of the app.
        if (variation == EditorInfo.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            cls == EditorInfo.TYPE_NUMBER_VARIATION_PASSWORD) return AppProfile.PASSWORD
        if (variation == EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS) return AppProfile.EMAIL
        if (variation == EditorInfo.TYPE_TEXT_VARIATION_URI) return AppProfile.URL
        if ((inputType and EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0) return AppProfile.CODE

        // Otherwise fall back to the app package.
        if (MESSAGING_HINTS.any { pkg.contains(it) }) return AppProfile.MESSAGING
        if (EMAIL_HINTS.any { pkg.contains(it) }) return AppProfile.EMAIL
        if (CODE_HINTS.any { pkg.contains(it) }) return AppProfile.CODE
        return AppProfile.GENERAL
    }
}
