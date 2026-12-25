package com.lumen.keyboard

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatSeekBar
import androidx.appcompat.widget.AppCompatTextView

class SettingsActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var config: LumenConfig

    private lateinit var preview: ThemePreviewView
    private lateinit var themePicker: ThemePickerView
    private lateinit var accentPicker: AccentPickerView
    private lateinit var phraseList: LinearLayout
    private lateinit var phraseInput: EditText
    private lateinit var phraseHint: TextView
    private lateinit var phraseAddButton: LumenButton

    private val switches = mutableListOf<LumenSwitch>()
    private val accentSegments = mutableListOf<SegmentedView>()
    private val accentSeekBars = mutableListOf<AppCompatSeekBar>()
    private val accentTexts = mutableListOf<TextView>()
    private val accentButtons = mutableListOf<LumenButton>()
    private var radiusSeekBar: AppCompatSeekBar? = null
    private var radiusValueLabel: TextView? = null
    private val phraseRemoveButtons = mutableListOf<TextView>()
    private var contactSwitch: LumenSwitch? = null
    private var iconSwitch: LumenSwitch? = null

    private val muted = 0xFF8E98BD.toInt()
    private val body = 0xFFE8ECFF.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        config = prefs.config()
        window.statusBarColor = 0xFF080B18.toInt()
        window.navigationBarColor = 0xFF080B18.toInt()

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            background = gradientDrawable(
                intArrayOf(0xFF080B18.toInt(), 0xFF0C1024.toInt()),
                0f,
                GradientDrawable.Orientation.TL_BR
            )
            clipToPadding = false
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpInt(20f), dpInt(12f), dpInt(20f), dpInt(40f))
        }
        scroll.addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val back = AppCompatTextView(this).apply {
            text = "←"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundedDrawable(0xFF161D36.toInt(), dp(14f), 0xFF2A3358.toInt(), dp(1f))
            contentDescription = "Back"
            isClickable = true
            isFocusable = true
            setOnClickListener { finish() }
        }
        header.addView(back, LinearLayout.LayoutParams(dpInt(42f), dpInt(42f)).apply { marginEnd = dpInt(12f) })
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(textView("LUMEN KEYBOARD", 10f, config.theme.accent, LumenType.bold, 0.16f))
        titleCol.addView(textView("Theme Studio", 23f, Color.WHITE, LumenType.bold).apply {
            setPadding(0, dpInt(3f), 0, 0)
        })
        header.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        content.addView(header, matchLp(bottom = 12f))

        content.addView(
            textView(
                "Shape every tap. Changes preview live and apply the next time the keyboard opens.",
                12.3f, muted, LumenType.regular
            ).apply { setLineSpacing(dp(2f), 1f) },
            matchLp(bottom = 16f)
        )

        // Live preview
        preview = ThemePreviewView(this).apply { setConfig(config) }
        content.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpInt(166f)).apply { bottomMargin = dpInt(4f) })

        // Theme + accent
        content.addView(sectionLabel("THEME"), matchLp(top = 20f, bottom = 8f))
        val themeCard = card()
        themePicker = ThemePickerView(this).apply {
            setSelected(prefs.themeId)
            setAccent(config.theme.accent)
            onPick = { theme ->
                prefs.themeId = theme.id
                // iOS themes use the tighter iOS keycap radius by default; keep a custom radius untouched.
                if (theme.isIos) {
                    if (prefs.keyRadiusDp != 9) prefs.keyRadiusDp = 9
                } else if (prefs.keyRadiusDp == 9) {
                    prefs.keyRadiusDp = 16
                }
                radiusSeekBar?.progress = prefs.keyRadiusDp - Prefs.MIN_RADIUS
                radiusValueLabel?.text = "${prefs.keyRadiusDp} dp"
                applyConfigChange(themeChanged = true)
            }
        }
        themeCard.addView(themePicker, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpInt(164f)))
        themeCard.addView(divider(), matchLp(top = 14f, bottom = 12f))
        themeCard.addView(textView("ACCENT GLOW", 10.5f, muted, LumenType.bold, 0.12f), matchLp(bottom = 4f))
        accentPicker = AccentPickerView(this).apply {
            val base = ThemeCatalog.byId(prefs.themeId)
            configure(accentIndexFor(prefs.accentOverride), base.accent, base.accent2)
            onSelect = { index ->
                prefs.accentOverride = ThemeCatalog.accentPresets[index]
                applyConfigChange(themeChanged = true)
            }
        }
        themeCard.addView(accentPicker, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpInt(54f)))
        themeCard.addView(
            textView("Auto follows each theme. Pick a colour to make the glow your own.", 11.5f, muted, LumenType.regular),
            matchLp(top = 2f)
        )
        content.addView(themeCard, matchLp(bottom = 2f))

        // Feel / appearance
        content.addView(sectionLabel("APPEARANCE"), matchLp(top = 22f, bottom = 8f))
        val feelCard = card()
        val radiusRow = sliderRow("Corner radius", Prefs.MIN_RADIUS, Prefs.MAX_RADIUS, prefs.keyRadiusDp, defaultValue = Prefs.DEFAULT_RADIUS) { value ->
            prefs.keyRadiusDp = value
            applyConfigChange()
        }
        radiusSeekBar = radiusRow.getChildAt(1) as? AppCompatSeekBar
        radiusValueLabel = (radiusRow.getChildAt(0) as? LinearLayout)?.getChildAt(1) as? TextView
        feelCard.addView(radiusRow)
        feelCard.addView(divider(), matchLp(top = 6f, bottom = 6f))
        feelCard.addView(sliderRow("Key height", Prefs.MIN_KEY_HEIGHT, Prefs.MAX_KEY_HEIGHT, prefs.keyHeightDp, defaultValue = Prefs.DEFAULT_KEY_HEIGHT) { value ->
            prefs.keyHeightDp = value
            applyConfigChange()
        })
        feelCard.addView(divider(), matchLp(top = 6f, bottom = 6f))
        feelCard.addView(sliderRow("Key spacing", Prefs.MIN_KEY_GAP, Prefs.MAX_KEY_GAP, prefs.keyGapDp, defaultValue = Prefs.DEFAULT_KEY_GAP) { value ->
            prefs.keyGapDp = value
            applyConfigChange()
        })
        feelCard.addView(divider(), matchLp(top = 6f, bottom = 6f))
        feelCard.addView(sliderRow("Row spacing", Prefs.MIN_ROW_GAP, Prefs.MAX_ROW_GAP, prefs.rowGapDp, defaultValue = Prefs.DEFAULT_ROW_GAP) { value ->
            prefs.rowGapDp = value
            applyConfigChange()
        })
        feelCard.addView(divider(), matchLp(top = 6f, bottom = 6f))
        feelCard.addView(sliderRow("Side margin", Prefs.MIN_SIDE_MARGIN, Prefs.MAX_SIDE_MARGIN, prefs.sideMarginDp, defaultValue = Prefs.DEFAULT_SIDE_MARGIN) { value ->
            prefs.sideMarginDp = value
            applyConfigChange()
        })
        feelCard.addView(divider(), matchLp(top = 6f, bottom = 6f))
        feelCard.addView(textView("KEY FONT", 10.5f, muted, LumenType.bold, 0.12f), matchLp(bottom = 7f))
        val fontSeg = SegmentedView(this).apply {
            configure(listOf("System", "Rounded", "Serif", "Mono"), prefs.keyFont, config.theme.accent, config.theme.accent2)
            onSelect = { index ->
                prefs.keyFont = index
                applyConfigChange()
            }
        }
        accentSegments.add(fontSeg)
        feelCard.addView(fontSeg, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpInt(44f)))
        feelCard.addView(divider(), matchLp(top = 14f, bottom = 6f))
        feelCard.addView(sliderRow("Font size", Prefs.MIN_TEXT_SIZE, Prefs.MAX_TEXT_SIZE, prefs.keyTextSize, suffix = "%", defaultValue = Prefs.DEFAULT_TEXT_SIZE) { value ->
            prefs.keyTextSize = value
            applyConfigChange()
        })
        feelCard.addView(divider(), matchLp(top = 6f, bottom = 6f))
        feelCard.addView(sliderRow("Emoji size", Prefs.MIN_EMOJI_SIZE, Prefs.MAX_EMOJI_SIZE, prefs.emojiSize, suffix = "%", defaultValue = Prefs.DEFAULT_EMOJI_SIZE) { value ->
            prefs.emojiSize = value
            applyConfigChange()
        })
        feelCard.addView(divider(), matchLp(top = 6f, bottom = 6f))
        feelCard.addView(sliderRow("Hitbox padding", Prefs.MIN_HITBOX, Prefs.MAX_HITBOX, prefs.keyHitboxDp, defaultValue = Prefs.DEFAULT_HITBOX) { value ->
            prefs.keyHitboxDp = value
            applyConfigChange()
        })
        feelCard.addView(divider(), matchLp(top = 8f, bottom = 12f))

        feelCard.addView(textView("ANIMATION", 10.5f, muted, LumenType.bold, 0.12f), matchLp(bottom = 7f))
        val animationSeg = SegmentedView(this).apply {
            configure(listOf("Off", "Quick", "iOS", "Smooth"), prefs.animation, config.theme.accent, config.theme.accent2)
            onSelect = { index ->
                prefs.animation = index
                applyConfigChange()
            }
        }
        accentSegments.add(animationSeg)
        feelCard.addView(animationSeg, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpInt(44f)))
        feelCard.addView(
            textView("iOS-style: a clean fade and a subtle press. No sparks or confetti. Smooth adds gestures; Off is instant.", 11.3f, muted, LumenType.regular),
            matchLp(top = 6f)
        )

        feelCard.addView(divider(), matchLp(top = 14f, bottom = 12f))
        feelCard.addView(textView("ONE-HANDED", 10.5f, muted, LumenType.bold, 0.12f), matchLp(bottom = 7f))
        val oneHandSeg = SegmentedView(this).apply {
            configure(listOf("Center", "Left", "Right"), prefs.oneHand, config.theme.accent, config.theme.accent2)
            onSelect = { index ->
                prefs.oneHand = index
                applyConfigChange()
            }
        }
        accentSegments.add(oneHandSeg)
        feelCard.addView(oneHandSeg, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpInt(44f)))
        feelCard.addView(
            textView("The toolbar cycles Center → Left → Right when you tap the phone icon.", 11.3f, muted, LumenType.regular),
            matchLp(top = 6f)
        )
        content.addView(feelCard, matchLp(bottom = 2f))

        // Layout
        content.addView(sectionLabel("LAYOUT"), matchLp(top = 22f, bottom = 8f))
        val layoutCard = card()
        layoutCard.addView(switchRow("iOS layout", "Emoji key in the bottom row, no top bar, iPhone key order", prefs.iosLayout) {
            prefs.iosLayout = it
            applyConfigChange()
        })
        layoutCard.addView(divider())
        layoutCard.addView(switchRow("Show top bar", "Bring back the Lumen toolbar above the keys", prefs.toolbarVisible) {
            prefs.toolbarVisible = it
            applyConfigChange()
        })
        layoutCard.addView(
            textView("With the top bar off, the emoji key opens the panel tabs for Emoji, Clips, Phrases and Studio.", 11.3f, muted, LumenType.regular).apply {
                setLineSpacing(dp(2f), 1f)
            },
            matchLp(top = 8f)
        )
        content.addView(layoutCard, matchLp(bottom = 2f))

        // Keys
        content.addView(sectionLabel("KEYS"), matchLp(top = 22f, bottom = 8f))
        val keysCard = card()
        keysCard.addView(switchRow("Number row", "Keep digits above the letters — also shown in password fields", prefs.numberRow) {
            prefs.numberRow = it
            applyConfigChange()
        })
        keysCard.addView(divider())
        keysCard.addView(switchRow("Emoji key", "Show the smiley key in the bottom row", prefs.emojiKey) {
            prefs.emojiKey = it
            applyConfigChange()
        })
        keysCard.addView(divider())
        keysCard.addView(switchRow("Language switch key", "Show a globe key that switches to your next keyboard", prefs.languageSwitchKey) {
            prefs.languageSwitchKey = it
            applyConfigChange()
        })
        keysCard.addView(divider())
        keysCard.addView(switchRow("Comma key", "Show the comma shortcut next to the spacebar", prefs.commaKey) {
            prefs.commaKey = it
            applyConfigChange()
        })
        keysCard.addView(divider())
        keysCard.addView(switchRow("Period key", "Show the period shortcut next to the spacebar", prefs.periodKey) {
            prefs.periodKey = it
            applyConfigChange()
        })
        content.addView(keysCard, matchLp(bottom = 2f))

        // Key press
        content.addView(sectionLabel("KEY PRESS"), matchLp(top = 22f, bottom = 8f))
        val pressCard = card()
        pressCard.addView(switchRow("Haptic feedback", "A soft tick on every key", prefs.haptics) {
            prefs.haptics = it
            applyConfigChange()
        })
        pressCard.addView(divider(), matchLp(top = 6f, bottom = 6f))
        pressCard.addView(sliderRow("Vibration strength", Prefs.MIN_VIBRATION, Prefs.MAX_VIBRATION, prefs.hapticStrength, suffix = "%", defaultValue = Prefs.DEFAULT_VIBRATION) { value ->
            prefs.hapticStrength = value
            applyConfigChange()
        })
        pressCard.addView(divider())
        pressCard.addView(switchRow("Key sounds", "Play a click on every keypress", prefs.sound) {
            prefs.sound = it
            applyConfigChange()
        })
        pressCard.addView(divider(), matchLp(top = 6f, bottom = 6f))
        pressCard.addView(sliderRow("Sound volume", Prefs.MIN_VOLUME, Prefs.MAX_VOLUME, prefs.soundVolume, suffix = "%", defaultValue = Prefs.DEFAULT_VOLUME) { value ->
            prefs.soundVolume = value
            applyConfigChange()
        })
        pressCard.addView(divider(), matchLp(top = 6f, bottom = 6f))
        pressCard.addView(textView("SOUND STYLE", 10.5f, muted, LumenType.bold, 0.12f), matchLp(bottom = 7f))
        val soundSeg = SegmentedView(this).apply {
            configure(listOf("System", "iOS click"), prefs.soundStyle, config.theme.accent, config.theme.accent2)
            onSelect = { index ->
                prefs.soundStyle = index
                applyConfigChange()
            }
        }
        accentSegments.add(soundSeg)
        pressCard.addView(soundSeg, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpInt(44f)))
        pressCard.addView(
            textView("iOS click uses real iPhone recordings — a bright tick for letters, a deeper thock for space, and a soft click for the function keys. Sounds the same on every phone.", 11.3f, muted, LumenType.regular).apply {
                setLineSpacing(dp(2f), 1f)
            },
            matchLp(top = 6f)
        )
        val testSoundButton = LumenButton(this).apply {
            text = "Test sound"
            styleButton(false, config.theme.accent, config.theme.accent2)
        }
        testSoundButton.setOnClickListener {
            val tester = KeySoundPlayer(this@SettingsActivity)
            val volume = prefs.soundVolume / 100f
            tester.play(ClickKind.LETTER, volume)
            tester.play(ClickKind.SPACE, volume)
            tester.play(ClickKind.SPECIAL, volume)
            testSoundButton.postDelayed({ tester.release() }, 600L)
        }
        accentButtons.add(testSoundButton)
        pressCard.addView(testSoundButton, matchLp(top = 10f))
        pressCard.addView(divider(), matchLp(top = 10f))
        pressCard.addView(switchRow("Key pop-ups", "Magnified preview above the pressed key", prefs.popups) {
            prefs.popups = it
            applyConfigChange()
        })
        pressCard.addView(divider(), matchLp(top = 6f, bottom = 6f))
        pressCard.addView(sliderRow("Long-press delay", Prefs.MIN_LONG_PRESS_MS, Prefs.MAX_LONG_PRESS_MS, prefs.longPressMs, suffix = " ms", defaultValue = Prefs.DEFAULT_LONG_PRESS_MS) { value ->
            prefs.longPressMs = value
            applyConfigChange()
        })
        pressCard.addView(
            textView("How long to hold a key before accented letters and alternate symbols appear. Default 300 ms.", 11.3f, muted, LumenType.regular),
            matchLp(top = 4f)
        )
        pressCard.addView(divider())
        val iconRow = switchRow("Alternate app icon", "Switch the launcher icon between the default gem and a minimal keyboard mark", prefs.altAppIcon) { checked ->
            if (AppIconSwitcher.apply(this, checked)) {
                prefs.altAppIcon = checked
                Toast.makeText(
                    this,
                    if (checked) "Icon changed — your launcher may take a few seconds to update" else "Default icon restored",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                iconSwitch?.setCheckedSilent(!checked)
                Toast.makeText(this, "Could not change the icon on this device", Toast.LENGTH_SHORT).show()
            }
        }
        iconSwitch = switches.lastOrNull()
        pressCard.addView(iconRow)
        content.addView(pressCard, matchLp(bottom = 2f))

        // Typing behaviour
        content.addView(sectionLabel("TYPING"), matchLp(top = 22f, bottom = 8f))
        val typingCard = card()
        typingCard.addView(switchRow("Swipe typing", "Slide across letters to type a whole word", prefs.swipeTyping) {
            prefs.swipeTyping = it
            applyConfigChange()
        })
        typingCard.addView(divider())
        typingCard.addView(switchRow("Auto-capitalize", "Start sentences with a capital letter", prefs.autoCaps) {
            prefs.autoCaps = it
            applyConfigChange()
        })
        typingCard.addView(divider())
        typingCard.addView(switchRow("Incognito mode", "Pause learning, WPM stats and clipboard capture", prefs.incognito) {
            prefs.incognito = it
            applyConfigChange()
        })
        content.addView(typingCard, matchLp(bottom = 2f))

        // Corrections
        content.addView(sectionLabel("CORRECTIONS"), matchLp(top = 22f, bottom = 8f))
        val correctionsCard = card()
        correctionsCard.addView(switchRow("Auto-correction", "Fix small typos when you finish a word", prefs.autoCorrect) {
            prefs.autoCorrect = it
            applyConfigChange()
        })
        correctionsCard.addView(divider())
        correctionsCard.addView(switchRow("Spell check", "Show spelling fixes in the suggestion strip", prefs.spellCheck) {
            prefs.spellCheck = it
            applyConfigChange()
        })
        correctionsCard.addView(divider())
        correctionsCard.addView(switchRow("Grammar check", "Fix repeated words, a lone \"i\" and stray spaces before punctuation", prefs.grammarCheck) {
            prefs.grammarCheck = it
            applyConfigChange()
        })
        correctionsCard.addView(divider())
        correctionsCard.addView(switchRow("Offensive word filter", "Hide swear words from suggestions and mask them when typed", prefs.offensiveFilter) {
            prefs.offensiveFilter = it
            applyConfigChange()
        })
        content.addView(correctionsCard, matchLp(bottom = 2f))

        // Suggestions
        content.addView(sectionLabel("SUGGESTIONS"), matchLp(top = 22f, bottom = 8f))
        val suggestCard = card()
        suggestCard.addView(switchRow("Suggestion strip", "Show three suggestions above the keys", prefs.suggestions) {
            prefs.suggestions = it
            applyConfigChange()
        })
        suggestCard.addView(divider())
        suggestCard.addView(switchRow("Word suggestions", "Finish the word you are typing", prefs.wordSuggestions) {
            prefs.wordSuggestions = it
            applyConfigChange()
        })
        suggestCard.addView(divider())
        suggestCard.addView(switchRow("Next-word suggestions", "Predict the next word before you type it", prefs.nextWordSuggestions) {
            prefs.nextWordSuggestions = it
            applyConfigChange()
        })
        suggestCard.addView(divider())
        val contactRow = switchRow(
            "Contact suggestions",
            "Suggest contact names as you type. Contacts are read on this device only and never saved or uploaded.",
            prefs.contactSuggestions
        ) { checked ->
            if (!checked) {
                prefs.contactSuggestions = false
                applyConfigChange()
            } else if (ContactReader.hasPermission(this)) {
                prefs.contactSuggestions = true
                applyConfigChange()
            } else {
                // Ask first. The switch is turned on only after permission is granted.
                requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), REQUEST_CONTACTS)
            }
        }
        contactSwitch = switches.lastOrNull()
        suggestCard.addView(contactRow)
        content.addView(suggestCard, matchLp(bottom = 2f))

        // Shortcuts
        content.addView(sectionLabel("SHORTCUTS"), matchLp(top = 22f, bottom = 8f))
        val shortcutsCard = card()
        shortcutsCard.addView(switchRow("Double-space period", "Tap space twice to end a sentence", prefs.doubleSpacePeriod) {
            prefs.doubleSpacePeriod = it
            applyConfigChange()
        })
        shortcutsCard.addView(divider())
        shortcutsCard.addView(switchRow("Auto-space after punctuation", "Add a space automatically after . ! ? , ; :", prefs.autoSpaceAfterPunctuation) {
            prefs.autoSpaceAfterPunctuation = it
            applyConfigChange()
        })
        shortcutsCard.addView(divider())
        shortcutsCard.addView(switchRow("Return to letters after apostrophe", "Typing ' on the symbol page jumps back to the letters", prefs.returnToLettersAfterApostrophe) {
            prefs.returnToLettersAfterApostrophe = it
            applyConfigChange()
        })
        shortcutsCard.addView(divider())
        shortcutsCard.addView(switchRow("Long-press for numbers & symbols", "Hold a letter to see its digit or symbol", prefs.longPressSymbols) {
            prefs.longPressSymbols = it
            applyConfigChange()
        })
        shortcutsCard.addView(divider())
        shortcutsCard.addView(switchRow("Flick down for symbols", "Swipe down on a letter to type its digit or symbol", prefs.flickDownSymbols) {
            prefs.flickDownSymbols = it
            applyConfigChange()
        })
        shortcutsCard.addView(divider())
        shortcutsCard.addView(sliderRow("Flick sensitivity", Prefs.MIN_FLICK, Prefs.MAX_FLICK, prefs.flickSensitivity, defaultValue = Prefs.DEFAULT_FLICK) { value ->
            prefs.flickSensitivity = value
            applyConfigChange()
        })
        shortcutsCard.addView(
            textView("Higher sensitivity means a shorter downward swipe is enough.", 11.3f, muted, LumenType.regular),
            matchLp(top = 4f)
        )
        content.addView(shortcutsCard, matchLp(bottom = 2f))

        // Clipboard
        content.addView(sectionLabel("CLIPBOARD"), matchLp(top = 22f, bottom = 8f))
        val clipCard = card()
        clipCard.addView(switchRow("Clipboard history", "Keep recent copies in the Clip Vault on this device", prefs.clipHistory) {
            prefs.clipHistory = it
            applyConfigChange()
        })
        clipCard.addView(divider(), matchLp(top = 6f, bottom = 6f))
        clipCard.addView(sliderRow(
            "History expiry",
            Prefs.MIN_CLIP_EXPIRY,
            Prefs.MAX_CLIP_EXPIRY,
            prefs.clipExpiryMinutes,
            defaultValue = Prefs.DEFAULT_CLIP_EXPIRY,
            format = { if (it >= 60 && it % 60 == 0) "${it / 60} h" else "$it min" }
        ) { value ->
            prefs.clipExpiryMinutes = value
            applyConfigChange()
        })
        clipCard.addView(
            textView("Unpinned clips older than this disappear. Pinned clips are always kept.", 11.3f, muted, LumenType.regular),
            matchLp(top = 4f)
        )
        clipCard.addView(divider())
        clipCard.addView(switchRow("Recent clips in suggestion bar", "Offer the text or image you copied last", prefs.clipSuggestions) {
            prefs.clipSuggestions = it
            applyConfigChange()
        })
        clipCard.addView(divider())
        clipCard.addView(switchRow("Detect phone numbers & addresses", "Show icons for copied numbers, addresses, links and emails", prefs.clipDetectInfo) {
            prefs.clipDetectInfo = it
            applyConfigChange()
        })
        clipCard.addView(divider())
        clipCard.addView(switchRow("Recent screenshots", "Keep screenshots you copy in the Clip Vault", prefs.clipScreenshots) {
            prefs.clipScreenshots = it
            applyConfigChange()
        })
        clipCard.addView(
            textView("Password fields and sensitive clips are never saved. Incognito mode pauses clipboard capture.", 11.3f, muted, LumenType.regular).apply {
                setLineSpacing(dp(2f), 1f)
            },
            matchLp(top = 8f)
        )
        content.addView(clipCard, matchLp(bottom = 2f))

        // Phrase deck
        content.addView(sectionLabel("PHRASE DECK"), matchLp(top = 22f, bottom = 8f))
        val phraseCard = card()
        phraseCard.addView(
            textView("Quick replies for the lightning panel. Add up to 8 short phrases.", 12f, muted, LumenType.regular).apply {
                setLineSpacing(dp(2f), 1f)
            },
            matchLp(bottom = 12f)
        )
        phraseList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        phraseCard.addView(phraseList, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        phraseHint = textView("", 11.5f, config.theme.accent, LumenType.medium).apply {
            setPadding(0, dpInt(2f), 0, dpInt(10f))
        }
        accentTexts.add(phraseHint)
        phraseCard.addView(phraseHint)

        val addRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        phraseInput = EditText(this).apply {
            background = roundedDrawable(0xFF0B1022.toInt(), dp(14f), 0xFF2A3358.toInt(), dp(1f))
            setTextColor(0xFFF4F6FF.toInt())
            setHintTextColor(0xFF69739A.toInt())
            hint = "Add a phrase…"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = LumenType.regular
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_DONE
            maxLines = 1
            setSingleLine(true)
            setPadding(dpInt(13f), dpInt(11f), dpInt(13f), dpInt(11f))
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    addPhrase()
                    true
                } else {
                    false
                }
            }
        }
        addRow.addView(phraseInput, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dpInt(8f) })
        phraseAddButton = LumenButton(this).apply {
            text = "Add"
            styleButton(true, config.theme.accent, config.theme.accent2)
            minHeight = dpInt(44f)
            setPadding(dpInt(18f), dpInt(11f), dpInt(18f), dpInt(11f))
            setOnClickListener { addPhrase() }
        }
        accentButtons.add(phraseAddButton)
        addRow.addView(phraseAddButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        phraseCard.addView(addRow, matchLp(top = 2f))
        content.addView(phraseCard, matchLp(bottom = 2f))

        // Debug
        content.addView(sectionLabel("DEBUG"), matchLp(top = 22f, bottom = 8f))
        val debugCard = card()
        debugCard.addView(switchRow("Touch debug overlay", "Show finger touch points and the keys registered on the keyboard", prefs.debugOverlay) {
            prefs.debugOverlay = it
            applyConfigChange()
        })
        content.addView(debugCard, matchLp(bottom = 2f))

        // About
        content.addView(sectionLabel("ABOUT"), matchLp(top = 22f, bottom = 8f))
        val aboutCard = card()
        aboutCard.addView(textView("Lumen Keyboard  ·  v${BuildInfo.VERSION_NAME}", 15f, Color.WHITE, LumenType.bold))
        aboutCard.addView(
            textView("A local-first keyboard. No internet permission, no analytics, no account. Your typing, clips, contacts and phrases stay on this device.", 12f, muted, LumenType.regular).apply {
                setLineSpacing(dp(2f), 1f)
                setPadding(0, dpInt(6f), 0, 0)
            }
        )
        aboutCard.addView(divider(), matchLp(top = 14f, bottom = 12f))
        val clearVault = LumenButton(this).apply {
            text = "Clear Clip Vault"
            styleButton(false, config.theme.accent, config.theme.accent2)
            setOnClickListener {
                ClipboardStore(this@SettingsActivity).clear()
                Toast.makeText(this@SettingsActivity, "Clip Vault cleared", Toast.LENGTH_SHORT).show()
            }
        }
        aboutCard.addView(clearVault, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val reset = LumenButton(this).apply {
            text = "Reset customization"
            setDangerStyle(0xFFFF6B81.toInt())
            setOnClickListener { confirmReset() }
        }
        aboutCard.addView(reset, matchLp(top = 10f))
        content.addView(aboutCard, matchLp(bottom = 2f))

        content.addView(
            textView("Made to feel like yours.", 11.5f, 0xFF6F789B.toInt(), LumenType.regular).apply {
                gravity = Gravity.CENTER
            },
            matchLp(top = 24f)
        )

        rebuildPhraseList()
        applyAccentColors()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_CONTACTS) return
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        prefs.contactSuggestions = granted
        contactSwitch?.setCheckedSilent(granted)
        applyConfigChange()
        Toast.makeText(
            this,
            if (granted) "Contact suggestions turned on" else "Permission denied — contact suggestions stay off",
            Toast.LENGTH_SHORT
        ).show()
    }

    // ---------------------------------------------------------------------------------------------
    // State helpers
    // ---------------------------------------------------------------------------------------------

    private fun accentIndexFor(override: Int): Int {
        val idx = ThemeCatalog.accentPresets.indexOf(override)
        return if (idx >= 0) idx else 0
    }

    private fun applyConfigChange(themeChanged: Boolean = false) {
        config = prefs.config()
        preview.setConfig(config)
        if (themeChanged) {
            themePicker.setSelected(prefs.themeId)
            themePicker.setAccent(config.theme.accent)
            val base = ThemeCatalog.byId(prefs.themeId)
            accentPicker.configure(accentIndexFor(prefs.accentOverride), base.accent, base.accent2)
            applyAccentColors()
        }
    }

    private fun applyAccentColors() {
        val a = config.theme.accent
        val a2 = config.theme.accent2
        for (sw in switches) sw.setColors(a, a2)
        for (seg in accentSegments) seg.setColors(a, a2)
        for (sb in accentSeekBars) styleSeekBar(sb, a)
        for (tv in accentTexts) tv.setTextColor(a)
        for (btn in accentButtons) btn.styleButton(true, a, a2)
        for (tv in phraseRemoveButtons) tv.setTextColor(a)
    }

    private fun styleSeekBar(seek: AppCompatSeekBar, accent: Int = config.theme.accent) {
        seek.progressTintList = ColorStateList.valueOf(accent)
        seek.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        seek.progressBackgroundTintList = ColorStateList.valueOf(0xFF2A3152.toInt())
    }

    // ---------------------------------------------------------------------------------------------
    // Phrase deck
    // ---------------------------------------------------------------------------------------------

    private fun addPhrase() {
        val raw = phraseInput.text.toString().trim().replace("\n", " ")
        if (raw.isEmpty()) return
        if (prefs.phrases.size >= Prefs.MAX_PHRASES) {
            phraseHint.text = "Deck is full — remove a phrase first."
            return
        }
        if (raw.length > 36) {
            phraseHint.text = "Keep phrases to 36 characters or fewer."
            return
        }
        val list = prefs.phrases.toMutableList()
        list.add(raw)
        prefs.phrases = list
        phraseInput.setText("")
        applyConfigChange()
        rebuildPhraseList()
    }

    private fun removePhrase(index: Int) {
        val list = prefs.phrases.toMutableList()
        if (index !in list.indices) return
        list.removeAt(index)
        prefs.phrases = list
        applyConfigChange()
        rebuildPhraseList()
    }

    private fun rebuildPhraseList() {
        phraseList.removeAllViews()
        phraseRemoveButtons.clear()
        val phrases = prefs.phrases
        for ((i, phrase) in phrases.withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedDrawable(0xFF0B1022.toInt(), dp(12f), 0xFF202843.toInt(), dp(1f))
                setPadding(dpInt(12f), dpInt(6f), dpInt(4f), dpInt(6f))
            }
            val tv = TextView(this).apply {
                text = phrase
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.2f)
                setTextColor(body)
                typeface = LumenType.regular
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            row.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val remove = TextView(this).apply {
                text = "×"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setTextColor(config.theme.accent)
                gravity = Gravity.CENTER
                includeFontPadding = false
                setPadding(dpInt(11f), 0, dpInt(11f), dpInt(2f))
                contentDescription = "Remove ${phrase}"
                isClickable = true
                isFocusable = true
                setOnClickListener { removePhrase(i) }
            }
            phraseRemoveButtons.add(remove)
            row.addView(remove, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            phraseList.addView(row, matchLp(bottom = 6f))
        }
        phraseHint.text = if (phrases.isEmpty()) {
            "No phrases yet — add your first quick reply."
        } else {
            "${phrases.size} of ${Prefs.MAX_PHRASES} slots used"
        }
        val canAdd = phrases.size < Prefs.MAX_PHRASES
        phraseAddButton.isEnabled = canAdd
        phraseAddButton.alpha = if (canAdd) 1f else 0.45f
    }

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setTitle("Reset customization?")
            .setMessage("Themes, layout, toggles, corrections and the Phrase Deck return to defaults. Your Clip Vault is kept.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Reset") { _, _ ->
                prefs.reset()
                recreate()
            }
            .show()
    }

    // ---------------------------------------------------------------------------------------------
    // View builders
    // ---------------------------------------------------------------------------------------------

    private fun sectionLabel(text: String): TextView = textView(text, 10.5f, config.theme.accent, LumenType.bold, 0.16f).also {
        accentTexts.add(it)
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedDrawable(0xFF10152B.toInt(), dp(22f), 0xFF1F2744.toInt(), dp(1f))
        setPadding(dpInt(16f), dpInt(16f), dpInt(16f), dpInt(16f))
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(0xFF1D2440.toInt())
    }.also { view ->
        view.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
            topMargin = dpInt(10f)
            bottomMargin = dpInt(10f)
        }
    }

    /**
     * Slider row with title, live value, and a "Use default" button when [defaultValue] is
     * given. [format] controls how the value label is rendered.
     */
    private fun sliderRow(
        title: String,
        min: Int,
        max: Int,
        value: Int,
        suffix: String = "dp",
        defaultValue: Int? = null,
        format: ((Int) -> String)? = null,
        onChange: (Int) -> Unit
    ): LinearLayout {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dpInt(2f), 0, dpInt(2f))
        }
        val render: (Int) -> String = { v -> format?.invoke(v) ?: "$v $suffix" }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(textView(title, 14f, Color.WHITE, LumenType.medium), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val valueLabel = textView(render(value), 12.5f, config.theme.accent, LumenType.medium)
        accentTexts.add(valueLabel)
        head.addView(valueLabel)
        wrapper.addView(head)

        val seek = AppCompatSeekBar(this).apply {
            this.max = max - min
            progress = (value - min).coerceIn(0, max - min)
            contentDescription = title
            splitTrack = false
        }
        styleSeekBar(seek)
        if (defaultValue != null) {
            val reset = TextView(this).apply {
                text = "Use default"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(config.theme.accent)
                typeface = LumenType.medium
                setPadding(dpInt(10f), dpInt(2f), 0, dpInt(2f))
                contentDescription = "Use default $title"
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    val target = defaultValue.coerceIn(min, max)
                    seek.progress = target - min
                    valueLabel.text = render(target)
                    onChange(target)
                }
            }
            accentTexts.add(reset)
            head.addView(reset)
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val current = min + progress
                valueLabel.text = render(current)
                if (fromUser) onChange(current)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        accentSeekBars.add(seek)
        wrapper.addView(seek, matchLp(top = 2f))
        return wrapper
    }

    private fun switchRow(title: String, subtitle: String, checked: Boolean, onToggle: (Boolean) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dpInt(8f), 0, dpInt(8f))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(textView(title, 14f, Color.WHITE, LumenType.medium))
        col.addView(
            textView(subtitle, 11.5f, muted, LumenType.regular).apply {
                setLineSpacing(dp(1.5f), 1f)
                setPadding(0, dpInt(3f), 0, 0)
            }
        )
        row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dpInt(12f) })
        val sw = LumenSwitch(this).apply {
            setCheckedSilent(checked)
            setColors(config.theme.accent, config.theme.accent2)
            this.onChange = { value -> onToggle(value) }
        }
        switches.add(sw)
        row.addView(sw, LinearLayout.LayoutParams(dpInt(50f), dpInt(30f)))
        return row
    }

    private fun textView(text: String, sizeSp: Float, color: Int, typeface: android.graphics.Typeface, letterSpacing: Float = 0f): TextView =
        TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            this.typeface = typeface
            this.letterSpacing = letterSpacing
            includeFontPadding = false
        }

    private fun matchLp(top: Float = 0f, bottom: Float = 0f): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dpInt(top)
            bottomMargin = dpInt(bottom)
        }

    companion object {
        private const val REQUEST_CONTACTS = 4201
    }
}
