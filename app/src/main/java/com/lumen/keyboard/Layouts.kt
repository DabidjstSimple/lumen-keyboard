package com.lumen.keyboard

import android.view.inputmethod.EditorInfo

enum class KeyType {
    CHAR,
    SHIFT,
    BACKSPACE,
    MODE_NUM,
    MODE_ABC,
    MODE_SYMPAGE,
    EMOJI,
    SPACE,
    ENTER,
    SPACER,
    /** Globe key: switches to the next keyboard installed on the phone. */
    LANGUAGE
}

data class Key(
    val id: String,
    val label: String,
    val type: KeyType = KeyType.CHAR,
    val output: String = label,
    val weight: Float = 1f
)

data class KeyRow(val keys: List<Key>)

object Layouts {

    private fun char(id: String, label: String, output: String = label, weight: Float = 1f) =
        Key(id = id, label = label, type = KeyType.CHAR, output = output, weight = weight)

    private val numberRow: KeyRow = KeyRow(
        "1234567890".map { d -> char("num_$d", d.toString(), d.toString()) }
    )

    /** Top punctuation row used in landscape. */
    private val iosPunctuationRow: KeyRow = KeyRow(
        listOf(
            char("punc_apostrophe", "'", "'", 1f),
            char("punc_comma", ",", ",", 1f),
            char("punc_period", ".", ".", 1f),
            char("punc_question", "?", "?", 1f),
            char("punc_exclaim", "!", "!", 1f),
            char("punc_colon", ":", ":", 1f),
            char("punc_semicolon", ";", ";", 1f),
            char("punc_quote", "\"", "\"", 1f),
            char("punc_dash", "-", "-", 1f),
            char("punc_slash", "/", "/", 1f)
        )
    )

    private val letterRow1: KeyRow = KeyRow(
        "QWERTYUIOP".map { c ->
            val upper = c.toString()
            val lower = upper.lowercase()
            char("q_$lower", upper, lower)
        }
    )

    private val letterRow2: KeyRow = KeyRow(
        listOf(Key("sp_a", "", KeyType.SPACER, weight = 0.5f)) +
            "ASDFGHJKL".map { c ->
                val upper = c.toString()
                val lower = upper.lowercase()
                char("q_$lower", upper, lower)
            } +
            Key("sp_b", "", KeyType.SPACER, weight = 0.5f)
    )

    private val letterRow3: KeyRow = KeyRow(
        listOf(
            Key("shift", "shift", KeyType.SHIFT, weight = 1.5f)
        ) +
            "ZXCVBNM".map { c ->
                val upper = c.toString()
                val lower = upper.lowercase()
                char("q_$lower", upper, lower)
            } +
            Key("backspace", "backspace", KeyType.BACKSPACE, weight = 1.5f)
    )

    /**
     * Portrait bottom row: ?123, [emoji], [globe], [comma], space, [period], return.
     * Weights always sum to exactly 10 so this row shares the same 10-column grid as every
     * other row; the spacebar absorbs whatever width the optional keys leave free.
     * With every option on (iOS), the layout is identical to the classic Lumen bottom row.
     */
    private fun bottomRow(
        ios: Boolean,
        emojiKey: Boolean,
        commaKey: Boolean,
        periodKey: Boolean,
        languageKey: Boolean
    ): KeyRow {
        val keys = ArrayList<Key>()
        if (ios) {
            keys.add(Key("mode_num", "?123", KeyType.MODE_NUM, weight = 1.35f))
            if (emojiKey) keys.add(Key("emoji", "emoji", KeyType.EMOJI, weight = 1.05f))
            if (languageKey) keys.add(Key("lang", "lang", KeyType.LANGUAGE, weight = 1.0f))
            if (commaKey) keys.add(char("comma", ",", ",", 0.95f))
            if (periodKey) keys.add(char("period", ".", ".", 0.95f))
            keys.add(Key("enter", "ENTER", KeyType.ENTER, weight = 1.75f))
        } else {
            keys.add(Key("mode_num", "?123", KeyType.MODE_NUM, weight = 1.45f))
            if (emojiKey) keys.add(Key("emoji", "emoji", KeyType.EMOJI, weight = 0.95f))
            if (languageKey) keys.add(Key("lang", "lang", KeyType.LANGUAGE, weight = 0.95f))
            if (commaKey) keys.add(char("comma", ",", ",", 0.95f))
            if (periodKey) keys.add(char("period", ".", ".", 0.95f))
            keys.add(Key("enter", "ENTER", KeyType.ENTER, weight = 1.55f))
        }
        val others = keys.sumOf { it.weight.toDouble() }.toFloat()
        val spaceWeight = (10f - others).coerceAtLeast(2.5f)
        val enterIndex = keys.indexOfLast { it.id == "enter" }
        keys.add(enterIndex, Key("space", "space", KeyType.SPACE, weight = spaceWeight))
        return KeyRow(keys)
    }

    // ---------------------------------------------------------------------------------------------
    // Symbol pages. Every page has the SAME number of rows as the letter keyboard, so switching
    // layers never leaves a floating gap above the navigation bar.
    // ---------------------------------------------------------------------------------------------

    private fun row(id: String, chars: String): KeyRow = KeyRow(
        chars.mapIndexed { i, c -> char("${id}_$i", c.toString(), c.toString()) }
    )

    private val symNumbers = row("symn", "1234567890")
    private val symBasic1 = row("symb1", "@#$%&-+()/")
    private val symBrackets = row("symbr", "[]{}=")
    private val symPunc = row("symp", ",.?!\"':;")
    private val symPuncExtra = row("sympx", "—…¿¡°·•™©®")
    private val symMore1 = row("symm1", "^`€£¥¢§±×÷")
    private val symMore2 = row("symm2", "≠≈≤≥∞√•·«»")
    private val symMore3 = row("symm3", "¼½¾←→↑↓★☆♥♦")

    /** Page 0 grid rows, most useful first. */
    private val symbolPage0Rows = listOf(symNumbers, symBasic1, symBrackets, symPunc, symPuncExtra)
    /** Page 1 grid rows, most useful first. Numbers repeated so digits stay reachable. */
    private val symbolPage1Rows = listOf(symNumbers, symMore1, symMore2, symMore3, symPunc)

    private val symbolBottom0: KeyRow = KeyRow(
        listOf(
            Key("mode_abc", "ABC", KeyType.MODE_ABC, weight = 1.20f),
            char("qmark", "?", "?", 0.80f),
            Key("sym_page", "#+=", KeyType.MODE_SYMPAGE, weight = 1.25f),
            Key("space", "space", KeyType.SPACE, weight = 2.95f),
            char("bang", "!", "!", 0.80f),
            char("comma", ",", ",", 0.80f),
            char("period", ".", ".", 0.80f),
            Key("backspace", "backspace", KeyType.BACKSPACE, weight = 1.40f)
        )
    )

    private val symbolBottom1: KeyRow = KeyRow(
        listOf(
            Key("mode_abc", "ABC", KeyType.MODE_ABC, weight = 1.20f),
            char("qmark", "?", "?", 0.80f),
            Key("sym_page", "?123", KeyType.MODE_SYMPAGE, weight = 1.25f),
            Key("space", "space", KeyType.SPACE, weight = 2.95f),
            char("bang", "!", "!", 0.80f),
            char("comma", ",", ",", 0.80f),
            char("period", ".", ".", 0.80f),
            Key("backspace", "backspace", KeyType.BACKSPACE, weight = 1.40f)
        )
    )

    /**
     * Build the visible rows.
     *
     * Letter and symbol layers always contain the same number of rows for a given configuration,
     * which keeps the keyboard packed against the bottom bar in every mode. The number-row toggle
     * and landscape punctuation row each add exactly one row to every layer.
     *
     * @param symbolPage 0 = numbers / common symbols, 1 = the "second slide" of extra symbols.
     * @param emojiKey show the emoji key in the bottom row.
     * @param commaKey / @param periodKey show the comma / period shortcut keys.
     * @param languageKey show the globe (keyboard switcher) key.
     */
    fun rows(
        symbols: Boolean,
        numberRowEnabled: Boolean,
        iosLayout: Boolean = true,
        landscape: Boolean = false,
        symbolPage: Int = 0,
        emojiKey: Boolean = true,
        commaKey: Boolean = true,
        periodKey: Boolean = true,
        languageKey: Boolean = false
    ): List<KeyRow> {
        val gridRows = (if (numberRowEnabled) 4 else 3) + (if (iosLayout && landscape) 1 else 0)
        if (symbols) {
            val pool = if (symbolPage == 1) symbolPage1Rows else symbolPage0Rows
            return buildList {
                addAll(pool.take(gridRows.coerceAtMost(pool.size)))
                add(if (symbolPage == 1) symbolBottom1 else symbolBottom0)
            }
        }
        return buildList {
            if (numberRowEnabled) add(numberRow)
            if (iosLayout && landscape) add(iosPunctuationRow)
            add(letterRow1)
            add(letterRow2)
            add(letterRow3)
            add(bottomRow(iosLayout, emojiKey, commaKey, periodKey, languageKey))
        }
    }

    fun enterLabel(editorInfo: EditorInfo?): String {
        if (editorInfo == null) return "ENTER"
        val options = editorInfo.imeOptions
        val action = options and EditorInfo.IME_MASK_ACTION
        val noAction = (options and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val multiline = (editorInfo.inputType and EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        if (noAction || multiline) return "ENTER"
        return when (action) {
            EditorInfo.IME_ACTION_GO -> "GO"
            EditorInfo.IME_ACTION_SEARCH -> "SEARCH"
            EditorInfo.IME_ACTION_SEND -> "SEND"
            EditorInfo.IME_ACTION_NEXT -> "NEXT"
            EditorInfo.IME_ACTION_DONE -> "DONE"
            EditorInfo.IME_ACTION_PREVIOUS -> "PREVIOUS"
            else -> "ENTER"
        }
    }

    /** Backwards-compatible alias: the first 40 emoji used by legacy code paths. */
    val emojis: List<String> = EmojiData.categories[1].emojis.take(40)
}
