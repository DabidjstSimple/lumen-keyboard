package com.lumen.keyboard

import java.util.Locale

/**
 * On-device typing corrections: auto-correction, spell suggestions, simple grammar fixes
 * and an optional offensive-word filter. Pure Kotlin so it can be unit tested on the JVM.
 */
object Corrections {

    private val OFFENSIVE: Set<String> = setOf(
        "fuck", "fucks", "fucked", "fucker", "fucking", "motherfucker",
        "shit", "shits", "shitty", "bullshit",
        "bitch", "bitches", "bitchy", "asshole", "assholes",
        "bastard", "bastards", "dick", "dicks", "cunt", "cunts",
        "slut", "sluts", "whore", "whores", "piss", "prick", "twat", "wanker"
    )

    private val I_WORDS = setOf("i", "i'm", "i've", "i'll", "i'd")

    private val DUPLICATE = Regex("(?:^|[^A-Za-z'])([A-Za-z']{2,})\\s+\\1$", RegexOption.IGNORE_CASE)

    /** Characters after which a letter should normally be separated by a space. */
    const val BOUNDARY_PUNCTUATION = ".!?,;:"

    fun containsOffensive(text: String): Boolean {
        if (text.isEmpty()) return false
        val words = text.split(Regex("[^A-Za-z]+"))
        return words.any { it.lowercase(Locale.US) in OFFENSIVE }
    }

    /** Keeps the first letter and replaces the rest with asterisks: "shit" -> "s***". */
    fun maskOffensive(text: String): String {
        if (!containsOffensive(text)) return text
        return Regex("[A-Za-z]+").replace(text) { m ->
            val word = m.value
            if (word.lowercase(Locale.US) in OFFENSIVE) {
                word.substring(0, 1) + "*".repeat((word.length - 1).coerceAtLeast(1))
            } else {
                word
            }
        }
    }

    /** "i" -> "I", "i'm" -> "I'm". Returns null when the word is already fine. */
    fun capitalizeStandaloneI(word: String): String? {
        val lower = word.lowercase(Locale.US)
        if (lower !in I_WORDS) return null
        if (word.firstOrNull()?.isUpperCase() == true) return null
        return word.replaceFirstChar { it.uppercase(Locale.US) }
    }

    /** Copies the capitalisation style of [typed] onto [word]. */
    fun matchCase(typed: String, word: String): String {
        if (typed.isEmpty() || word.isEmpty()) return word
        if (typed.length >= 2 && typed == typed.uppercase(Locale.US)) return word.uppercase(Locale.US)
        return if (typed.first().isUpperCase()) {
            word.substring(0, 1).uppercase(Locale.US) + word.substring(1)
        } else {
            word
        }
    }

    /**
     * Number of characters to delete at the cursor when the same word was typed twice in a
     * row ("the the|" -> delete "the"), or 0 when there is no duplicate.
     */
    fun duplicateWordBefore(before: String): Int {
        val trimmed = before.trimEnd()
        val match = DUPLICATE.find(trimmed) ?: return 0
        val word = match.groupValues[1]
        return word.length
    }

    /**
     * Best confident auto-correction for a finished word, or null when the word is already
     * known or no close fix exists. Only single-edit fixes of 3+ letter words are accepted so
     * unusual names are left alone.
     */
    fun correctWord(word: String, userWords: List<String>): String? {
        if (word.length < 3) return null
        if (SuggestionEngine.isKnownWord(word, userWords)) return null
        return SuggestionEngine.correctCandidates(word, userWords, maxDistance = 1, limit = 1).firstOrNull()
    }

    /** Spelling suggestions for a misspelled word, best first. */
    fun suggestCorrections(word: String, userWords: List<String>, limit: Int = 3): List<String> {
        if (word.length < 2) return emptyList()
        if (SuggestionEngine.isKnownWord(word, userWords)) return emptyList()
        // Still typing a real word ("hel" -> "hello"): don't flag it as misspelled.
        if (SuggestionEngine.hasPrefixMatch(word, userWords)) return emptyList()
        return SuggestionEngine.correctCandidates(word, userWords, maxDistance = 2, limit = limit)
    }

    /** Symbol typed instead of a space when the user types punctuation right after a word. */
    fun shouldRemoveSpaceBeforePunctuation(before: String, output: String): Boolean {
        if (output.length != 1) return false
        if (output[0] !in ",.!?;:") return false
        return before.endsWith(" ")
    }

    /** True when a space should be inserted before [output] because the text ends in punctuation. */
    fun needsSpaceAfterPunctuation(before: String, output: String): Boolean {
        if (output.isEmpty()) return false
        val first = output[0]
        if (!first.isLetter()) return false
        if (before.isEmpty()) return false
        val last = before.last()
        if (last !in BOUNDARY_PUNCTUATION) return false
        val prev = if (before.length >= 2) before[before.length - 2] else null
        // Never split decimals, times or comma-grouped numbers ("3.14", "1,000").
        if (prev != null && prev.isDigit() && last in ".,:") return false
        // "e.g." and "i.e." style abbreviations: a single letter before the dot stays joined.
        if (last == '.' && prev != null && prev.isLetter()) {
            val beforePrev = if (before.length >= 3) before[before.length - 3] else null
            if (beforePrev == null || !beforePrev.isLetter()) return false
        }
        return true
    }
}
