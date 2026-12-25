package com.lumen.keyboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.WindowInsets
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs

class KeyboardService : InputMethodService(), ClipboardManager.OnPrimaryClipChangedListener {

    enum class ShiftState { OFF, AUTO, ONCE, LOCKED }

    private lateinit var prefs: Prefs
    lateinit var clipStore: ClipboardStore
        private set

    private var rootView: FrameLayout? = null
    private var keyboardView: KeyboardView? = null
    private var insetsTop = 0
    private var insetsBottom = 0
    private var clipboardManager: ClipboardManager? = null
    private var audioManager: AudioManager? = null
    private var soundPlayer: KeySoundPlayer? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()

    /** Cached contact names (loaded off the main thread, only after permission). */
    private var contacts: List<ContactEntry> = emptyList()
    private var contactsLoading = false

    /** Last copied text, offered in the suggestion strip while enabled. */
    private var liveClip: Clip? = null
    /** Set while we change the clipboard ourselves, so we never re-capture our own paste. */
    private var suppressClipCapture = 0

    var shiftState: ShiftState = ShiftState.OFF
        private set

    var suggestions: List<String> = emptyList()
        private set

    /** Next-letter hints for edge-tap resolution; refreshed with suggestions. */
    var likelyLetters: Set<Char> = emptySet()
        private set

    /** Per-app adaptive state, refreshed whenever an input field takes focus. */
    var appProfile: AppProfile = AppProfile.GENERAL
        private set
    var quickKeys: List<String> = emptyList()
        private set
    private var forceSend = false

    /** Three ranked words from the last swipe, shown in the strip until the user types again. */
    var swipeCandidates: List<String> = emptyList()
        private set
    private var swipeMode = false
    private var lastSwipedWord: String? = null

    /** One entry of the suggestion strip; the label is shown, the action runs on tap. */
    private sealed class StripEntry {
        data class Quick(val text: String) : StripEntry()
        data class Word(val text: String) : StripEntry()
        data class ClipItem(val clip: Clip) : StripEntry()
        data class Swiped(val index: Int) : StripEntry()
    }

    private fun buildStripEntries(): List<StripEntry> {
        if (swipeMode && swipeCandidates.isNotEmpty()) {
            return swipeCandidates.take(3).mapIndexed { i, _ -> StripEntry.Swiped(i) }
        }
        val out = ArrayList<StripEntry>()
        for (k in quickKeys) {
            out.add(StripEntry.Quick(k))
            if (out.size >= 3) return out
        }
        for (w in suggestions) {
            out.add(StripEntry.Word(w))
            if (out.size >= 3) return out
        }
        val clip = liveClip
        if (prefs.clipSuggestions && clip != null && out.size < 3) {
            out.add(StripEntry.ClipItem(clip))
        }
        return out.take(3)
    }

    private fun clipLabel(clip: Clip): String {
        if (clip.isImage) return if (clip.screenshot) "📸 Screenshot" else "🖼 Image"
        val clean = clip.text.replace(Regex("\\s+"), " ").trim()
        val short = if (clean.length > 20) clean.take(19) + "…" else clean
        return "📋 $short"
    }

    /**
     * Everything shown in the suggestion strip. After a swipe it is the three ranked swipe
     * candidates; otherwise app quick keys come first, then word suggestions, then the last
     * copied text when enabled.
     */
    fun stripItems(): List<String> = buildStripEntries().map { entry ->
        when (entry) {
            is StripEntry.Quick -> entry.text
            is StripEntry.Word -> entry.text
            is StripEntry.ClipItem -> clipLabel(entry.clip)
            is StripEntry.Swiped -> swipeCandidates.getOrElse(entry.index) { "" }
        }
    }

    fun applyStripItem(index: Int) {
        val entry = buildStripEntries().getOrNull(index) ?: return
        when (entry) {
            is StripEntry.Swiped -> applySwipeCandidate(entry.index)
            is StripEntry.Quick -> {
                val ic = currentInputConnection ?: return
                clearSwipeMode()
                ic.commitText(entry.text, 1)
                lastKeyWasSpace = false
                val before = fetchBefore(256)
                updateAutoCapsFrom(before)
                refreshSuggestionsFrom(before)
            }
            is StripEntry.Word -> {
                val idx = suggestions.indexOf(entry.text)
                if (idx >= 0) applySuggestion(idx)
            }
            is StripEntry.ClipItem -> commitClipItem(entry.clip)
        }
    }

    private fun clearSwipeMode() {
        if (swipeMode) {
            swipeMode = false
            swipeCandidates = emptyList()
            lastSwipedWord = null
        }
    }

    private var lastShiftTap = 0L
    private var lastSpaceTap = 0L
    private var lastKeyWasSpace = false

    private var scrubIc: InputConnection? = null
    private var scrubStartPos = 0
    private var scrubMax = 0
    private var scrubLastOffset = 0
    private var scrubActive = false

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        clipStore = ClipboardStore(this)
        clipboardManager = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
        clipboardManager?.addPrimaryClipChangedListener(this)
        audioManager = getSystemService(AUDIO_SERVICE) as? AudioManager
    }

    override fun onCreateInputView(): View {
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.TRANSPARENT)
        val view = KeyboardView(this, this)
        keyboardView = view
        root.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        // The IME window reports its own insets: the status-bar cutout at the top and the
        // gesture bar / navigation buttons at the bottom, which the keyboard must not cover.
        root.setOnApplyWindowInsetsListener { _, windowInsets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = windowInsets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                updateInsets(bars.top, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                updateInsets(windowInsets.systemWindowInsetTop, windowInsets.systemWindowInsetBottom)
            }
            view.onInsetsChanged(insetsTop, insetsBottom)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsets.CONSUMED
            } else {
                windowInsets
            }
        }
        rootView = root
        return root
    }

    private fun updateInsets(top: Int, bottom: Int) {
        insetsTop = top
        insetsBottom = bottom
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        lastKeyWasSpace = false
        lastSpaceTap = 0L
        shiftState = ShiftState.OFF

        // Per-app adaptation. The package name is available to any IME; we only use it
        // locally to pick quick keys and a visible mode chip — nothing is transmitted.
        appProfile = AppProfiles.detect(info?.packageName, info)
        quickKeys = appProfile.quickKeys
        forceSend = appProfile.forceSendKey
        prefs.lastAppProfile = appProfile.name

        refreshLiveClip()
        maybeLoadContacts()

        keyboardView?.reloadConfig(resetMode = true)
        keyboardView?.onAppProfile(appProfile)
        keyboardView?.onInsetsChanged(insetsTop, insetsBottom)
        applyKeyboardHeight()
        val baseLabel = Layouts.enterLabel(info)
        keyboardView?.setEnterLabel(if (forceSend) "SEND" else baseLabel)
        val before = fetchBefore(256)
        updateAutoCapsFrom(before)
        refreshSuggestionsFrom(before)
    }

    override fun onWindowShown() {
        super.onWindowShown()
        requestInsets()
        applyKeyboardHeight()
        keyboardView?.onShown()
    }

    private fun requestInsets() {
        val root = rootView ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            root.requestApplyInsets()
        } else {
            @Suppress("DEPRECATION")
            root.requestFitSystemWindows()
        }
    }

    override fun onWindowHidden() {
        keyboardView?.onHidden()
        scrubEnd()
        super.onWindowHidden()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        scrubEnd()
        lastKeyWasSpace = false
        super.onFinishInputView(finishingInput)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        requestInsets()
        applyKeyboardHeight()
        keyboardView?.reloadConfig(resetMode = false)
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onDestroy() {
        clipboardManager?.removePrimaryClipChangedListener(this)
        soundPlayer?.release()
        soundPlayer = null
        ioExecutor.shutdownNow()
        scrubEnd()
        super.onDestroy()
    }

    private fun applyKeyboardHeight() {
        val view = keyboardView ?: return
        val metrics = resources.displayMetrics
        val minUsable = (120f * metrics.density).toInt()
        val available = (metrics.heightPixels - insetsBottom).coerceAtLeast(minUsable)
        val natural = KeyboardView.requiredHeightPx(this, prefs.config())
        val target = if (natural < available) natural else available
        val lp = view.layoutParams
        if (lp != null) {
            if (lp.height != target) {
                lp.height = target
                view.layoutParams = lp
            }
        } else {
            view.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, target)
        }
        rootView?.requestLayout()
    }

    // ---------------------------------------------------------------------------------------------
    // Feedback
    // ---------------------------------------------------------------------------------------------

    /** Called on every key-down from [KeyboardView]. */
    fun playKeySound(kind: ClickKind) {
        val volume = (prefs.soundVolume / 100f).coerceIn(0.05f, 1f)
        if (prefs.soundStyle == 1) {
            val player = soundPlayer ?: KeySoundPlayer(this).also { soundPlayer = it }
            player.play(kind, volume)
        } else {
            audioManager?.playSoundEffect(
                when (kind) {
                    ClickKind.SPECIAL -> AudioManager.FX_KEYPRESS_DELETE
                    else -> AudioManager.FX_KEY_CLICK
                },
                volume
            )
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Editor text helpers
    // ---------------------------------------------------------------------------------------------

    /** One IPC read of the text before the cursor, reused by caps and suggestions. */
    private fun fetchBefore(maxChars: Int): String {
        val ic = currentInputConnection ?: return ""
        return ic.getTextBeforeCursor(maxChars, 0)?.toString() ?: ""
    }

    // ---------------------------------------------------------------------------------------------
    // Shift state & auto-capitalisation
    // ---------------------------------------------------------------------------------------------

    fun isShiftActive(): Boolean = shiftState != ShiftState.OFF

    private fun toggleShift() {
        val now = SystemClock.uptimeMillis()
        shiftState = when (shiftState) {
            ShiftState.OFF, ShiftState.AUTO -> ShiftState.ONCE
            ShiftState.ONCE -> if (now - lastShiftTap < 380L) ShiftState.LOCKED else ShiftState.ONCE
            ShiftState.LOCKED -> ShiftState.OFF
        }
        lastShiftTap = now
        lastKeyWasSpace = false
        refreshSuggestions()
        keyboardView?.invalidate()
    }

    private fun updateAutoCapsFrom(before: String) {
        if (!prefs.autoCaps) {
            if (shiftState == ShiftState.AUTO) shiftState = ShiftState.OFF
            return
        }
        if (shiftState == ShiftState.LOCKED || shiftState == ShiftState.ONCE) return
        shiftState = if (shouldAutoCap(before)) ShiftState.AUTO else ShiftState.OFF
    }

    private fun shouldAutoCap(before: String): Boolean {
        if (before.isEmpty()) return true
        if (before.last() == '\n') return true
        val lastNonSpace = before.lastOrNull { !it.isWhitespace() } ?: return true
        return lastNonSpace == '.' || lastNonSpace == '!' || lastNonSpace == '?'
    }

    // ---------------------------------------------------------------------------------------------
    // Key actions
    // ---------------------------------------------------------------------------------------------

    fun onKey(key: Key) {
        when (key.type) {
            KeyType.CHAR -> commitCharacter(key.output)
            KeyType.SHIFT -> toggleShift()
            KeyType.BACKSPACE -> onBackspace()
            KeyType.SPACE -> onSpace()
            KeyType.ENTER -> onEnter()
            KeyType.MODE_NUM -> keyboardView?.showSymbols(true)
            KeyType.MODE_ABC -> keyboardView?.showLetters()
            KeyType.MODE_SYMPAGE -> keyboardView?.toggleSymbolPage()
            KeyType.LANGUAGE -> showLanguagePicker()
            KeyType.EMOJI, KeyType.SPACER -> Unit
        }
    }

    /** Globe key: opens Android's keyboard switcher. */
    private fun showLanguagePicker() {
        runCatching {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        }
    }

    private fun commitCharacter(output: String) {
        val ic = currentInputConnection ?: return
        clearSwipeMode()
        val text = if (output.length == 1 && output[0].isLetter() && isShiftActive()) {
            output.uppercase()
        } else {
            output
        }
        var before = fetchBefore(256)
        when {
            // Auto-space after sentence/clause punctuation: "Hi!" + "How" -> "Hi! How".
            prefs.autoSpaceAfterPunctuation && text.length == 1 && text[0].isLetter() &&
                Corrections.needsSpaceAfterPunctuation(before, text) -> {
                ic.commitText(" $text", 1)
            }
            // Grammar: no stray space before punctuation ("Hello ," -> "Hello,").
            prefs.grammarCheck && Corrections.shouldRemoveSpaceBeforePunctuation(before, text) -> {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(text, 1)
            }
            else -> ic.commitText(text, 1)
        }
        lastKeyWasSpace = false
        if (shiftState != ShiftState.LOCKED) shiftState = ShiftState.OFF
        // Typing an apostrophe on the symbol layer returns to the letter layer.
        if (text == "'" && prefs.returnToLettersAfterApostrophe) {
            keyboardView?.returnToLetters()
        }
        before = fetchBefore(256)
        if (shiftState != ShiftState.LOCKED) updateAutoCapsFrom(before)
        refreshSuggestionsFrom(before)
    }

    /**
     * Applies on-device corrections to the word just before the cursor when the user finishes
     * it (space, enter, suggestion). Returns true when the editor text was changed.
     */
    private fun applyWordCorrections(ic: InputConnection, before: String): Boolean {
        if (appProfile == AppProfile.PASSWORD) return false
        val match = WORD_TAIL.find(before) ?: return false
        val typed = match.groupValues[1]

        // Grammar: remove an accidentally repeated word ("the the" -> "the").
        if (prefs.grammarCheck) {
            val dup = Corrections.duplicateWordBefore(before)
            if (dup > 0) {
                ic.deleteSurroundingText(dup, 0)
                return true
            }
        }

        // Grammar: a lone lowercase "i" becomes "I".
        if (prefs.grammarCheck && typed.length == 1) {
            val fixed = Corrections.capitalizeStandaloneI(typed)
            if (fixed != null) {
                ic.deleteSurroundingText(typed.length, 0)
                ic.commitText(fixed, 1)
                return true
            }
            return false
        }
        if (typed.length < 2) return false

        // Optional offensive-word filter: mask the finished word.
        if (prefs.offensiveFilter && Corrections.containsOffensive(typed)) {
            val masked = Corrections.maskOffensive(typed)
            if (masked != typed) {
                ic.deleteSurroundingText(typed.length, 0)
                ic.commitText(masked, 1)
                return true
            }
        }

        // Auto-correction: only confident single-edit fixes, and never rewrite ALL-CAPS words.
        if (prefs.autoCorrect && appProfile != AppProfile.CODE && appProfile != AppProfile.URL) {
            val allCaps = typed.length >= 2 && typed == typed.uppercase()
            if (!allCaps) {
                val userWords = if (prefs.incognito || appProfile.disableLearning) emptyList() else prefs.userWords()
                val fix = Corrections.correctWord(typed, userWords)
                if (fix != null && !fix.equals(typed, ignoreCase = true)) {
                    val out = Corrections.matchCase(typed, fix)
                    ic.deleteSurroundingText(typed.length, 0)
                    ic.commitText(out, 1)
                    return true
                }
            }
        }
        return false
    }

    fun onSpace() {
        val ic = currentInputConnection ?: return
        clearSwipeMode()
        val now = SystemClock.uptimeMillis()
        var before = fetchBefore(96)

        // Double-tap space inserts a period and a space, then re-arms auto caps.
        if (prefs.doubleSpacePeriod && lastKeyWasSpace && now - lastSpaceTap < 470L && before.endsWith(" ")) {
            ic.deleteSurroundingText(1, 0)
            ic.commitText(". ", 1)
            lastKeyWasSpace = false
            lastSpaceTap = 0L
            shiftState = ShiftState.OFF
            val after = fetchBefore(256)
            updateAutoCapsFrom(after)
            refreshSuggestionsFrom(after)
            return
        }

        applyWordCorrections(ic, before)
        before = fetchBefore(96)
        learnWordFrom(before)
        ic.commitText(" ", 1)
        lastKeyWasSpace = true
        lastSpaceTap = now
        if (shiftState == ShiftState.ONCE) shiftState = ShiftState.OFF
        val after = fetchBefore(256)
        updateAutoCapsFrom(after)
        refreshSuggestionsFrom(after)
    }

    /**
     * Commit a swipe path as a single word with auto-spacing, like iOS QuickPath. The first
     * letter was already typed on touch-down, so delete it, resolve the path into three ranked
     * candidates, commit the best one plus a trailing space, and show all three in the strip.
     */
    fun commitSwipe(path: String) {
        val ic = currentInputConnection ?: return
        val userWords = if (prefs.incognito || appProfile.disableLearning) emptyList() else prefs.userWords()
        var candidates = SuggestionEngine.resolveSwipeCandidates(path, userWords, 3)
        if (prefs.offensiveFilter) {
            val clean = candidates.filter { !Corrections.containsOffensive(it) }
            if (clean.isNotEmpty()) candidates = clean
        }
        if (candidates.isEmpty()) return
        // The first crossed letter is already in the editor; an uppercase one means the swipe
        // started with Shift (AUTO/ONCE), so capitalise every candidate the same way.
        val firstChar = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        val capitalize = firstChar.isNotEmpty() && firstChar[0].isUpperCase()
        val formatted = candidates.map { if (capitalize) it.replaceFirstChar { c -> c.uppercase() } else it }
        val word = formatted.first()
        ic.deleteSurroundingTextInCodePoints(1, 0)
        ic.commitText("$word ", 1)
        lastKeyWasSpace = true
        lastSpaceTap = SystemClock.uptimeMillis()
        if (shiftState == ShiftState.ONCE) shiftState = ShiftState.OFF
        if (!prefs.incognito && !appProfile.disableLearning && word.length > 1) {
            prefs.addUserWord(word.lowercase())
        }
        swipeCandidates = formatted
        swipeMode = true
        lastSwipedWord = word
        val after = fetchBefore(256)
        updateAutoCapsFrom(after)
        refreshSuggestionsFrom(after)
    }

    /** Replace the just-swiped word with another candidate (whole-word delete + insert). */
    private fun applySwipeCandidate(index: Int) {
        val candidates = swipeCandidates
        val chosen = candidates.getOrNull(index) ?: return
        val old = lastSwipedWord ?: return
        if (chosen == old) return
        val ic = currentInputConnection ?: return
        val before = fetchBefore(old.length + 2)
        val trailing = if (before.endsWith(" ")) 1 else 0
        val expected = old + if (trailing == 1) " " else ""
        if (!before.endsWith(expected)) return
        ic.deleteSurroundingText(old.length + trailing, 0)
        ic.commitText("$chosen ", 1)
        lastSwipedWord = chosen
        swipeCandidates = listOf(chosen) + candidates.filter { it != chosen }.take(2)
        lastKeyWasSpace = true
        lastSpaceTap = SystemClock.uptimeMillis()
        if (!prefs.incognito && !appProfile.disableLearning) prefs.addUserWord(chosen.lowercase())
        val after = fetchBefore(256)
        updateAutoCapsFrom(after)
        refreshSuggestionsFrom(after)
        keyboardView?.onSuggestionsChanged()
    }

    /** Replaces the character just committed on key-down with a long-press variant. */
    fun replaceLastCharacter(variant: String) {
        val ic = currentInputConnection ?: return
        clearSwipeMode()
        ic.deleteSurroundingTextInCodePoints(1, 0)
        ic.commitText(variant, 1)
        lastKeyWasSpace = false
        val after = fetchBefore(256)
        updateAutoCapsFrom(after)
        refreshSuggestionsFrom(after)
    }

    fun onBackspace() {
        val ic = currentInputConnection ?: return
        // Whole-word delete: the first backspace right after a swipe removes the whole word
        // and its trailing space at once. Any later backspace deletes one character as usual.
        val swiped = lastSwipedWord
        if (swipeMode && swiped != null) {
            val before = fetchBefore(swiped.length + 2)
            val trailing = if (before.endsWith(" ")) 1 else 0
            val expected = swiped + if (trailing == 1) " " else ""
            if (before.endsWith(expected)) {
                ic.deleteSurroundingText(swiped.length + trailing, 0)
                clearSwipeMode()
                lastKeyWasSpace = false
                if (shiftState == ShiftState.ONCE) shiftState = ShiftState.OFF
                val after = fetchBefore(256)
                updateAutoCapsFrom(after)
                refreshSuggestionsFrom(after)
                return
            }
        }
        clearSwipeMode()
        val handled = ic.deleteSurroundingTextInCodePoints(1, 0)
        if (!handled) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
        lastKeyWasSpace = false
        if (shiftState == ShiftState.ONCE) shiftState = ShiftState.OFF
        val before = fetchBefore(256)
        updateAutoCapsFrom(before)
        refreshSuggestionsFrom(before)
    }

    private fun onEnter() {
        val ic = currentInputConnection ?: return
        clearSwipeMode()
        applyWordCorrections(ic, fetchBefore(96))
        learnWordFrom(fetchBefore(96))
        val info = currentInputEditorInfo
        val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: 0
        val noAction = (info?.imeOptions?.and(EditorInfo.IME_FLAG_NO_ENTER_ACTION) ?: 0) != 0
        val multiline = info != null && (info.inputType and EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE) != 0
        val isAction = action == EditorInfo.IME_ACTION_GO ||
            action == EditorInfo.IME_ACTION_SEARCH ||
            action == EditorInfo.IME_ACTION_SEND ||
            action == EditorInfo.IME_ACTION_NEXT ||
            action == EditorInfo.IME_ACTION_DONE

        var handled = false
        if (forceSend && !multiline) {
            handled = ic.performEditorAction(EditorInfo.IME_ACTION_SEND)
        }
        if (!handled && !noAction && !multiline && isAction) {
            handled = ic.performEditorAction(action)
        }
        if (!handled) {
            ic.commitText("\n", 1)
        }
        lastKeyWasSpace = false
        if (shiftState == ShiftState.ONCE) shiftState = ShiftState.OFF
        val before = fetchBefore(256)
        updateAutoCapsFrom(before)
        refreshSuggestionsFrom(before)
    }

    private fun learnWordFrom(before: String) {
        if (prefs.incognito || appProfile.disableLearning) return
        val match = WORD_TAIL.find(before) ?: return
        prefs.addUserWord(match.groupValues[1])
    }

    // ---------------------------------------------------------------------------------------------
    // Suggestions
    // ---------------------------------------------------------------------------------------------

    fun refreshSuggestions() {
        refreshSuggestionsFrom(fetchBefore(96))
    }

    private fun refreshSuggestionsFrom(before: String) {
        val screen = before.takeLast(96)
        likelyLetters = SuggestionEngine.likelyNextLetters(screen)
        if (!prefs.suggestions || appProfile.hideSuggestions) {
            suggestions = emptyList()
            keyboardView?.onSuggestionsChanged()
            return
        }
        val context = SuggestionEngine.context(screen)
        val userWords = if (prefs.incognito || appProfile.disableLearning) emptyList() else prefs.userWords()
        val cap = isShiftActive()
        val out = LinkedHashSet<String>()

        // Contact names come first when the user enabled them and granted permission.
        if (prefs.contactSuggestions && context.prefix.isNotEmpty() && ContactReader.hasPermission(this)) {
            maybeLoadContacts()
            out.addAll(ContactSuggestions.suggest(context.prefix, contacts, 2, cap))
        }

        if (prefs.wordSuggestions) {
            if (context.prefix.isNotEmpty()) {
                // Spell check: offer close fixes before ordinary prefix completions.
                if (prefs.spellCheck) {
                    for (fix in Corrections.suggestCorrections(context.prefix, userWords, 2)) {
                        out.add(Corrections.matchCase(context.prefix, fix))
                    }
                }
                out.addAll(SuggestionEngine.suggest(context.prefix, context.previous, userWords, cap, 3))
            } else if (prefs.nextWordSuggestions) {
                out.addAll(SuggestionEngine.suggest("", context.previous, userWords, cap, 3))
            }
        }
        if (prefs.offensiveFilter) {
            out.removeAll { Corrections.containsOffensive(it) }
        }
        suggestions = out.take(3)
        keyboardView?.onSuggestionsChanged()
    }

    /** Loads contact names once, on a background thread, after permission is granted. */
    private fun maybeLoadContacts() {
        if (!prefs.contactSuggestions || contactsLoading || contacts.isNotEmpty()) return
        if (!ContactReader.hasPermission(this)) return
        contactsLoading = true
        val app = applicationContext
        ioExecutor.execute {
            val loaded = runCatching { ContactReader.load(app) }.getOrDefault(emptyList())
            mainHandler.post {
                contacts = loaded
                contactsLoading = false
                if (keyboardView != null) refreshSuggestions()
            }
        }
    }

    fun applySuggestion(index: Int) {
        val word = suggestions.getOrNull(index) ?: return
        val ic = currentInputConnection ?: return
        clearSwipeMode()
        val before = fetchBefore(96)
        val context = SuggestionEngine.context(before)
        // Replace the whole typed prefix (including any partially typed word).
        if (context.prefix.isNotEmpty()) {
            ic.deleteSurroundingText(context.prefix.length, 0)
        }
        ic.commitText("$word ", 1)
        if (!prefs.incognito && !appProfile.disableLearning) prefs.addUserWord(word)
        // The suggestion already committed a trailing space, so the next space tap can finish a double-space period.
        lastKeyWasSpace = true
        lastSpaceTap = SystemClock.uptimeMillis()
        if (shiftState == ShiftState.ONCE) shiftState = ShiftState.OFF
        val after = fetchBefore(256)
        updateAutoCapsFrom(after)
        refreshSuggestionsFrom(after)
    }

    // ---------------------------------------------------------------------------------------------
    // Emoji, clips, phrases
    // ---------------------------------------------------------------------------------------------

    fun commitEmoji(emoji: String) {
        currentInputConnection?.commitText(emoji, 1) ?: return
        clearSwipeMode()
        lastKeyWasSpace = false
        refreshSuggestions()
    }

    fun commitClip(text: String) {
        val ic = currentInputConnection ?: return
        clearSwipeMode()
        ic.commitText(text, 1)
        lastKeyWasSpace = false
        if (shiftState == ShiftState.ONCE) shiftState = ShiftState.OFF
        val before = fetchBefore(256)
        updateAutoCapsFrom(before)
        refreshSuggestionsFrom(before)
    }

    /** Commits a clip from the vault: text is inserted, images are shared with the app. */
    fun commitClipItem(clip: Clip) {
        if (clip.isImage) {
            commitImageClip(clip)
        } else {
            commitClip(clip.text)
        }
    }

    private fun commitImageClip(clip: Clip) {
        val path = clip.imagePath ?: return
        val file = File(path)
        if (!file.exists()) return
        val mime = clip.mime.ifEmpty { "image/*" }
        val uri = runCatching {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        }.getOrNull()
        val ic = currentInputConnection
        if (uri != null && ic != null) {
            val committed = runCatching {
                val info = InputContentInfoCompat(uri, ClipDescription("Lumen image", arrayOf(mime)), null)
                InputConnectionCompat.commitContent(
                    ic,
                    currentInputEditorInfo,
                    info,
                    InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
                    null
                )
            }.getOrDefault(false)
            if (committed) {
                clearSwipeMode()
                lastKeyWasSpace = false
                return
            }
        }
        // Fallback: put the image back on the system clipboard so the user can paste it.
        if (uri != null) {
            suppressClipCapture = 2
            runCatching {
                clipboardManager?.setPrimaryClip(ClipData.newUri(contentResolver, "Lumen clip", uri))
            }
            mainHandler.postDelayed({ suppressClipCapture = 0 }, 600L)
            Toast.makeText(this, "Image copied to clipboard — paste it in the app", Toast.LENGTH_SHORT).show()
        }
    }

    fun commitPhrase(phrase: String) {
        val ic = currentInputConnection ?: return
        clearSwipeMode()
        val out = if (phrase.endsWith(" ")) phrase else "$phrase "
        ic.commitText(out, 1)
        lastKeyWasSpace = false
        if (shiftState == ShiftState.ONCE) shiftState = ShiftState.OFF
        val before = fetchBefore(256)
        updateAutoCapsFrom(before)
        refreshSuggestionsFrom(before)
    }

    fun toggleClipPin(clip: Clip) {
        clipStore.togglePin(clip)
        refreshLiveClip()
        keyboardView?.onClipsChanged()
    }

    fun removeClip(clip: Clip) {
        clipStore.remove(clip)
        refreshLiveClip()
        keyboardView?.onClipsChanged()
    }

    private fun refreshLiveClip() {
        liveClip = if (prefs.clipHistory && prefs.clipSuggestions && !prefs.incognito) {
            clipStore.all(prefs.clipExpiryMinutes).firstOrNull { it.isImage || it.text.isNotEmpty() }
        } else {
            null
        }
        keyboardView?.onSuggestionsChanged()
    }

    override fun onPrimaryClipChanged() {
        if (prefs.incognito || !prefs.clipHistory) return
        if (suppressClipCapture > 0) return
        val manager = clipboardManager ?: return
        val clip = manager.primaryClip ?: return
        if (clip.itemCount == 0) return
        // The system flags clips copied from password fields / password managers.
        val description = clip.description
        val extras = description.extras
        if (extras != null && extras.getBoolean(SENSITIVE_CLIP_EXTRA, false)) return
        val label = description.label?.toString()
        val screenshot = ClipDetector.isScreenshotLabel(label)
        val item = clip.getItemAt(0)
        val uri = item.uri
        val mime = description.getMimeType(0)
        if (uri != null && mime.startsWith("image/")) {
            if (!prefs.clipScreenshots) return
            val app = contentResolver
            ioExecutor.execute {
                val ok = clipStore.captureImage(app, uri, mime, screenshot)
                if (ok) {
                    mainHandler.post {
                        refreshLiveClip()
                        keyboardView?.onClipsChanged()
                    }
                }
            }
            return
        }
        val text = item.coerceToText(this)?.toString()?.trim() ?: return
        if (text.isEmpty()) return
        if (clipStore.capture(text, prefs.clipDetectInfo)) {
            refreshLiveClip()
            keyboardView?.onClipsChanged()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Cursor scrubbing on the spacebar
    // ---------------------------------------------------------------------------------------------

    fun scrubBegin() {
        val ic = currentInputConnection ?: return
        clearSwipeMode()
        val before = ic.getTextBeforeCursor(4000, 0)?.length ?: 0
        val after = ic.getTextAfterCursor(4000, 0)?.length ?: 0
        scrubIc = ic
        scrubStartPos = before
        scrubMax = before + after
        scrubLastOffset = 0
        scrubActive = true
        ic.beginBatchEdit()
    }

    /** Returns the actual cursor offset in characters from where the scrub began. */
    fun scrubMove(offsetChars: Int): Int {
        val ic = scrubIc ?: return 0
        val target = (scrubStartPos + offsetChars).coerceIn(0, scrubMax)
        val actual = target - scrubStartPos
        if (actual != scrubLastOffset) {
            val ok = ic.setSelection(target, target)
            if (!ok) {
                val diff = actual - scrubLastOffset
                val keyCode = if (diff > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
                repeat(abs(diff).coerceAtMost(24)) {
                    sendDownUpKeyEvents(keyCode)
                }
            }
            scrubLastOffset = actual
        }
        return scrubLastOffset
    }

    fun scrubEnd() {
        if (!scrubActive) return
        scrubActive = false
        scrubIc?.endBatchEdit()
        scrubIc = null
        lastKeyWasSpace = false
        val before = fetchBefore(256)
        updateAutoCapsFrom(before)
        refreshSuggestionsFrom(before)
    }

    // ---------------------------------------------------------------------------------------------
    // Settings
    // ---------------------------------------------------------------------------------------------

    fun openSettings() {
        val intent = Intent(this, SettingsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    companion object {
        private val WORD_TAIL = Regex("([A-Za-z']+)$")
        private const val SENSITIVE_CLIP_EXTRA = "android.content.extra.IS_SENSITIVE"
    }

}
