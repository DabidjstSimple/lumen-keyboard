package com.lumen.keyboard

import android.content.ClipboardManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.WindowInsets
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.FrameLayout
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

    var shiftState: ShiftState = ShiftState.OFF
        private set

    var suggestions: List<String> = emptyList()
        private set

    /** Per-app adaptive state, refreshed whenever an input field takes focus. */
    var appProfile: AppProfile = AppProfile.GENERAL
        private set
    var quickKeys: List<String> = emptyList()
        private set
    private var forceSend = false

    /** Everything shown in the suggestion strip: app quick keys first, then word suggestions. */
    fun stripItems(): List<String> = (quickKeys + suggestions).take(3)

    fun applyStripItem(index: Int) {
        if (index < quickKeys.size) {
            val text = quickKeys.getOrNull(index) ?: return
            currentInputConnection?.commitText(text, 1)
            lastKeyWasSpace = false
        } else {
            applySuggestion(index - quickKeys.size)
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

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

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
        if (prefs.soundStyle == 1) {
            val player = soundPlayer ?: KeySoundPlayer(this).also { soundPlayer = it }
            player.play(kind)
        } else {
            audioManager?.playSoundEffect(
                when (kind) {
                    ClickKind.SPECIAL -> AudioManager.FX_KEYPRESS_DELETE
                    else -> AudioManager.FX_KEY_CLICK
                },
                0.5f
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
            KeyType.EMOJI, KeyType.SPACER -> Unit
        }
    }

    private fun commitCharacter(output: String) {
        val ic = currentInputConnection ?: return
        val text = if (output.length == 1 && output[0].isLetter() && isShiftActive()) {
            output.uppercase()
        } else {
            output
        }
        ic.commitText(text, 1)
        lastKeyWasSpace = false
        val wasLocked = shiftState == ShiftState.LOCKED
        if (!wasLocked) shiftState = ShiftState.OFF
        val before = fetchBefore(256)
        if (!wasLocked) updateAutoCapsFrom(before)
        refreshSuggestionsFrom(before)
    }

    fun onSpace() {
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        val before = fetchBefore(96)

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
     * Commit a swipe path as a single word. The first letter was already typed on touch-down,
     * so delete it, resolve the full path, and commit the word with a trailing space.
     */
    fun commitSwipe(path: String) {
        val ic = currentInputConnection ?: return
        val userWords = if (prefs.incognito || appProfile.disableLearning) emptyList() else prefs.userWords()
        val word = SuggestionEngine.resolveSwipe(path, userWords)
        ic.deleteSurroundingTextInCodePoints(1, 0)
        val shown = if (isShiftActive()) word.replaceFirstChar { it.uppercase() } else word
        ic.commitText("$shown ", 1)
        lastKeyWasSpace = true
        lastSpaceTap = SystemClock.uptimeMillis()
        if (shiftState == ShiftState.ONCE) shiftState = ShiftState.OFF
        if (!appProfile.disableLearning && word.length > 1) prefs.addUserWord(word)
        val after = fetchBefore(256)
        updateAutoCapsFrom(after)
        refreshSuggestionsFrom(after)
    }

    /** Replaces the character just committed on key-down with a long-press variant. */
    fun replaceLastCharacter(variant: String) {
        val ic = currentInputConnection ?: return
        ic.deleteSurroundingTextInCodePoints(1, 0)
        ic.commitText(variant, 1)
        lastKeyWasSpace = false
        val after = fetchBefore(256)
        updateAutoCapsFrom(after)
        refreshSuggestionsFrom(after)
    }

    fun onBackspace() {
        val ic = currentInputConnection ?: return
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
        if (!prefs.suggestions) {
            suggestions = emptyList()
            keyboardView?.onSuggestionsChanged()
            return
        }
        val context = SuggestionEngine.context(before.takeLast(96))
        val userWords = if (prefs.incognito || appProfile.disableLearning) emptyList() else prefs.userWords()
        suggestions = SuggestionEngine.suggest(
            prefixRaw = context.prefix,
            previousRaw = context.previous,
            userWords = userWords,
            capitalize = isShiftActive()
        )
        keyboardView?.onSuggestionsChanged()
    }

    fun applySuggestion(index: Int) {
        val word = suggestions.getOrNull(index) ?: return
        val ic = currentInputConnection ?: return
        val before = fetchBefore(96)
        val context = SuggestionEngine.context(before)
        if (context.prefix.isNotEmpty()) {
            ic.deleteSurroundingText(context.prefix.length, 0)
        }
        ic.commitText("$word ", 1)
        if (!prefs.incognito) prefs.addUserWord(word)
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
        lastKeyWasSpace = false
        refreshSuggestions()
    }

    fun commitClip(text: String) {
        val ic = currentInputConnection ?: return
        ic.commitText(text, 1)
        lastKeyWasSpace = false
        if (shiftState == ShiftState.ONCE) shiftState = ShiftState.OFF
        val before = fetchBefore(256)
        updateAutoCapsFrom(before)
        refreshSuggestionsFrom(before)
    }

    fun commitPhrase(phrase: String) {
        val ic = currentInputConnection ?: return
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
        keyboardView?.onClipsChanged()
    }

    fun removeClip(clip: Clip) {
        clipStore.remove(clip)
        keyboardView?.onClipsChanged()
    }

    override fun onPrimaryClipChanged() {
        if (prefs.incognito) return
        val manager = clipboardManager ?: return
        val clip = manager.primaryClip ?: return
        if (clip.itemCount == 0) return
        val text = clip.getItemAt(0).coerceToText(this)?.toString()?.trim() ?: return
        if (text.isEmpty()) return
        if (clipStore.capture(text)) {
            keyboardView?.onClipsChanged()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Cursor scrubbing on the spacebar
    // ---------------------------------------------------------------------------------------------

    fun scrubBegin() {
        val ic = currentInputConnection ?: return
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
        private val WORD_TAIL = Regex("([A-Za-z']{3,})$")
    }

}
