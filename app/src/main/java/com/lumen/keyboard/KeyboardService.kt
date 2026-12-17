package com.lumen.keyboard

import android.content.ClipboardManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.inputmethodservice.InputMethodService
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
    private var clipboardManager: ClipboardManager? = null

    var shiftState: ShiftState = ShiftState.OFF
        private set

    var suggestions: List<String> = emptyList()
        private set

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
    }

    override fun onCreateInputView(): View {
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.TRANSPARENT)
        val view = KeyboardView(this, this)
        keyboardView = view
        val target = KeyboardView.requiredHeightPx(this, prefs.config())
        root.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, target))
        rootView = root
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        lastKeyWasSpace = false
        lastSpaceTap = 0L
        shiftState = ShiftState.OFF
        keyboardView?.reloadConfig(resetMode = true)
        applyKeyboardHeight()
        keyboardView?.setEnterLabel(Layouts.enterLabel(info))
        updateAutoCaps()
        refreshSuggestions()
    }

    override fun onWindowShown() {
        super.onWindowShown()
        applyKeyboardHeight()
        keyboardView?.onShown()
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
        applyKeyboardHeight()
        keyboardView?.reloadConfig(resetMode = false)
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onDestroy() {
        clipboardManager?.removePrimaryClipChangedListener(this)
        scrubEnd()
        super.onDestroy()
    }

    private fun applyKeyboardHeight() {
        val view = keyboardView ?: return
        val target = KeyboardView.requiredHeightPx(this, prefs.config())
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

    private fun updateAutoCaps() {
        if (!prefs.autoCaps) {
            if (shiftState == ShiftState.AUTO) shiftState = ShiftState.OFF
            return
        }
        if (shiftState == ShiftState.LOCKED || shiftState == ShiftState.ONCE) return
        val before = currentInputConnection?.getTextBeforeCursor(256, 0)?.toString() ?: ""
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
            KeyType.SPACER -> Unit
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
        if (shiftState != ShiftState.LOCKED) {
            shiftState = ShiftState.OFF
            updateAutoCaps()
        }
        refreshSuggestions()
    }

    fun onSpace() {
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()

        // Double-tap space inserts a period and a space, then re-arms auto caps.
        if (prefs.doubleSpacePeriod && lastKeyWasSpace && now - lastSpaceTap < 470L) {
            val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: ""
            if (before.endsWith(" ")) {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
                lastKeyWasSpace = false
                lastSpaceTap = 0L
                shiftState = ShiftState.OFF
                updateAutoCaps()
                refreshSuggestions()
                return
            }
        }

        learnWordBeforeCursor()
        ic.commitText(" ", 1)
        lastKeyWasSpace = true
        lastSpaceTap = now
        if (shiftState == ShiftState.ONCE) shiftState = ShiftState.OFF
        updateAutoCaps()
        refreshSuggestions()
    }

    fun onBackspace() {
        val ic = currentInputConnection ?: return
        val handled = ic.deleteSurroundingTextInCodePoints(1, 0)
        if (!handled) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
        lastKeyWasSpace = false
        if (shiftState == ShiftState.ONCE) shiftState = ShiftState.OFF
        updateAutoCaps()
        refreshSuggestions()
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
        if (!noAction && !multiline && isAction) {
            handled = ic.performEditorAction(action)
        }
        if (!handled) {
            ic.commitText("\n", 1)
        }
        lastKeyWasSpace = false
        if (shiftState == ShiftState.ONCE) shiftState = ShiftState.OFF
        updateAutoCaps()
        refreshSuggestions()
    }

    private fun learnWordBeforeCursor() {
        if (prefs.incognito) return
        val before = currentInputConnection?.getTextBeforeCursor(64, 0)?.toString() ?: return
        val match = Regex("([A-Za-z']{3,})$").find(before) ?: return
        prefs.addUserWord(match.groupValues[1])
    }

    // ---------------------------------------------------------------------------------------------
    // Suggestions
    // ---------------------------------------------------------------------------------------------

    fun refreshSuggestions() {
        if (!prefs.suggestions) {
            suggestions = emptyList()
            keyboardView?.onSuggestionsChanged()
            return
        }
        val before = currentInputConnection?.getTextBeforeCursor(96, 0)?.toString() ?: ""
        val context = SuggestionEngine.context(before)
        val userWords = if (prefs.incognito) emptyList() else prefs.userWords()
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
        val before = ic.getTextBeforeCursor(96, 0)?.toString() ?: ""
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
        updateAutoCaps()
        refreshSuggestions()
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
        updateAutoCaps()
        refreshSuggestions()
    }

    fun commitPhrase(phrase: String) {
        val ic = currentInputConnection ?: return
        val out = if (phrase.endsWith(" ")) phrase else "$phrase "
        ic.commitText(out, 1)
        lastKeyWasSpace = false
        if (shiftState == ShiftState.ONCE) shiftState = ShiftState.OFF
        updateAutoCaps()
        refreshSuggestions()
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
        updateAutoCaps()
        refreshSuggestions()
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
}
