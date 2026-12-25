package com.lumen.keyboard

import android.content.Context
import android.content.SharedPreferences

data class LumenTheme(
    val id: String,
    val name: String,
    val bgTop: Int,
    val bgBottom: Int,
    val keyTop: Int,
    val keyBottom: Int,
    val keyText: Int,
    val keyTextMuted: Int,
    val accent: Int,
    val accent2: Int,
    val panel: Int,
    val isLight: Boolean,
    /** Secondary keys (shift, delete, ?123) — iOS uses a darker grey for these. */
    val specialKeyTop: Int = keyTop,
    val specialKeyBottom: Int = keyBottom,
    val specialKeyText: Int = keyText,
    /** True for the iOS Light / iOS Dark keycap styles. */
    val isIos: Boolean = false
) {
    fun withAccent(override: Int): LumenTheme {
        if (override == 0) return this
        val second = when {
            isIos && isLight -> override.mix(0xFF5AC8FA.toInt(), 0.5f)
            isIos -> override.mix(0xFF64D2FF.toInt(), 0.5f)
            isLight -> override.mix(0xFF00A8C6.toInt(), 0.42f)
            else -> override.mix(0xFFFFFFFF.toInt(), 0.36f)
        }
        return copy(accent = override, accent2 = second)
    }

    val keyBorder: Int get() = if (isIos) 0x00000000 else if (isLight) 0x180B1020 else 0x1FFFFFFF
    val keyHighlight: Int get() = if (isLight) 0x99FFFFFF.toInt() else 0x14FFFFFF
    val shadow: Int get() = when {
        isIos && isLight -> 0x33000000
        isIos -> 0x66000000
        isLight -> 0x1F1B1F4B
        else -> 0x66000000
    }
}

object ThemeCatalog {
    val themes: List<LumenTheme> = listOf(
        LumenTheme(
            id = "ios_light",
            name = "iOS Light",
            bgTop = 0xFFD3D6DC.toInt(),
            bgBottom = 0xFFC6CAD2.toInt(),
            keyTop = 0xFFFFFFFF.toInt(),
            keyBottom = 0xFFF7F7F9.toInt(),
            keyText = 0xFF000000.toInt(),
            keyTextMuted = 0xFF6E6E73.toInt(),
            accent = 0xFF007AFF.toInt(),
            accent2 = 0xFF5AC8FA.toInt(),
            panel = 0xFFFFFFFF.toInt(),
            isLight = true,
            specialKeyTop = 0xFFB3B8C2.toInt(),
            specialKeyBottom = 0xFFA6ABB6.toInt(),
            specialKeyText = 0xFF000000.toInt(),
            isIos = true
        ),
        LumenTheme(
            id = "ios_dark",
            name = "iOS Dark",
            bgTop = 0xFF2C2C2E.toInt(),
            bgBottom = 0xFF222224.toInt(),
            keyTop = 0xFF6B6B70.toInt(),
            keyBottom = 0xFF626267.toInt(),
            keyText = 0xFFFFFFFF.toInt(),
            keyTextMuted = 0xFFAEAEB2.toInt(),
            accent = 0xFF0A84FF.toInt(),
            accent2 = 0xFF64D2FF.toInt(),
            panel = 0xFF3A3A3C.toInt(),
            isLight = false,
            specialKeyTop = 0xFF424245.toInt(),
            specialKeyBottom = 0xFF353538.toInt(),
            specialKeyText = 0xFFFFFFFF.toInt(),
            isIos = true
        ),
        LumenTheme(
            id = "aurora",
            name = "Aurora",
            bgTop = 0xFF070A18.toInt(),
            bgBottom = 0xFF101330.toInt(),
            keyTop = 0xFF1D2448.toInt(),
            keyBottom = 0xFF141A34.toInt(),
            keyText = 0xFFF4F6FF.toInt(),
            keyTextMuted = 0xFF98A2C8.toInt(),
            accent = 0xFF7C5CFF.toInt(),
            accent2 = 0xFF2EE6FF.toInt(),
            panel = 0xFF11162B.toInt(),
            isLight = false
        ),
        LumenTheme(
            id = "ember",
            name = "Ember",
            bgTop = 0xFF170A12.toInt(),
            bgBottom = 0xFF2B0E1B.toInt(),
            keyTop = 0xFF3B1D2E.toInt(),
            keyBottom = 0xFF27121F.toInt(),
            keyText = 0xFFFFF3EE.toInt(),
            keyTextMuted = 0xFFD9A9B4.toInt(),
            accent = 0xFFFF6B6B.toInt(),
            accent2 = 0xFFFFB86B.toInt(),
            panel = 0xFF22101B.toInt(),
            isLight = false
        ),
        LumenTheme(
            id = "ocean",
            name = "Ocean",
            bgTop = 0xFF04121F.toInt(),
            bgBottom = 0xFF082A3A.toInt(),
            keyTop = 0xFF103449.toInt(),
            keyBottom = 0xFF0A2434.toInt(),
            keyText = 0xFFEFFBFF.toInt(),
            keyTextMuted = 0xFF86B4C6.toInt(),
            accent = 0xFF38BDF8.toInt(),
            accent2 = 0xFF818CF8.toInt(),
            panel = 0xFF0A2231.toInt(),
            isLight = false
        ),
        LumenTheme(
            id = "matcha",
            name = "Matcha",
            bgTop = 0xFF07140F.toInt(),
            bgBottom = 0xFF0D241B.toInt(),
            keyTop = 0xFF17352A.toInt(),
            keyBottom = 0xFF0F261E.toInt(),
            keyText = 0xFFF1FFF8.toInt(),
            keyTextMuted = 0xFF8FB9A5.toInt(),
            accent = 0xFF4ADE80.toInt(),
            accent2 = 0xFFD9F99D.toInt(),
            panel = 0xFF0D2119.toInt(),
            isLight = false
        ),
        LumenTheme(
            id = "neon",
            name = "Neon",
            bgTop = 0xFF06050B.toInt(),
            bgBottom = 0xFF140820.toInt(),
            keyTop = 0xFF211433.toInt(),
            keyBottom = 0xFF150D23.toInt(),
            keyText = 0xFFFFF0FF.toInt(),
            keyTextMuted = 0xFFB79BCB.toInt(),
            accent = 0xFFFF4FD8.toInt(),
            accent2 = 0xFF7CFFCB.toInt(),
            panel = 0xFF130B1F.toInt(),
            isLight = false
        ),
        LumenTheme(
            id = "paper",
            name = "Paper",
            bgTop = 0xFFF4F1FF.toInt(),
            bgBottom = 0xFFE6F6FF.toInt(),
            keyTop = 0xFFFFFFFF.toInt(),
            keyBottom = 0xFFEEF0FF.toInt(),
            keyText = 0xFF181B2F.toInt(),
            keyTextMuted = 0xFF6F7694.toInt(),
            accent = 0xFF5B4BFF.toInt(),
            accent2 = 0xFF00B8D9.toInt(),
            panel = 0xFFFFFFFF.toInt(),
            isLight = true
        )
    )

    /** Accent overrides. Zero means "use the theme's own accent". */
    val accentPresets: List<Int> = listOf(
        0,
        0xFF7C5CFF.toInt(),
        0xFF2EE6FF.toInt(),
        0xFFFF5CA8.toInt(),
        0xFFFF7A59.toInt(),
        0xFFFFC857.toInt(),
        0xFF4ADE80.toInt(),
        0xFF38BDF8.toInt()
    )

    fun byId(id: String): LumenTheme = themes.firstOrNull { it.id == id } ?: themes.first()
}

data class LumenConfig(
    val theme: LumenTheme,
    val keyRadiusDp: Int,
    val keyHeightDp: Int,
    val keyGapDp: Int,
    val rowGapDp: Int,
    val sideMarginDp: Int,
    /** Text size multiplier (100 = 1.0x). */
    val keyTextSize: Int,
    /** Extra touch padding around each key, in dp. */
    val keyHitboxDp: Int,
    val animation: Int,
    val oneHand: Int,
    val haptics: Boolean,
    val sound: Boolean,
    /** 0 = Android system click, 1 = bundled iOS-style key click. */
    val soundStyle: Int,
    val popups: Boolean,
    val numberRow: Boolean,
    val suggestions: Boolean,
    val toolbarVisible: Boolean,
    val iosLayout: Boolean,
    val doubleSpacePeriod: Boolean,
    /** Drag across letter keys to type a whole word. */
    val swipeTyping: Boolean,
    val autoCaps: Boolean,
    val incognito: Boolean,
    val phrases: List<String>,
    /** Show touch-point and registered-key diagnostics over the keyboard. */
    val debugOverlay: Boolean = false,
    /** How long a key must be held before long-press actions fire (ms). */
    val longPressMs: Int = 300,
    // Corrections
    val autoCorrect: Boolean = true,
    val spellCheck: Boolean = true,
    val grammarCheck: Boolean = true,
    val offensiveFilter: Boolean = false,
    // Suggestions
    val wordSuggestions: Boolean = true,
    val nextWordSuggestions: Boolean = true,
    val contactSuggestions: Boolean = false,
    // Keys
    val emojiKey: Boolean = true,
    val commaKey: Boolean = true,
    val periodKey: Boolean = true,
    val languageSwitchKey: Boolean = false,
    // Appearance
    val keyFont: Int = 0,
    val emojiSize: Int = 100,
    // Shortcuts
    val autoSpaceAfterPunctuation: Boolean = false,
    val returnToLettersAfterApostrophe: Boolean = true,
    val longPressSymbols: Boolean = true,
    val flickDownSymbols: Boolean = false,
    val flickSensitivity: Int = 5,
    // Key press
    val soundVolume: Int = 80,
    val hapticStrength: Int = 60,
    val altAppIcon: Boolean = false,
    // Clipboard
    val clipHistory: Boolean = true,
    val clipExpiryMinutes: Int = 60,
    val clipSuggestions: Boolean = true,
    val clipDetectInfo: Boolean = true,
    val clipScreenshots: Boolean = true
)

class Prefs(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var themeId: String
        get() = sp.getString("theme_id", "ios_light") ?: "ios_light"
        set(value) = sp.edit().putString("theme_id", value).apply()

    /** 0 = theme default, otherwise an ARGB accent colour. */
    var accentOverride: Int
        get() = sp.getInt("accent_override", 0)
        set(value) = sp.edit().putInt("accent_override", value).apply()

    var keyRadiusDp: Int
        get() = sp.getInt("key_radius", 9).coerceIn(MIN_RADIUS, MAX_RADIUS)
        set(value) = sp.edit().putInt("key_radius", value.coerceIn(MIN_RADIUS, MAX_RADIUS)).apply()

    var keyHeightDp: Int
        get() = sp.getInt("key_height", 48).coerceIn(MIN_KEY_HEIGHT, MAX_KEY_HEIGHT)
        set(value) = sp.edit().putInt("key_height", value.coerceIn(MIN_KEY_HEIGHT, MAX_KEY_HEIGHT)).apply()

    /** Horizontal gap between keys. */
    var keyGapDp: Int
        get() = sp.getInt("key_gap", 6).coerceIn(MIN_KEY_GAP, MAX_KEY_GAP)
        set(value) = sp.edit().putInt("key_gap", value.coerceIn(MIN_KEY_GAP, MAX_KEY_GAP)).apply()

    /** Vertical gap between rows. */
    var rowGapDp: Int
        get() = sp.getInt("row_gap", 10).coerceIn(MIN_ROW_GAP, MAX_ROW_GAP)
        set(value) = sp.edit().putInt("row_gap", value.coerceIn(MIN_ROW_GAP, MAX_ROW_GAP)).apply()

    /** Left/right margin of the key grid. */
    var sideMarginDp: Int
        get() = sp.getInt("side_margin", 3).coerceIn(MIN_SIDE_MARGIN, MAX_SIDE_MARGIN)
        set(value) = sp.edit().putInt("side_margin", value.coerceIn(MIN_SIDE_MARGIN, MAX_SIDE_MARGIN)).apply()

    /** Key label text size, 100 = 1.0x. */
    var keyTextSize: Int
        get() = sp.getInt("key_text_size", 100).coerceIn(MIN_TEXT_SIZE, MAX_TEXT_SIZE)
        set(value) = sp.edit().putInt("key_text_size", value.coerceIn(MIN_TEXT_SIZE, MAX_TEXT_SIZE)).apply()

    /** Extra invisible touch padding around each key. */
    var keyHitboxDp: Int
        get() = sp.getInt("key_hitbox", 0).coerceIn(MIN_HITBOX, MAX_HITBOX)
        set(value) = sp.edit().putInt("key_hitbox", value.coerceIn(MIN_HITBOX, MAX_HITBOX)).apply()

    /** 0 = off, 1 = subtle, 2 = fluid, 3 = wild. */
    var animation: Int
        get() = sp.getInt("animation", 2).coerceIn(0, 3)
        set(value) = sp.edit().putInt("animation", value.coerceIn(0, 3)).apply()

    /** 0 = center, 1 = left, 2 = right. */
    var oneHand: Int
        get() = sp.getInt("one_hand", 0).coerceIn(0, 2)
        set(value) = sp.edit().putInt("one_hand", value.coerceIn(0, 2)).apply()

    var haptics: Boolean
        get() = sp.getBoolean("haptics", true)
        set(value) = sp.edit().putBoolean("haptics", value).apply()

    var sound: Boolean
        get() = sp.getBoolean("sound", true)
        set(value) = sp.edit().putBoolean("sound", value).apply()

    /** 0 = system click, 1 = iOS key click. */
    var soundStyle: Int
        get() = sp.getInt("sound_style", 1).coerceIn(0, 1)
        set(value) = sp.edit().putInt("sound_style", value.coerceIn(0, 1)).apply()

    var popups: Boolean
        get() = sp.getBoolean("popups", true)
        set(value) = sp.edit().putBoolean("popups", value).apply()

    var numberRow: Boolean
        get() = sp.getBoolean("number_row", false)
        set(value) = sp.edit().putBoolean("number_row", value).apply()

    var suggestions: Boolean
        get() = sp.getBoolean("suggestions", true)
        set(value) = sp.edit().putBoolean("suggestions", value).apply()

    /** Legacy Lumen toolbar above the keys. Off by default: iOS layout puts panels behind the emoji key. */
    var toolbarVisible: Boolean
        get() = sp.getBoolean("toolbar_visible", false)
        set(value) = sp.edit().putBoolean("toolbar_visible", value).apply()

    /** iOS key arrangement: emoji key in the bottom row, no top bar, tighter spacing. */
    var iosLayout: Boolean
        get() = sp.getBoolean("ios_layout", true)
        set(value) = sp.edit().putBoolean("ios_layout", value).apply()

    var doubleSpacePeriod: Boolean
        get() = sp.getBoolean("double_space_period", true)
        set(value) = sp.edit().putBoolean("double_space_period", value).apply()

    var swipeTyping: Boolean
        get() = sp.getBoolean("swipe_typing", true)
        set(value) = sp.edit().putBoolean("swipe_typing", value).apply()

    var autoCaps: Boolean
        get() = sp.getBoolean("auto_caps", true)
        set(value) = sp.edit().putBoolean("auto_caps", value).apply()

    var incognito: Boolean
        get() = sp.getBoolean("incognito", false)
        set(value) = sp.edit().putBoolean("incognito", value).apply()

    var debugOverlay: Boolean
        get() = sp.getBoolean("debug_overlay", false)
        set(value) = sp.edit().putBoolean("debug_overlay", value).apply()

    /** Long-press delay in milliseconds (default 300 ms). */
    var longPressMs: Int
        get() = sp.getInt("long_press_ms", DEFAULT_LONG_PRESS_MS).coerceIn(MIN_LONG_PRESS_MS, MAX_LONG_PRESS_MS)
        set(value) = sp.edit().putInt("long_press_ms", value.coerceIn(MIN_LONG_PRESS_MS, MAX_LONG_PRESS_MS)).apply()

    var autoCorrect: Boolean
        get() = sp.getBoolean("auto_correct", true)
        set(value) = sp.edit().putBoolean("auto_correct", value).apply()

    var spellCheck: Boolean
        get() = sp.getBoolean("spell_check", true)
        set(value) = sp.edit().putBoolean("spell_check", value).apply()

    var grammarCheck: Boolean
        get() = sp.getBoolean("grammar_check", true)
        set(value) = sp.edit().putBoolean("grammar_check", value).apply()

    var offensiveFilter: Boolean
        get() = sp.getBoolean("offensive_filter", false)
        set(value) = sp.edit().putBoolean("offensive_filter", value).apply()

    var wordSuggestions: Boolean
        get() = sp.getBoolean("word_suggestions", true)
        set(value) = sp.edit().putBoolean("word_suggestions", value).apply()

    var nextWordSuggestions: Boolean
        get() = sp.getBoolean("next_word_suggestions", true)
        set(value) = sp.edit().putBoolean("next_word_suggestions", value).apply()

    var contactSuggestions: Boolean
        get() = sp.getBoolean("contact_suggestions", false)
        set(value) = sp.edit().putBoolean("contact_suggestions", value).apply()

    var emojiKey: Boolean
        get() = sp.getBoolean("emoji_key", true)
        set(value) = sp.edit().putBoolean("emoji_key", value).apply()

    var commaKey: Boolean
        get() = sp.getBoolean("comma_key", true)
        set(value) = sp.edit().putBoolean("comma_key", value).apply()

    var periodKey: Boolean
        get() = sp.getBoolean("period_key", true)
        set(value) = sp.edit().putBoolean("period_key", value).apply()

    var languageSwitchKey: Boolean
        get() = sp.getBoolean("language_switch_key", false)
        set(value) = sp.edit().putBoolean("language_switch_key", value).apply()

    /** 0 = system, 1 = rounded, 2 = serif, 3 = monospace. */
    var keyFont: Int
        get() = sp.getInt("key_font", 0).coerceIn(0, 3)
        set(value) = sp.edit().putInt("key_font", value.coerceIn(0, 3)).apply()

    /** Emoji glyph size, 100 = 1.0x. */
    var emojiSize: Int
        get() = sp.getInt("emoji_size", DEFAULT_EMOJI_SIZE).coerceIn(MIN_EMOJI_SIZE, MAX_EMOJI_SIZE)
        set(value) = sp.edit().putInt("emoji_size", value.coerceIn(MIN_EMOJI_SIZE, MAX_EMOJI_SIZE)).apply()

    var autoSpaceAfterPunctuation: Boolean
        get() = sp.getBoolean("auto_space_punct", false)
        set(value) = sp.edit().putBoolean("auto_space_punct", value).apply()

    var returnToLettersAfterApostrophe: Boolean
        get() = sp.getBoolean("apostrophe_letters", true)
        set(value) = sp.edit().putBoolean("apostrophe_letters", value).apply()

    var longPressSymbols: Boolean
        get() = sp.getBoolean("long_press_symbols", true)
        set(value) = sp.edit().putBoolean("long_press_symbols", value).apply()

    var flickDownSymbols: Boolean
        get() = sp.getBoolean("flick_down_symbols", false)
        set(value) = sp.edit().putBoolean("flick_down_symbols", value).apply()

    var flickSensitivity: Int
        get() = sp.getInt("flick_sensitivity", DEFAULT_FLICK).coerceIn(MIN_FLICK, MAX_FLICK)
        set(value) = sp.edit().putInt("flick_sensitivity", value.coerceIn(MIN_FLICK, MAX_FLICK)).apply()

    /** Sound volume, 0..100. */
    var soundVolume: Int
        get() = sp.getInt("sound_volume", DEFAULT_VOLUME).coerceIn(MIN_VOLUME, MAX_VOLUME)
        set(value) = sp.edit().putInt("sound_volume", value.coerceIn(MIN_VOLUME, MAX_VOLUME)).apply()

    /** Vibration strength, 0..100. */
    var hapticStrength: Int
        get() = sp.getInt("haptic_strength", DEFAULT_VIBRATION).coerceIn(MIN_VIBRATION, MAX_VIBRATION)
        set(value) = sp.edit().putInt("haptic_strength", value.coerceIn(MIN_VIBRATION, MAX_VIBRATION)).apply()

    var altAppIcon: Boolean
        get() = sp.getBoolean("alt_app_icon", false)
        set(value) = sp.edit().putBoolean("alt_app_icon", value).apply()

    var clipHistory: Boolean
        get() = sp.getBoolean("clip_history", true)
        set(value) = sp.edit().putBoolean("clip_history", value).apply()

    /** Clipboard history expiry in minutes (default 60). Pinned clips never expire. */
    var clipExpiryMinutes: Int
        get() = sp.getInt("clip_expiry_min", DEFAULT_CLIP_EXPIRY).coerceIn(MIN_CLIP_EXPIRY, MAX_CLIP_EXPIRY)
        set(value) = sp.edit().putInt("clip_expiry_min", value.coerceIn(MIN_CLIP_EXPIRY, MAX_CLIP_EXPIRY)).apply()

    var clipSuggestions: Boolean
        get() = sp.getBoolean("clip_suggestions", true)
        set(value) = sp.edit().putBoolean("clip_suggestions", value).apply()

    var clipDetectInfo: Boolean
        get() = sp.getBoolean("clip_detect_info", true)
        set(value) = sp.edit().putBoolean("clip_detect_info", value).apply()

    var clipScreenshots: Boolean
        get() = sp.getBoolean("clip_screenshots", true)
        set(value) = sp.edit().putBoolean("clip_screenshots", value).apply()

    var phrases: List<String>
        get() = (sp.getString("phrases", null) ?: DEFAULT_PHRASES.joinToString("\n"))
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(MAX_PHRASES)
        set(value) {
            val clean = value.map { it.replace("\n", " ").trim() }.filter { it.isNotEmpty() }.take(MAX_PHRASES)
            sp.edit().putString("phrases", clean.joinToString("\n")).apply()
        }

    fun userWords(): List<String> {
        val raw = sp.getString("user_words", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split("\n").filter { it.isNotBlank() }.reversed()
    }

    fun addUserWord(word: String) {
        val clean = word.lowercase().filter { it.isLetter() || it == '\'' }
        if (clean.length < 3) return
        val words = (sp.getString("user_words", "") ?: "")
            .split("\n")
            .filter { it.isNotBlank() }
            .toMutableList()
        words.remove(clean)
        words.add(clean)
        while (words.size > 80) words.removeAt(0)
        sp.edit().putString("user_words", words.joinToString("\n")).apply()
    }

    fun config(): LumenConfig {
        val base = ThemeCatalog.byId(themeId)
        return LumenConfig(
            theme = base.withAccent(accentOverride),
            keyRadiusDp = keyRadiusDp,
            keyHeightDp = keyHeightDp,
            keyGapDp = keyGapDp,
            rowGapDp = rowGapDp,
            sideMarginDp = sideMarginDp,
            keyTextSize = keyTextSize,
            keyHitboxDp = keyHitboxDp,
            animation = animation,
            oneHand = oneHand,
            haptics = haptics,
            sound = sound,
            soundStyle = soundStyle,
            popups = popups,
            numberRow = numberRow,
            suggestions = suggestions,
            toolbarVisible = toolbarVisible,
            iosLayout = iosLayout,
            doubleSpacePeriod = doubleSpacePeriod,
            swipeTyping = swipeTyping,
            autoCaps = autoCaps,
            incognito = incognito,
            phrases = phrases,
            debugOverlay = debugOverlay,
            longPressMs = longPressMs,
            autoCorrect = autoCorrect,
            spellCheck = spellCheck,
            grammarCheck = grammarCheck,
            offensiveFilter = offensiveFilter,
            wordSuggestions = wordSuggestions,
            nextWordSuggestions = nextWordSuggestions,
            contactSuggestions = contactSuggestions,
            emojiKey = emojiKey,
            commaKey = commaKey,
            periodKey = periodKey,
            languageSwitchKey = languageSwitchKey,
            keyFont = keyFont,
            emojiSize = emojiSize,
            autoSpaceAfterPunctuation = autoSpaceAfterPunctuation,
            returnToLettersAfterApostrophe = returnToLettersAfterApostrophe,
            longPressSymbols = longPressSymbols,
            flickDownSymbols = flickDownSymbols,
            flickSensitivity = flickSensitivity,
            soundVolume = soundVolume,
            hapticStrength = hapticStrength,
            altAppIcon = altAppIcon,
            clipHistory = clipHistory,
            clipExpiryMinutes = clipExpiryMinutes,
            clipSuggestions = clipSuggestions,
            clipDetectInfo = clipDetectInfo,
            clipScreenshots = clipScreenshots
        )
    }

    /** Remember the last app profile seen, so the keyboard can show it even before focus settles. */
    var lastAppProfile: String
        get() = sp.getString("last_app_profile", "GENERAL") ?: "GENERAL"
        set(value) = sp.edit().putString("last_app_profile", value).apply()

    fun reset() {
        sp.edit().clear().apply()
    }

    companion object {
        const val FILE = "lumen_prefs"
        const val MIN_RADIUS = 6
        const val MAX_RADIUS = 26
        const val MIN_KEY_HEIGHT = 40
        const val MAX_KEY_HEIGHT = 64
        const val MIN_KEY_GAP = 0
        const val MAX_KEY_GAP = 14
        const val MIN_ROW_GAP = 2
        const val MAX_ROW_GAP = 18
        const val MIN_SIDE_MARGIN = 0
        const val MAX_SIDE_MARGIN = 24
        const val MIN_TEXT_SIZE = 70
        const val MAX_TEXT_SIZE = 140
        const val MIN_HITBOX = 0
        const val MAX_HITBOX = 16
        const val MAX_PHRASES = 8
        const val DEFAULT_LONG_PRESS_MS = 300
        const val MIN_LONG_PRESS_MS = 200
        const val MAX_LONG_PRESS_MS = 700
        const val DEFAULT_RADIUS = 9
        const val DEFAULT_KEY_HEIGHT = 48
        const val DEFAULT_KEY_GAP = 6
        const val DEFAULT_ROW_GAP = 10
        const val DEFAULT_SIDE_MARGIN = 3
        const val DEFAULT_TEXT_SIZE = 100
        const val DEFAULT_HITBOX = 0
        const val MIN_EMOJI_SIZE = 80
        const val MAX_EMOJI_SIZE = 140
        const val DEFAULT_EMOJI_SIZE = 100
        const val MIN_VIBRATION = 10
        const val MAX_VIBRATION = 100
        const val DEFAULT_VIBRATION = 60
        const val MIN_VOLUME = 10
        const val MAX_VOLUME = 100
        const val DEFAULT_VOLUME = 80
        const val MIN_FLICK = 1
        const val MAX_FLICK = 10
        const val DEFAULT_FLICK = 5
        const val MIN_CLIP_EXPIRY = 5
        const val MAX_CLIP_EXPIRY = 1440
        const val DEFAULT_CLIP_EXPIRY = 60
        val DEFAULT_PHRASES = listOf(
            "On my way! 🚗",
            "Sounds good 👍",
            "Running 5 minutes late",
            "Thank you so much!",
            "Can we reschedule?",
            "Love it ✨"
        )
    }
}
