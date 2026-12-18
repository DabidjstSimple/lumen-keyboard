package com.lumen.keyboard

import android.view.inputmethod.EditorInfo

enum class KeyType {
    CHAR,
    SHIFT,
    BACKSPACE,
    MODE_NUM,
    MODE_ABC,
    EMOJI,
    SPACE,
    ENTER,
    SPACER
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

    /** Top punctuation row used in landscape / when enabled. */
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

    private val letterRow4: KeyRow = KeyRow(
        listOf(
            Key("mode_num", "?123", KeyType.MODE_NUM, weight = 1.45f),
            char("comma", ",", ",", 0.95f),
            Key("space", "space", KeyType.SPACE, weight = 5.1f),
            char("period", ".", ".", 0.95f),
            Key("enter", "ENTER", KeyType.ENTER, weight = 1.55f)
        )
    )

    /** iPhone arrangement: ?123, emoji, comma, space, period, return. */
    private val iosLetterRow4: KeyRow = KeyRow(
        listOf(
            Key("mode_num", "?123", KeyType.MODE_NUM, weight = 1.25f),
            Key("emoji", "emoji", KeyType.EMOJI, weight = 0.95f),
            char("comma", ",", ",", 0.85f),
            Key("space", "space", KeyType.SPACE, weight = 3.6f),
            char("period", ".", ".", 0.85f),
            Key("enter", "ENTER", KeyType.ENTER, weight = 1.65f)
        )
    )

    private val symbolRow1: KeyRow = KeyRow(
        "1234567890".map { d -> char("sym_$d", d.toString(), d.toString()) }
    )

    private val symbolRow2: KeyRow = KeyRow(
        listOf("@", "#", "$", "%", "&", "-", "+", "(", ")", "/").mapIndexed { i, s ->
            char("sym2_$i", s, s)
        }
    )

    private val symbolRow3: KeyRow = KeyRow(
        listOf("[", "]", "{", "}", "=", "*", "\"", "'", ":", ";").mapIndexed { i, s ->
            char("sym3_$i", s, s)
        }
    )

    private val symbolExtraRow: KeyRow = KeyRow(
        listOf("_", "<", ">", "~", "\\", "|", "^", "`", "€", "£").mapIndexed { i, s ->
            char("sym4_$i", s, s)
        }
    )

    private val symbolMoreRow: KeyRow = KeyRow(
        listOf("±", "§", "©", "®", "™", "°", "•", "·", "«", "»").mapIndexed { i, s ->
            char("sym5_$i", s, s)
        }
    )

    private val symbolRow4: KeyRow = KeyRow(
        listOf(
            Key("mode_abc", "ABC", KeyType.MODE_ABC, weight = 1.5f),
            char("comma", ",", ",", 0.9f),
            char("question", "?", "?", 0.9f),
            Key("space", "space", KeyType.SPACE, weight = 2.7f),
            char("exclaim", "!", "!", 0.9f),
            char("period", ".", ".", 0.9f),
            Key("backspace", "backspace", KeyType.BACKSPACE, weight = 1.6f)
        )
    )

    /** iPhone symbol layer: ABC, emoji, space, ., backspace. */
    private val iosSymbolRow4: KeyRow = KeyRow(
        listOf(
            Key("mode_abc", "ABC", KeyType.MODE_ABC, weight = 1.2f),
            char("question", "?", "?", 0.8f),
            Key("emoji", "emoji", KeyType.EMOJI, weight = 0.85f),
            Key("space", "space", KeyType.SPACE, weight = 2.85f),
            char("exclaim", "!", "!", 0.8f),
            char("period", ".", ".", 0.85f),
            Key("backspace", "backspace", KeyType.BACKSPACE, weight = 1.35f)
        )
    )

    /**
     * Build the visible rows.
     * @param landscape adds the extra iPad-style punctuation row above the letters.
     */
    fun rows(symbols: Boolean, numberRowEnabled: Boolean, iosLayout: Boolean = true, landscape: Boolean = false): List<KeyRow> {
        if (symbols) {
            return buildList {
                add(symbolRow1)
                add(symbolRow2)
                add(symbolRow3)
                if (numberRowEnabled) {
                    add(symbolExtraRow)
                    add(symbolMoreRow)
                }
                add(if (iosLayout) iosSymbolRow4 else symbolRow4)
            }
        }
        return buildList {
            if (numberRowEnabled) add(numberRow)
            if (iosLayout && landscape) add(iosPunctuationRow)
            add(letterRow1)
            add(letterRow2)
            add(letterRow3)
            add(if (iosLayout) iosLetterRow4 else letterRow4)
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
