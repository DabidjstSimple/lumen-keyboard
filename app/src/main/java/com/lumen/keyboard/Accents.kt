package com.lumen.keyboard

/** Accented variants shown when a letter key is long-pressed, iOS-style.
 *  The base letter is always index 0; the rest fan out to the right. */
object Accents {

    private val MAP: Map<Char, String> = mapOf(
        'a' to "aàáâäãåāăą",
        'c' to "cçćčĉ",
        'd' to "dďđ",
        'e' to "eèéêëēėęě",
        'g' to "gğĝġģ",
        'i' to "iìíîïīĭį",
        'l' to "lĺļľł",
        'n' to "nñńňņ",
        'o' to "oòóôöõøōŏő",
        'r' to "rŕřŗ",
        's' to "sśšşŝ",
        't' to "tťţț",
        'u' to "uùúûüũūŭůűų",
        'y' to "yýÿŷ",
        'z' to "zźżž",
        'A' to "AÀÁÂÄÃÅĀĂĄ",
        'C' to "CÇĆČĈ",
        'E' to "EÈÉÊËĒĖĘĚ",
        'I' to "IÌÍÎÏĪĬĮ",
        'N' to "NÑŃŇŅ",
        'O' to "OÒÓÔÖÕØŌŎŐ",
        'S' to "SŚŠŞŜ",
        'U' to "UÙÚÛÜŨŪŬŮŰŲ",
        'Y' to "YÝŸŶ"
    )

    /** Returns the variant string for a single letter, or null when there are none. */
    fun variantsFor(letter: Char): String? = MAP[letter]

    fun hasVariants(letter: Char): Boolean = MAP.containsKey(letter)
}
