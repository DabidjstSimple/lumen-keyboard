package com.lumen.keyboard

/**
 * Alternate numbers/symbols for letter keys: long-press fans and downward flicks.
 * Pure Kotlin so the mapping and flick threshold can be unit tested.
 */
object KeyAlternates {

    /** q-p -> 1-0 (number row), other letters -> common symbols. */
    private val MAP: Map<Char, Char> = mapOf(
        'q' to '1', 'w' to '2', 'e' to '3', 'r' to '4', 't' to '5',
        'y' to '6', 'u' to '7', 'i' to '8', 'o' to '9', 'p' to '0',
        'a' to '@', 's' to '#', 'd' to '$', 'f' to '%', 'g' to '&',
        'h' to '*', 'j' to '(', 'k' to ')', 'l' to '-',
        'z' to '\'', 'x' to '"', 'c' to ':', 'v' to ';', 'b' to '!',
        'n' to '?', 'm' to '/'
    )

    fun alternateFor(letter: Char): Char? = MAP[letter.lowercaseChar()]

    /**
     * Variants shown in the long-press fan: the base letter first, then the number/symbol
     * alternate when [includeSymbols] is on, then any accented variants. Returns null when
     * the key has no alternatives at all.
     */
    fun variantsFor(letter: Char, includeSymbols: Boolean): String? {
        val base = letter.lowercaseChar()
        val accents = Accents.variantsFor(base)
        val alt = if (includeSymbols) alternateFor(base) else null
        if (accents == null && alt == null) return null
        val sb = StringBuilder()
        sb.append(base)
        if (alt != null && alt != base) sb.append(alt)
        if (accents != null) {
            for (i in 1 until accents.length) {
                if (sb.length >= 10) break
                val c = accents[i]
                if (sb.indexOf(c.toString()) < 0) sb.append(c)
            }
        }
        return if (sb.length > 1) sb.toString() else null
    }

    /**
     * Downward distance (dp) a finger must travel before it counts as a flick. Higher
     * sensitivity means a shorter flick is enough. Range 1..10 -> 22.4dp .. 8dp.
     */
    fun flickThresholdDp(sensitivity: Int): Float = 24f - sensitivity.coerceIn(1, 10) * 1.6f
}
