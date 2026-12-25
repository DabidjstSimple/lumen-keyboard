package com.lumen.keyboard

import java.util.Locale

data class WordContext(val prefix: String, val previous: String)

/**
 * A small, fully on-device next-word and prefix suggestion engine.
 * It uses an ordered common-word list plus compact bigram hints and the user's learned words.
 */
object SuggestionEngine {

    private val PREFIX_REGEX = Regex("[A-Za-z']+$")
    private val PREVIOUS_REGEX = Regex("([A-Za-z']+)[^A-Za-z']*$")

    private val WORDS: List<String> = """
        the be to of and a in that have i it for not on with he as you do at this but his by from they we say her she or an will my one all would there their what so up out if about who get which go me when make can like time no just him know take people into year your good some could them see other than then now look only come its over think also back after use two how our work first well way even new want because any these give day most us is are was were been has had did does said made going got great thanks thank please hello hi hey love nice cool awesome perfect sounds sure okay ok yes yeah right today tomorrow tonight morning night week weekend meeting call text message email team project update quick question ready busy free let talk chat later soon sorry happy birthday congratulations welcome hope wish feel better luck safe trip home friend family mom dad guys everyone done already still maybe probably actually really very much many little big small long short high low old young early late easy hard best better worse bad amazing beautiful fun funny glad excited looking forward call send check checked confirm confirmed available works working schedule reschedule attached file files notes note address number phone email text message reply respond hear see meet join joined leave leaving start starting finish finished complete completed review reviewed approve approved change changes plan plans idea ideas help support thanks again welcome back here there where when why who whose which while after before during between under over again once always never sometimes often usually together alone around inside outside next last first second third monday tuesday wednesday thursday friday saturday sunday january february march april may june july august september october november december one two three four five six seven eight nine ten hundred thousand million minute minutes hour hours today tomorrow yesterday week month year morning afternoon evening night dinner lunch breakfast coffee tea water food home office school store market phone computer laptop internet wifi password account order delivery package flight hotel meeting deadline reminder calendar photo picture video music movie book story news update report draft final version copy link website app project task list team manager client customer friend family brother sister mother father son daughter baby dog cat car bus train walk drive run cook clean buy sell pay cost price money bank card cash receipt invoice document contract signature meeting room desk chair door window light color sound voice note memo message inbox mail letter question answer problem solution reason result example point line word name date time place thing person people world country city town street road building floor room house apartment kitchen garden park beach mountain river lake sky sun moon star rain snow wind fire earth tree flower grass animal bird fish human child children woman man women men friend friends colleague boss partner guest visitor customer user member group chat call video conference interview present presentation slide deck budget schedule timeline progress status update feedback comment review request ticket issue bug fix release launch test demo trial sample draft template guide steps instructions details information news blog post story photo album playlist favorite saved archive trash spam folder label tag search find open close save share download upload install update delete edit add remove move copy paste cut undo redo select all none more less most least enough full empty open closed start stop pause play resume continue cancel accept decline agree disagree understand understood remember forget learn teach explain describe imagine believe feel seem become begin keep hold bring happen write read speak listen watch hear sit stand wait live die send receive pay spend grow open walk win lose run move stop turn help start show try ask need feel become leave put mean let begin seem talk tell give find use make go know take see come think look want use good new first last long great little own other old right big high different small large next early young important few public bad same able
    """.trim().replace("\n", " ").split(" ").filter { it.isNotBlank() }.distinct()

    private val OPENERS = listOf("I", "The", "Let's")
    private val FALLBACK_NEXT = listOf("and", "to", "the")

    private val BIGRAMS: Map<String, List<String>> = mapOf(
        "i" to listOf("am", "think", "will", "can", "have", "just", "love", "need", "want", "know"),
        "how" to listOf("are", "is", "do", "much", "was", "have"),
        "thank" to listOf("you"),
        "thanks" to listOf("for", "so", "again"),
        "see" to listOf("you", "it"),
        "let" to listOf("me", "us", "you"),
        "on" to listOf("my", "the", "a", "it"),
        "at" to listOf("the", "least", "all"),
        "for" to listOf("the", "you", "me", "a"),
        "can" to listOf("you", "we", "i"),
        "do" to listOf("you", "not", "it"),
        "are" to listOf("you", "we", "they"),
        "you" to listOf("are", "can", "have", "want", "know"),
        "good" to listOf("morning", "night", "luck", "idea", "job"),
        "happy" to listOf("birthday", "to"),
        "talk" to listOf("to", "soon", "later"),
        "running" to listOf("late"),
        "sounds" to listOf("good", "great", "like"),
        "that" to listOf("sounds", "is", "was", "would"),
        "this" to listOf("is", "weekend", "morning", "afternoon"),
        "have" to listOf("a", "to", "you"),
        "will" to listOf("be", "do", "you"),
        "be" to listOf("there", "right", "back"),
        "right" to listOf("now", "away", "there"),
        "no" to listOf("problem", "worries", "thanks"),
        "me" to listOf("know", "too", "up"),
        "what" to listOf("time", "about", "do"),
        "where" to listOf("are", "is"),
        "when" to listOf("are", "do", "is"),
        "who" to listOf("is", "are"),
        "it" to listOf("is", "was", "will"),
        "is" to listOf("it", "that", "this"),
        "we" to listOf("are", "can", "should", "will"),
        "they" to listOf("are", "will", "were"),
        "he" to listOf("is", "was", "will"),
        "she" to listOf("is", "was", "will"),
        "my" to listOf("friend", "phone", "email", "team"),
        "your" to listOf("email", "phone", "help", "message"),
        "love" to listOf("it", "you", "that"),
        "looking" to listOf("forward"),
        "forward" to listOf("to"),
        "call" to listOf("me", "you", "later"),
        "send" to listOf("me", "it", "the"),
        "text" to listOf("me", "you"),
        "meeting" to listOf("today", "tomorrow", "at"),
        "quick" to listOf("question", "call", "update"),
        "great" to listOf("job", "work", "idea", "to"),
        "all" to listOf("good", "the", "set"),
        "just" to listOf("wanted", "checking", "let"),
        "one" to listOf("more", "of", "thing"),
        "up" to listOf("to", "for"),
        "out" to listOf("of", "for"),
        "go" to listOf("to", "ahead", "for"),
        "get" to listOf("back", "it", "together"),
        "make" to listOf("sure", "it", "a"),
        "sure" to listOf("thing", "you"),
        "okay" to listOf("sounds", "great", "let"),
        "ok" to listOf("sounds", "great", "thanks")
    )

    /**
     * Letters that are statistically likely to come next, used only to break ties when a tap
     * lands on the edge between two keys. Purely local, no data leaves the device.
     */
    fun likelyNextLetters(before: String): Set<Char> {
        val ctx = context(before)
        val out = LinkedHashSet<Char>()
        val prefix = ctx.prefix.lowercase(Locale.US)
        if (prefix.isNotEmpty()) {
            val counts = HashMap<Char, Int>()
            for (word in WORDS) {
                if (word.length > prefix.length && word.startsWith(prefix)) {
                    val c = word[prefix.length]
                    counts[c] = (counts[c] ?: 0) + 1
                }
            }
            counts.entries.sortedByDescending { it.value }.take(3).forEach { out.add(it.key) }
        } else if (ctx.previous.isNotEmpty()) {
            val previous = ctx.previous.lowercase(Locale.US)
            BIGRAMS[previous]?.take(2)?.forEach { w -> if (w.isNotEmpty()) out.add(w[0]) }
            if (out.isEmpty()) FALLBACK_NEXT.forEach { w -> if (w.isNotEmpty()) out.add(w[0]) }
        }
        return out
    }

    fun context(before: String): WordContext {
        val prefixMatch = PREFIX_REGEX.find(before)
        val prefix = prefixMatch?.value ?: ""
        val beforePrefix = before.substring(0, before.length - prefix.length)
        val previousMatch = PREVIOUS_REGEX.find(beforePrefix)
        val previous = previousMatch?.groupValues?.getOrNull(1) ?: ""
        return WordContext(prefix, previous)
    }

    fun suggest(
        prefixRaw: String,
        previousRaw: String,
        userWords: List<String>,
        capitalize: Boolean,
        limit: Int = 3
    ): List<String> {
        val prefix = prefixRaw.lowercase(Locale.US)
        val previous = previousRaw.lowercase(Locale.US)
        val out = LinkedHashSet<String>()

        if (prefix.isNotEmpty()) {
            for (word in userWords) {
                val clean = word.lowercase(Locale.US)
                if (clean.startsWith(prefix)) out.add(format(clean, prefixRaw, capitalize))
                if (out.size >= limit) break
            }
            if (out.size < limit) {
                for (word in WORDS) {
                    if (word.startsWith(prefix)) {
                        out.add(format(word, prefixRaw, capitalize))
                        if (out.size >= limit) break
                    }
                }
            }
        } else {
            val predictions = when {
                previous.isEmpty() -> OPENERS
                BIGRAMS.containsKey(previous) -> BIGRAMS.getValue(previous)
                else -> FALLBACK_NEXT
            }
            for (word in predictions) {
                out.add(format(word, "", capitalize || previous.isEmpty()))
                if (out.size >= limit) break
            }
            if (out.size < limit) {
                for (word in FALLBACK_NEXT) {
                    out.add(format(word, "", capitalize))
                    if (out.size >= limit) break
                }
            }
        }
        return out.take(limit)
    }

    private fun format(word: String, typedPrefix: String, capitalize: Boolean): String {
        if (word.isEmpty()) return word
        if (typedPrefix.length >= 2 && typedPrefix == typedPrefix.uppercase(Locale.US)) {
            return word.uppercase(Locale.US)
        }
        val shouldCapitalize = capitalize || (typedPrefix.isNotEmpty() && typedPrefix.first().isUpperCase())
        return if (shouldCapitalize) {
            word.substring(0, 1).uppercase(Locale.US) + word.substring(1)
        } else {
            word
        }
    }

    /**
     * Resolve a swipe path (the ordered letters the finger crossed) into the best-ranked
     * words, like iOS QuickPath: exact matches first, then the user's learned words, then
     * common words scored by a subsequence-aware similarity. Always returns at least one
     * candidate (the raw crossed letters) so the strip always has something to show.
     */
    fun resolveSwipeCandidates(path: String, userWords: List<String>, limit: Int = 3): List<String> {
        if (path.isEmpty()) return emptyList()
        val p = path.lowercase(Locale.US)
        if (p.length == 1) return listOf(p)

        val userSet = userWords.map { it.lowercase(Locale.US) }.toHashSet()
        val scored = ArrayList<Pair<String, Float>>()
        val seen = HashSet<String>()

        // Exact crossed-letters match gets the top spot (duplicate consecutive letters are
        // naturally collapsed by the path, so the scorer handles words like "hello").
        if (p in userSet || WORDS.contains(p)) scored.add(p to 1.05f)
        seen.add(p)

        for (word in userWords + WORDS) {
            val w = word.lowercase(Locale.US)
            if (w.length < 2 || !seen.add(w)) continue
            var score = swipeScore(p, w)
            if (w in userSet) score += 0.03f
            if (score >= 0.62f) scored.add(word to score)
        }
        scored.sortWith(compareByDescending<Pair<String, Float>> { it.second }.thenBy { it.first.length })
        val out = scored.take(limit).map { it.first }
        return if (out.isEmpty()) listOf(p) else out
    }

    /** Backwards-compatible single best swipe word. */
    fun resolveSwipe(path: String, userWords: List<String>): String =
        resolveSwipeCandidates(path, userWords, 1).firstOrNull() ?: path

    /** Similarity of a swipe path to a word, rewarding prefix and subsequence alignment. */
    private fun swipeScore(path: String, word: String): Float {
        if (path == word) return 1f
        var score = 0f
        // Prefix bonus: swipes usually start on the correct first letter.
        var prefix = 0
        while (prefix < path.length && prefix < word.length && path[prefix] == word[prefix]) prefix++
        score += (prefix.toFloat() / word.length) * 0.45f
        // Greedy subsequence coverage: how many path letters appear in order in the word.
        var pi = 0
        var matched = 0
        for (ch in word) {
            if (pi < path.length && path[pi] == ch) {
                matched++
                pi++
            }
        }
        val coverage = matched.toFloat() / path.length
        score += coverage * 0.40f
        // Length closeness penalty.
        val lenPenalty = 1f - (kotlin.math.abs(path.length - word.length).toFloat() / word.length)
        score += lenPenalty.coerceAtLeast(0f) * 0.15f
        return score.coerceIn(0f, 1f)
    }

    // ---------------------------------------------------------------------------------------------
    // Spell check helpers
    // ---------------------------------------------------------------------------------------------

    private val WORD_INDEX: Map<String, Int> by lazy {
        val map = HashMap<String, Int>()
        WORDS.forEachIndexed { i, w -> if (!map.containsKey(w)) map[w] = i }
        map
    }

    /** True when the word is in the built-in dictionary or the user's learned words. */
    fun isKnownWord(word: String, userWords: List<String>): Boolean {
        val w = word.lowercase(Locale.US)
        if (w.isEmpty()) return true
        if (WORD_INDEX.containsKey(w)) return true
        return userWords.any { it.lowercase(Locale.US) == w }
    }

    /** True when some known word starts with [prefix] and is longer ("hel" -> "hello"). */
    fun hasPrefixMatch(prefix: String, userWords: List<String>): Boolean {
        val p = prefix.lowercase(Locale.US)
        if (p.isEmpty()) return false
        for (w in WORDS) if (w.length > p.length && w.startsWith(p)) return true
        for (w in userWords) {
            val c = w.lowercase(Locale.US)
            if (c.length > p.length && c.startsWith(p)) return true
        }
        return false
    }

    /**
     * Closest dictionary/user words within [maxDistance] edits (typo distance), best first.
     * Ties prefer the user's own words and then more common words (earlier in the list).
     */
    fun correctCandidates(
        word: String,
        userWords: List<String>,
        maxDistance: Int = 2,
        limit: Int = 3
    ): List<String> {
        val w = word.lowercase(Locale.US)
        if (w.isEmpty() || maxDistance < 1) return emptyList()
        val userSet = userWords.map { it.lowercase(Locale.US) }.toHashSet()
        val pool = LinkedHashSet<String>()
        pool.addAll(userSet)
        pool.addAll(WORDS)
        val scored = ArrayList<Triple<String, Int, Int>>()
        for (cand in pool) {
            if (cand.isEmpty() || cand == w) continue
            if (kotlin.math.abs(cand.length - w.length) > maxDistance) continue
            val d = editDistance(w, cand, maxDistance)
            if (d in 1..maxDistance) {
                val rank = if (cand in userSet) -1 else (WORD_INDEX[cand] ?: WORDS.size)
                scored.add(Triple(cand, d, rank))
            }
        }
        scored.sortWith(
            compareBy<Triple<String, Int, Int>> { it.second }
                .thenBy { it.third }
                .thenBy { kotlin.math.abs(it.first.length - w.length) }
                .thenBy { it.first }
        )
        return scored.take(limit).map { it.first }
    }

    /**
     * Optimal-string-alignment edit distance: insert, delete, substitute and swap two
     * adjacent letters ("teh" -> "the" is distance 1). Stops early past [max].
     */
    internal fun editDistance(a: String, b: String, max: Int = Int.MAX_VALUE): Int {
        val n = a.length
        val m = b.length
        if (kotlin.math.abs(n - m) > max) return max + 1
        var prev2 = IntArray(m + 1) { it }
        var prev = IntArray(m + 1) { it }
        var cur = IntArray(m + 1)
        for (i in 1..n) {
            cur[0] = i
            val ai = a[i - 1]
            for (j in 1..m) {
                val cost = if (ai == b[j - 1]) 0 else 1
                var v = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (i > 1 && j > 1 && ai == b[j - 2] && a[i - 2] == b[j - 1]) {
                    v = minOf(v, prev2[j - 2] + 1)
                }
                cur[j] = v
            }
            val tmp = prev2
            prev2 = prev
            prev = cur
            cur = tmp
        }
        return prev[m]
    }
}
