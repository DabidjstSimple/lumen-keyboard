package com.lumen.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * The entire keyboard is drawn on one hardware-accelerated canvas so that every key,
 * panel, glow and particle can share the same animation clock.
 */
class KeyboardView(context: Context, private val service: KeyboardService) : View(context) {

    enum class Panel { EMOJI, CLIP, PHRASE }

    private data class LaidKey(val key: Key, val rect: RectF, val index: Int, val row: Int) {
        /** Pre-computed case variants so drawing never allocates strings. */
        val lower: String =
            if (key.label.length == 1 && key.label[0].isLetter()) key.label.lowercase() else key.label
        val upper: String =
            if (key.label.length == 1 && key.label[0].isLetter()) key.label.uppercase() else key.label
    }
    private data class PressAnim(val downTime: Long, val downX: Float, val downY: Float, var upTime: Long = 0L)
    private data class ToolBtn(val id: String, val rect: RectF)
    private data class ClipHit(val card: RectF, val pin: RectF, val delete: RectF, val clip: Clip)
    private data class TrailPoint(val x: Float, val y: Float, val time: Long)
    private data class Particle(
        val x: Float,
        val y: Float,
        val vx: Float,
        val vy: Float,
        val born: Long,
        val life: Long,
        val size: Float,
        val color: Int
    )
    private data class Shock(val cx: Float, val cy: Float, val born: Long, val maxR: Float, val color: Int)

    private val prefs = Prefs(context)
    private var config: LumenConfig = prefs.config()
    private var theme: LumenTheme = config.theme

    private var enterLabel: String = "ENTER"
    private var appProfile: AppProfile = AppProfile.GENERAL
    private var symbols: Boolean = false
    /** 0 = numbers + common symbols, 1 = the second slide of extra symbols. */
    private var symbolPage: Int = 0
    private var panel: Panel? = null
    private var visible: Boolean = false
    private var openTime: Long = 0L
    private var modeChangeTime: Long = 0L
    private var themeChangeTime: Long = 0L
    private var suggestionsTime: Long = 0L
    private var lastInteraction: Long = 0L
    private var suggestionFlashIndex: Int = -1
    private var suggestionFlashTime: Long = 0L
    private var flow: Float = 0f
    private val keyTimes = ArrayDeque<Long>()
    private var wpmShown: Int = 0

    // Geometry
    private var contentLeft = 0f
    private var contentWidth = 0f
    private val toolbarRect = RectF()
    private val stripRect = RectF()
    private var rowsTop = 0f
    private var rowH = 0f
    private var stripVisible = false
    private val panelRect = RectF()
    private val barRect = RectF()
    private val emojiGridRect = RectF()
    private val flowChipRect = RectF()
    private val toolButtons = mutableListOf<ToolBtn>()
    private val panelTabs = mutableListOf<ToolBtn>()
    private val panelTabsRect = RectF()
    private val suggestionRects = mutableListOf<RectF>()
    private val laidKeys = mutableListOf<LaidKey>()
    private val barKeys = mutableListOf<LaidKey>()
    private val clipHits = mutableListOf<ClipHit>()
    private val phraseRects = mutableListOf<RectF>()
    private val tmpRect = RectF()
    private val tmpRect2 = RectF()

    private enum class PKind { NONE, KEY, TOOL, TAB, SUGGESTION, EMOJI_TAB, EMOJI, CLIP, PHRASE }

    /**
     * All gesture state for one finger, tracked strictly by pointer ID. Two thumbs never share
     * a target, a swipe path, a long-press timer or a visual press.
     */
    private inner class Pointer(val id: Int, val downX: Float, val downY: Float, val downTime: Long) {
        var x = downX
        var y = downY
        var moved = 0f
        var kind = PKind.NONE
        var key: LaidKey? = null
        var toolId: String? = null
        var suggestionIndex = -1
        var emojiTab = -1
        var emojiIndex = -1
        var clip: ClipHit? = null
        var phraseIndex = -1
        /** True once this pointer can no longer fire a new action. */
        var done = false
        var swipeEligible = false
        var swipeStarted = false
        val swipe = StringBuilder()
        var lastSwipeKeyId = ""
        var variantActive = false
        var variantChars = ""
        var variantBaseIndex = 0
        var variantSelected = 0
        var variantLk: LaidKey? = null
        var variantStart = 0L
        var scrubbing = false
        var spacePending = false
        var backspaceRepeat = false
        var longPress: Runnable? = null
        val pressedIds = ArrayList<String>()
    }

    // Swipe typing: only one pointer at a time may own a swipe path.
    private var swipePointerId = -1
    /** Active fingers in press order (LinkedHashMap keeps insertion order). */
    private val pointers = LinkedHashMap<Int, Pointer>()
    /** Cached hit boxes for the laid-out keys; rebuilt only when the layout changes. */
    private val hitBoxes = ArrayList<HitBox>()
    /** Last keys/words registered, shown by the optional debug overlay. */
    private val registeredKeys = ArrayDeque<String>()
    private var swipeTouchSlop = 0f

    // Visual state mirrored from the active pointers for drawing.
    private var pressedKey: LaidKey? = null
    private var pressedTool: String? = null
    private var pressedSuggestion: Int = -1
    private var pressedEmoji: Int = -1
    private var emojiCategory: Int = 0
    private val emojiTabRects = mutableListOf<RectF>()
    private var pressedEmojiTab: Int = -1
    private var emojiPageOffset: Int = 0
    private var pressedClip: ClipHit? = null
    private var pressedPhrase: Int = -1
    private var scrubbing = false
    private var scrubOffset = 0
    private var scrubStartTime = 0L
    private var popupCandidate: LaidKey? = null
    // Long-press accented variants (iOS-style fan)
    private var variantActive = false
    private var variantLk: LaidKey? = null
    private var variantChars: String = ""
    private var variantSelected = 0
    private var variantBaseIndex = 0
    private var variantStartTime = 0L
    private val variantRect = RectF()
    private val pressAnims = HashMap<String, PressAnim>()
    private val trailPoints = ArrayDeque<TrailPoint>()
    /** Persistent path drawn while a swipe word is being traced, then faded out briefly. */
    private val swipeTrail = ArrayList<TrailPoint>()
    private var swipeTrailEnd = 0L
    private val particles = mutableListOf<Particle>()
    private val shocks = mutableListOf<Shock>()

    // Paints
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blobPaint1 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blobPaint2 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blobPaint3 = Paint(Paint.ANTI_ALIAS_FLAG)
    private var blobRadius = 0f
    private var dotBitmap: Bitmap? = null
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var keyShader: LinearGradient? = null
    private val keyMatrix = Matrix()
    private val keyTextPaint = textPaint(Color.WHITE, 20f)
    private val keyIconPaint = strokePaint(Color.WHITE, 3f)
    private val keyIconFillPaint = fillPaint(Color.WHITE)
    private val keyBorderPaint = strokePaint(Color.WHITE, 1f)
    private val keyShadowPaint = fillPaint(Color.BLACK)
    private val keyOverlayPaint = fillPaint(Color.WHITE)
    private val keyGlowPaint = strokePaint(Color.WHITE, 2f)
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rippleClipPath = Path()
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val miscFillPaint = fillPaint(Color.WHITE)
    private val miscStrokePaint = strokePaint(Color.WHITE, 1f)
    private val miscTextPaint = textPaint(Color.WHITE, 12f)
    private val iconPaint = strokePaint(Color.WHITE, 2f)
    private val iconFillPaint = fillPaint(Color.WHITE)
    private val trailPaint = fillPaint(Color.WHITE)
    private val themeWashPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val emojiPaint = textPaint(Color.WHITE, 24f, Typeface.DEFAULT, Paint.Align.CENTER).apply {
        isFilterBitmap = true
    }
    private val emojiDst = RectF()
    private val bgScalePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val bgRect = RectF()
    private var bgCache: Bitmap? = null
    private var bgCacheCanvas: Canvas? = null
    private var bgCacheTime = 0L
    private var lastFrameTime = 0L
    private var frameEma = 16f
    private var quality = 1f
    private var shiftActive = false
    /** True while the keyboard is squeezed to fit a short (landscape) screen. */
    private var compact = false
    private var availTop = 0
    private var availBottom = 0
    private var measuredHeight = 0
    private val keyFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyEdge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val panelTabTrack = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shiftPath = Path()
    private val backspacePath = Path()
    private val enterPath = Path()
    private val boltPath = Path()
    private val keyShaders = HashMap<String, LinearGradient>()
    private val toolShaders = HashMap<String, LinearGradient>()
    private var gemShader: LinearGradient? = null
    private val popupTextPaint = textPaint(Color.WHITE, 24f, LumenType.bold, Paint.Align.CENTER)
    private val clipIconPaint = strokePaint(Color.WHITE, 2f)
    /** Decoded thumbnails for image clips, keyed by file path. */
    private val clipBitmaps = HashMap<String, Bitmap?>()
    /** Font mapping cache for the key-font setting, cleared when config reloads. */
    private val fontCache = HashMap<Typeface, Typeface>()
    private val vibrator: Vibrator? = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    private val repeatBackspace = object : Runnable {
        override fun run() {
            val holder = pointers.values.firstOrNull {
                it.backspaceRepeat && !it.done && it.key?.key?.type == KeyType.BACKSPACE
            }
            if (holder != null) {
                service.onBackspace()
                recordRegistered("⌫")
                lastInteraction = SystemClock.uptimeMillis()
                invalidate()
                postDelayed(this, 62L)
            }
        }
    }

    /** The effective touch target for a key, expanded by the user's hitbox setting. */
    private fun hitRect(rect: RectF, out: RectF) {
        val extra = dp(config.keyHitboxDp.toFloat())
        out.set(rect.left - extra, rect.top - extra, rect.right + extra, rect.bottom + extra)
    }

    private fun hitRect(lk: LaidKey, out: RectF) = hitRect(lk.rect, out)

    /** Multiplier applied to key label text size. */
    private fun textScale(): Float = config.keyTextSize / 100f

    /** Applies the chosen key font (system / rounded / serif / monospace) to a typeface. */
    private fun keyTypeface(base: Typeface): Typeface {
        if (config.keyFont == 0) return base
        return fontCache.getOrPut(base) {
            val family = when (config.keyFont) {
                1 -> "sans-serif-rounded"
                2 -> "serif"
                3 -> "monospace"
                else -> return@getOrPut base
            }
            runCatching { Typeface.create(family, base.style) }.getOrDefault(base)
        }
    }

    /** Rebuild the pure-geometry hit boxes whenever the key layout changes. */
    private fun rebuildHitBoxes() {
        hitBoxes.clear()
        for (lk in laidKeys) {
            val label = lk.key.label
            val letter = if (lk.key.type == KeyType.CHAR && label.length == 1 && label[0].isLetter()) {
                label[0].lowercaseChar()
            } else {
                '\u0000'
            }
            hitBoxes.add(HitBox(lk.rect.left, lk.rect.top, lk.rect.right, lk.rect.bottom, letter))
        }
    }

    /**
     * Find the key for a touch point. There are no dead gaps: gaps resolve to the nearest key
     * centre, and ambiguous edge taps prefer the most likely next letter.
     */
    private fun findKeyAt(x: Float, y: Float, likelyBias: Boolean = true): LaidKey? {
        if (laidKeys.isEmpty()) return null
        if (hitBoxes.size != laidKeys.size) rebuildHitBoxes()
        val likely = if (likelyBias) service.likelyLetters else emptySet()
        val idx = HitResolver.find(x, y, hitBoxes, likely, dp(7f), dp(72f))
        return laidKeys.getOrNull(idx)
    }

    init {
        isClickable = true
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = "Lumen Keyboard"
    }

    // ---------------------------------------------------------------------------------------------
    // Public API used by the IME service
    // ---------------------------------------------------------------------------------------------

    fun reloadConfig(resetMode: Boolean) {
        measuredHeight = 0
        val previousTheme = theme.id
        config = prefs.config()
        theme = config.theme
        if (previousTheme != theme.id) themeChangeTime = SystemClock.uptimeMillis()
        if (resetMode) {
            symbols = false
            symbolPage = 0
            panel = null
        }
        clearPressedState()
        pressAnims.clear()
        fontCache.clear()
        clipBitmaps.clear()
        rebuildPaints()
        recompute()
        invalidate()
    }

    fun onShown() {
        val now = SystemClock.uptimeMillis()
        visible = true
        openTime = now
        modeChangeTime = now
        lastInteraction = now
        keyTimes.clear()
        flow = 0f
        wpmShown = 0
        particles.clear()
        trailPoints.clear()
        shocks.clear()
        pressAnims.clear()
        themeChangeTime = now
        suggestionsTime = now
        clearPressedState()
        invalidate()
    }

    fun onHidden() {
        visible = false
        removeCallbacks(repeatBackspace)
        if (scrubbing) {
            scrubbing = false
            service.scrubEnd()
        }
        clearPressedState()
        pressAnims.clear()
        invalidate()
    }

    fun setEnterLabel(label: String) {
        if (enterLabel != label) {
            enterLabel = label
            invalidate()
        }
    }

    /** Called when a new input field/app takes focus. Adapts the strip and hides the clipboard
     *  strip for passwords. The profile chip is drawn in the strip so the change is visible. */
    fun onAppProfile(profile: AppProfile) {
        val changed = appProfile != profile
        appProfile = profile
        if (changed) recompute()
        invalidate()
    }

    fun showSymbols(show: Boolean) {
        measuredHeight = 0
        val targetSymbols = show
        if (symbols == targetSymbols && panel == null) return
        symbols = targetSymbols
        if (symbols) symbolPage = 0
        panel = null
        modeChangeTime = SystemClock.uptimeMillis()
        lastInteraction = modeChangeTime
        clearPressedState()
        pressAnims.clear()
        recompute()
        invalidate()
    }

    /** Flip between the two symbol slides. Keeps the same height, so no re-measure needed. */
    fun toggleSymbolPage() {
        if (!symbols || panel != null) return
        symbolPage = if (symbolPage == 0) 1 else 0
        modeChangeTime = SystemClock.uptimeMillis()
        lastInteraction = modeChangeTime
        clearPressedState()
        pressAnims.clear()
        recompute()
        invalidate()
    }

    fun showLetters() {
        measuredHeight = 0
        if (!symbols && panel == null) return
        symbols = false
        symbolPage = 0
        panel = null
        modeChangeTime = SystemClock.uptimeMillis()
        lastInteraction = modeChangeTime
        clearPressedState()
        pressAnims.clear()
        recompute()
        invalidate()
    }

    /** Called after an apostrophe so the symbol layer can jump back to the letters. */
    fun returnToLetters() {
        if (symbols) showLetters()
    }

    fun onSuggestionsChanged() {
        suggestionsTime = SystemClock.uptimeMillis()
        invalidate()
    }

    fun onClipsChanged() {
        if (panel == Panel.CLIP) {
            clipBitmaps.clear()
            recompute()
        }
        invalidate()
    }

    fun notifyPanelDataChanged() {
        recompute()
        invalidate()
    }

    // ---------------------------------------------------------------------------------------------
    // Geometry
    // ---------------------------------------------------------------------------------------------

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val hSize = MeasureSpec.getSize(heightMeasureSpec)
        // Without an exact height the keyboard lays itself out at its natural height and
        // reports that to the IME. The IME window is then free to size the keyboard to
        // whatever part of the screen is left.
        val natural = if (measuredHeight > 0) measuredHeight else visibleHeightPx()
        val finalH = if (hMode == MeasureSpec.EXACTLY) hSize else natural
        measuredHeight = finalH
        if (width != w || height != finalH) {
            setMeasuredDimension(w, finalH)
            recompute()
        } else {
            setMeasuredDimension(w, finalH)
        }
    }

    /** Height actually available to the keyboard view, in pixels. */
    fun visibleHeightPx(): Int {
        val h = resources.displayMetrics.heightPixels
        return (h - availBottom).coerceAtLeast(dp(IF_COMPACT_MIN_H).toInt())
    }

    /** Called by the service when the window insets or screen size change. */
    fun onInsetsChanged(top: Int, bottom: Int) {
        if (top == availTop && bottom == availBottom) return
        availTop = top
        availBottom = bottom
        measuredHeight = visibleHeightPx()
        recompute()
        requestLayout()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        bgRect.set(0f, 0f, w.toFloat(), h.toFloat())
        rebuildPaints()
        recompute()
    }

    private fun recompute() {
        val w = width.toFloat()
        if (w <= 0f) return
        val h = if (height > 0) height.toFloat() else measuredHeight.toFloat()
        if (h <= 0f) return
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val naturalDp = naturalHeightDp(config, panel != null, landscape)
        val limitDp = maxHeightDp(resources.configuration, w / resources.displayMetrics.density)
        compact = limitDp + 0.5f < naturalDp
        val capH = (
            if (compact) limitDp * resources.displayMetrics.density else h
            ).coerceAtLeast(dp(IF_COMPACT_MIN_H))

        val padH = dp(config.sideMarginDp.toFloat())
        val fullW = w - padH * 2f
        contentWidth = when (config.oneHand) {
            // In landscape stretch the full width so the keyboard looks like the
            // iPad-style image the user shared; in portrait keep a comfortable cap.
            0 -> if (landscape) fullW else min(fullW, dp(560f))
            else -> fullW * 0.84f
        }
        contentLeft = when (config.oneHand) {
            1 -> padH
            2 -> w - padH - contentWidth
            else -> (w - contentWidth) / 2f
        }

        val scale = if (compact) (capH / dp(naturalHeightDp(config, panel != null, landscape))).coerceIn(0.45f, 1f) else 1f
        val top = dp(PAD_TOP) * scale.coerceAtLeast(0.5f)
        val showToolbar = config.toolbarVisible
        if (showToolbar) {
            toolbarRect.set(contentLeft, top, contentLeft + contentWidth, top + dp(TOOLBAR_H) * if (compact) 0.72f else 1f)
        } else {
            toolbarRect.setEmpty()
        }
        val headerBottom = if (showToolbar) toolbarRect.bottom else top
        stripVisible = panel == null && config.suggestions && !appProfile.hideSuggestions
        if (stripVisible) {
            val stripH = dp(STRIP_H) * if (compact) 0.72f else 1f
            val stripTop = headerBottom + (if (showToolbar) dp(4f) else 0f)
            stripRect.set(contentLeft, stripTop, contentLeft + contentWidth, stripTop + stripH)
            rowsTop = stripRect.bottom + dp(if (config.iosLayout) 9f else 4f) * if (compact) 0.75f else 1f
        } else {
            stripRect.setEmpty()
            rowsTop = headerBottom + dp(6f) * if (compact) 0.7f else 1f
        }
        val rows = Layouts.rows(
            symbols, config.numberRow, config.iosLayout, landscape, symbolPage,
            emojiKey = config.emojiKey,
            commaKey = config.commaKey,
            periodKey = config.periodKey,
            languageKey = config.languageSwitchKey
        )

        // Fit the key rows to the vertical space actually available between the top of the
        // grid and the bottom of the keyboard. This makes the bottom row sit right above the
        // system bar instead of leaving an empty strip of background, and keeps keys from
        // looking wide/flat when the view is short (landscape). Works for every layer because
        // letter and symbol pages always use the same number of rows.
        val naturalRowH = dp(config.keyHeightDp.toFloat()) * scale
        val fitGapY = dp(config.rowGapDp.toFloat()) * if (compact) 0.55f else 1f
        val bottomLimit = capH - dp(PAD_BOTTOM) * scale.coerceAtLeast(0.5f)
        val availableForRows = bottomLimit - rowsTop
        rowH = if (availableForRows > 0f && rows.isNotEmpty()) {
            ((availableForRows - (rows.size - 1) * fitGapY) / rows.size).coerceAtLeast(dp(30f))
        } else {
            naturalRowH
        }

        // Legacy toolbar buttons
        toolButtons.clear()
        if (showToolbar) {
            val btnSize = dp(32f)
            val btnGap = dp(2f)
            val centerY = toolbarRect.centerY()
            var right = contentLeft + contentWidth
            val ids = listOf("settings", "onehand", "emoji", "phrase", "clip")
            for (id in ids) {
                toolButtons.add(ToolBtn(id, RectF(right - btnSize, centerY - btnSize / 2f, right, centerY + btnSize / 2f)))
                right -= btnSize + btnGap
            }
            toolButtons.sortBy { it.rect.left }
            val buttonsLeft = toolButtons.firstOrNull()?.rect?.left ?: (contentLeft + contentWidth)
            val flowLeft = contentLeft + when {
                theme.isIos -> dp(4f)
                config.oneHand == 0 -> dp(62f)
                else -> dp(27f)
            }
            val flowWidth = min(dp(72f), buttonsLeft - dp(4f) - flowLeft).coerceAtLeast(0f)
            flowChipRect.set(flowLeft, centerY - dp(12f), flowLeft + flowWidth, centerY + dp(12f))
        } else {
            flowChipRect.setEmpty()
        }

        // Suggestions (reserve a slot at the right for the per-app profile chip)
        suggestionRects.clear()
        if (stripVisible) {
            val gap = if (theme.isIos) dp(0f) else dp(6f)
            val chipReserve = if (appProfile.indicator.isEmpty()) 0f else dp(64f)
            val avail = stripRect.width() - chipReserve
            val pillW = (avail - gap * 2f) / 3f
            for (i in 0..2) {
                val left = stripRect.left + i * (pillW + gap)
                suggestionRects.add(RectF(left, stripRect.top, left + pillW, stripRect.bottom))
            }
        }

        // Keys
        laidKeys.clear()
        if (panel == null) {
            layoutRows(rows, rowsTop, laidKeys)
        }
        rebuildHitBoxes()

        // Panel + bottom bar
        val bottom = capH - dp(PAD_BOTTOM) * scale.coerceAtLeast(0.5f)
        val barH = dp(PANEL_BAR_H) * if (compact) 0.76f else 1f
        barRect.set(contentLeft, bottom - barH, contentLeft + contentWidth, bottom)

        panelTabs.clear()
        val panelTop: Float
        if (panel != null) {
            if (!showToolbar) {
                val tabsTop = top
                val tabsH = dp(PANEL_TABS_H) * if (compact) 0.72f else 1f
                panelTabsRect.set(contentLeft, tabsTop, contentLeft + contentWidth, tabsTop + tabsH)
                panelTabs.clear()
                panelTabs.add(ToolBtn("tab_emoji", panelTabsRect))
                panelTop = tabsTop + tabsH + dp(6f) * if (compact) 0.7f else 1f
            } else {
                panelTabsRect.setEmpty()
                panelTop = toolbarRect.bottom + dp(6f) * if (compact) 0.7f else 1f
            }
        } else {
            panelTabsRect.setEmpty()
            panelTop = headerBottom + dp(6f) * if (compact) 0.7f else 1f
        }
        panelRect.set(contentLeft, panelTop, contentLeft + contentWidth, barRect.top - dp(BAR_GAP))

        // Emoji category tabs sit at the top of the emoji panel.
        emojiTabRects.clear()
        val emojiTabH = dp(32f) * if (compact) 0.76f else 1f
        val tabPad = dp(4f)
        val categories = EmojiData.categories.size
        val tabW = if (categories > 0) (panelRect.width() - tabPad * (categories - 1)) / categories else 0f
        for (i in 0 until categories) {
            val left = panelRect.left + i * (tabW + tabPad)
            emojiTabRects.add(RectF(left, panelRect.top, left + tabW, panelRect.top + emojiTabH))
        }
        emojiGridRect.set(panelRect.left, panelRect.top + emojiTabH + dp(4f), panelRect.right, panelRect.bottom)

        barKeys.clear()
        if (panel != null) {
            val weights = floatArrayOf(1.5f, 3.0f, 1.5f)
            val keys = listOf(
                Key("bar_abc", "ABC", KeyType.MODE_ABC, weight = 1.5f),
                Key("bar_space", "space", KeyType.SPACE, weight = 3.0f),
                Key("bar_backspace", "backspace", KeyType.BACKSPACE, weight = 1.5f)
            )
            val gap = dp(config.keyGapDp.toFloat())
            val unit = (barRect.width() - gap * (weights.size - 1)) / weights.sum()
            var x = barRect.left
            for (i in keys.indices) {
                val kw = unit * weights[i]
                barKeys.add(LaidKey(keys[i], RectF(x, barRect.top, x + kw, barRect.bottom), i, 0))
                x += kw + gap
            }
        }

        // Clipboard hits
        clipHits.clear()
        if (panel == Panel.CLIP && !config.incognito && config.clipHistory) {
            clipBitmaps.clear()
            val clips = service.clipStore.all(config.clipExpiryMinutes).take(CLIP_VISIBLE)
            if (clips.isNotEmpty()) {
                val gap = dp(6f)
                val itemH = (panelRect.height() - gap * (CLIP_VISIBLE - 1)) / CLIP_VISIBLE
                for (i in clips.indices) {
                    val topItem = panelRect.top + i * (itemH + gap)
                    val card = RectF(panelRect.left, topItem, panelRect.right, topItem + itemH)
                    val cy = card.centerY()
                    val pin = RectF(card.right - dp(62f), cy - dp(15f), card.right - dp(32f), cy + dp(15f))
                    val del = RectF(card.right - dp(32f), cy - dp(15f), card.right - dp(2f), cy + dp(15f))
                    clipHits.add(ClipHit(card, pin, del, clips[i]))
                }
            }
        }

        // Phrase cards
        phraseRects.clear()
        if (panel == Panel.PHRASE) {
            val phrases = config.phrases.take(Prefs.MAX_PHRASES)
            if (phrases.isNotEmpty()) {
                val gx = dp(8f)
                val gy = dp(6f)
                val cellW = (panelRect.width() - gx) / 2f
                val cellH = (panelRect.height() - gy * 3f) / 4f
                for (i in phrases.indices) {
                    val col = i % 2
                    val row = i / 2
                    val left = panelRect.left + col * (cellW + gx)
                    val topCell = panelRect.top + row * (cellH + gy)
                    phraseRects.add(RectF(left, topCell, left + cellW, topCell + cellH))
                }
            }
        }

        buildKeyShaders()
    }

    private fun buildKeyShaders() {
        keyShaders.clear()
        toolShaders.clear()
        if (theme.isIos) {
            gemShader = null
            return
        }
        for (lk in laidKeys) {
            if (lk.key.type == KeyType.ENTER || lk.key.type == KeyType.SHIFT) {
                keyShaders[lk.key.id] = LinearGradient(
                    lk.rect.left, lk.rect.top, lk.rect.right, lk.rect.bottom,
                    theme.accent, theme.accent2, Shader.TileMode.CLAMP
                )
            }
        }
        for (btn in toolButtons) {
            toolShaders[btn.id] = LinearGradient(
                btn.rect.left, btn.rect.top, btn.rect.right, btn.rect.bottom,
                theme.accent, theme.accent2, Shader.TileMode.CLAMP
            )
        }
        val gemR = dp(7f)
        gemShader = LinearGradient(-gemR, -gemR, gemR, gemR, theme.accent, theme.accent2, Shader.TileMode.CLAMP)
    }

    private fun layoutRows(rows: List<KeyRow>, startY: Float, out: MutableList<LaidKey>) {
        var y = startY
        var index = 0
        val gapX = dp(config.keyGapDp.toFloat())
        val gapY = dp(config.rowGapDp.toFloat()) * if (compact) 0.55f else 1f

        // Single shared unit derived from a full 10-column row. Every weight-1 key is now
        // exactly the same width across EVERY row (letters, numbers, symbols and bottom
        // row alike), so columns line up vertically in both portrait and landscape.
        // The old code recomputed the unit per row from that row's own key count/weight,
        // which made 9-key rows and short symbol rows stretch to fill the width and look
        // misaligned.
        val columns = 10f
        val unit = (contentWidth - gapX * (columns - 1f)) / columns

        for ((rowIndex, row) in rows.withIndex()) {
            val totalWeight = row.keys.sumOf { it.weight.toDouble() }.toFloat()
            // Width this row occupies on the shared grid. Rows whose weights sum to less
            // than the grid (e.g. 5-key bracket rows) are centred instead of stretched.
            val rowWidth = unit * totalWeight + gapX * (row.keys.size - 1)
            var x = contentLeft + (contentWidth - rowWidth) / 2f
            for (key in row.keys) {
                val kw = unit * key.weight
                if (key.type != KeyType.SPACER) {
                    out.add(LaidKey(key, RectF(x, y, x + kw, y + rowH), index, rowIndex))
                    index++
                }
                x += kw + gapX
            }
            y += rowH + gapY
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Paint setup
    // ---------------------------------------------------------------------------------------------

    private fun rebuildPaints() {
        theme = config.theme
        val w = width.toFloat()
        val h = height.toFloat()
        if (w > 0f && h > 0f) {
            bgPaint.shader = LinearGradient(0f, 0f, 0f, h, theme.bgTop, theme.bgBottom, Shader.TileMode.CLAMP)
            blobRadius = max(w * 0.74f, dp(230f))
            val a1 = if (theme.isLight) 120 else 255
            blobPaint1.shader = RadialGradient(
                0f, 0f, blobRadius,
                intArrayOf(theme.accent.withAlpha(if (theme.isLight) 92 else 150), theme.accent.withAlpha(0)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
            blobPaint2.shader = RadialGradient(
                0f, 0f, blobRadius,
                intArrayOf(theme.accent2.withAlpha(if (theme.isLight) 82 else 120), theme.accent2.withAlpha(0)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
            blobPaint3.shader = RadialGradient(
                0f, 0f, blobRadius,
                intArrayOf(theme.accent.mix(theme.accent2, 0.5f).withAlpha(if (theme.isLight) 58 else 84), Color.TRANSPARENT),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
            blobPaint1.alpha = a1
            blobPaint2.alpha = a1
            blobPaint3.alpha = a1
            keyShader = LinearGradient(0f, 0f, 0f, 1f, theme.keyTop, theme.keyBottom, Shader.TileMode.CLAMP)
            themeWashPaint.shader = RadialGradient(
                w * 0.5f, h * 0.72f, max(w, h) * 0.85f,
                intArrayOf(theme.accent, theme.accent.withAlpha(0)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
        }
        if (theme.isIos) {
            dotBitmap?.recycle()
            dotBitmap = null
        } else {
            buildDotBitmap()
        }
        buildIconPaths()
        bgCache?.recycle()
        bgCache = null
        bgCacheCanvas = null
        bgCacheTime = 0L
        invalidate()
    }

    /** Icon outlines are built once per configuration instead of every frame. */
    private fun buildIconPaths() {
        val s = dp(1f)
        shiftPath.reset()
        shiftPath.moveTo(0f, -8f * s)
        shiftPath.lineTo(8f * s, 0.5f * s)
        shiftPath.lineTo(3.4f * s, 0.5f * s)
        shiftPath.lineTo(3.4f * s, 8f * s)
        shiftPath.lineTo(-3.4f * s, 8f * s)
        shiftPath.lineTo(-3.4f * s, 0.5f * s)
        shiftPath.lineTo(-8f * s, 0.5f * s)
        shiftPath.close()

        backspacePath.reset()
        backspacePath.moveTo(-11f * s, 0f)
        backspacePath.lineTo(-4f * s, -7.5f * s)
        backspacePath.lineTo(10f * s, -7.5f * s)
        backspacePath.quadTo(12f * s, -7.5f * s, 12f * s, -5.5f * s)
        backspacePath.lineTo(12f * s, 5.5f * s)
        backspacePath.quadTo(12f * s, 7.5f * s, 10f * s, 7.5f * s)
        backspacePath.lineTo(-4f * s, 7.5f * s)
        backspacePath.close()

        enterPath.reset()
        enterPath.moveTo(7.5f * s, -7f * s)
        enterPath.lineTo(7.5f * s, 1.5f * s)
        enterPath.lineTo(-7f * s, 1.5f * s)
        enterPath.moveTo(-2.5f * s, -3f * s)
        enterPath.lineTo(-7.5f * s, 1.5f * s)
        enterPath.lineTo(-2.5f * s, 6f * s)

        boltPath.reset()
        boltPath.moveTo(1.8f * s, -9f * s)
        boltPath.lineTo(-5.8f * s, 0.8f * s)
        boltPath.lineTo(-0.6f * s, 0.8f * s)
        boltPath.lineTo(-1.8f * s, 9f * s)
        boltPath.lineTo(5.8f * s, -1.8f * s)
        boltPath.lineTo(0.6f * s, -1.8f * s)
        boltPath.close()
    }

    private fun buildDotBitmap() {
        val bw = width
        val bh = height
        if (bw <= 0 || bh <= 0 || bw.toLong() * bh > 6_000_000L) {
            dotBitmap?.recycle()
            dotBitmap = null
            return
        }
        dotBitmap?.recycle()
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = fillPaint(theme.keyText.withAlpha(if (theme.isLight) 22 else 18))
        val step = dp(24f)
        var y = step / 2f
        while (y < bh) {
            var x = step / 2f
            while (x < bw) {
                c.drawCircle(x, y, dp(1.05f), paint)
                x += step
            }
            y += step
        }
        dotBitmap = bmp
    }

    // ---------------------------------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return
        val now = SystemClock.uptimeMillis()

        // Frame-time tracking drives the adaptive effect budget.
        if (lastFrameTime != 0L) {
            val dt = (now - lastFrameTime).coerceIn(4L, 80L).toFloat()
            frameEma += (dt - frameEma) * 0.12f
            quality = when {
                frameEma > 19f -> (quality - 0.05f).coerceAtLeast(0.35f)
                frameEma < 12f -> (quality + 0.03f).coerceAtMost(1f)
                else -> quality
            }
        }
        lastFrameTime = now
        shiftActive = service.isShiftActive()

        // Sliding 8-second window for WPM and flow.
        while (keyTimes.isNotEmpty() && now - keyTimes.first() > 8000L) keyTimes.removeFirst()
        wpmShown = (keyTimes.size * 1.5f).roundToInt().coerceIn(0, 160)
        val targetFlow = if (config.incognito) 0.25f else (wpmShown / 68f).coerceIn(0f, 1f)
        flow += (targetFlow - flow) * 0.07f
        if (config.animation == 0) flow *= 0.5f

        // Clip every frame to the height the keyboard actually occupies, so a squeezed
        // landscape layout can never paint over the app or bleed off the screen edge.
        val w = width.toFloat()
        val h = height.toFloat()
        val capH = if (compact) {
            (maxHeightDp(resources.configuration, w / resources.displayMetrics.density) * resources.displayMetrics.density)
                .coerceAtMost(h)
                .coerceAtLeast(dp(IF_COMPACT_MIN_H))
        } else h
        val clip = canvas.save()
        canvas.clipRect(0f, 0f, w, capH)

        drawBackground(canvas, now)
        drawThemeWash(canvas, now)
        if (config.toolbarVisible) drawToolbar(canvas, now)

        val animBase = max(openTime, modeChangeTime)
        if (panel == null) {
            if (stripVisible) drawSuggestions(canvas, now)
            popupCandidate = null
            for (lk in laidKeys) drawKey(canvas, lk, now, animBase, allowPopup = true)
            drawPopup(canvas, now)
            drawVariantFan(canvas, now)
        } else {
            if (!config.toolbarVisible) drawPanelTabs(canvas, now)
            drawPanel(canvas, now, animBase)
            popupCandidate = null
        }

        drawTrail(canvas, now)
        drawParticles(canvas, now)
        drawShocks(canvas, now)
        drawScrubPill(canvas, now)
        if (config.debugOverlay) drawDebugOverlay(canvas, now)
        canvas.restoreToCount(clip)

        if (isAttachedToWindow) {
            // Only keep 60 fps while something is actually moving. Idle frames tick slowly.
            val busy = visible && (
                hasActivePress(now) ||
                    particles.isNotEmpty() ||
                    trailPoints.isNotEmpty() ||
                    swipeTrail.isNotEmpty() ||
                    shocks.isNotEmpty() ||
                    now - openTime < 700L ||
                    now - modeChangeTime < 420L ||
                    now - themeChangeTime < 520L ||
                    now - suggestionsTime < 360L ||
                    (config.toolbarVisible && now - lastInteraction < 2200L) ||
                    scrubbing ||
                    pointers.isNotEmpty() ||
                    config.debugOverlay
                )
            if (busy) postInvalidateOnAnimation() else postInvalidateDelayed(90L)
        }
    }

    private fun drawPanelTabs(canvas: Canvas, now: Long) {
        val rect = panelTabsRect
        if (rect.isEmpty) return
        val r = rect.height() / 2f
        val ios = theme.isIos
        // Track
        miscFillPaint.color = if (ios) {
            theme.keyText.withAlphaF(if (theme.isLight) 0.07f else 0.14f)
        } else {
            theme.panel.withAlphaF(0.7f)
        }
        canvas.drawRoundRect(rect, r, r, miscFillPaint)

        val segW = rect.width() / 4f
        val activeIndex = when (panel) {
            Panel.EMOJI -> 0
            Panel.CLIP -> 1
            Panel.PHRASE -> 2
            null -> -1
        }
        if (activeIndex >= 0) {
            val left = rect.left + segW * activeIndex + dp(2f)
            val right = rect.left + segW * (activeIndex + 1) - dp(2f)
            tmpRect.set(left, rect.top + dp(2f), right, rect.bottom - dp(2f))
            keyShadowPaint.color = Color.BLACK.withAlphaF(if (theme.isLight) 0.12f else 0.28f)
            tmpRect2.set(tmpRect)
            tmpRect2.offset(0f, dp(1.5f))
            canvas.drawRoundRect(tmpRect2, r, r, keyShadowPaint)
            keyPaint.shader = null
            keyPaint.color = if (ios) (if (theme.isLight) 0xFFFFFFFF.toInt() else 0xFF636366.toInt()) else theme.panel
            canvas.drawRoundRect(tmpRect, r, r, keyPaint)
        }

        val ids = listOf("emoji", "clip", "phrase", "settings")
        for (i in ids.indices) {
            val cx = rect.left + segW * (i + 0.5f)
            val cy = rect.centerY()
            val active = i == activeIndex
            val pressed = pressedTool == "tab_${ids[i]}"
            val tint = when {
                active -> if (ios && theme.isLight) theme.keyText else if (ios) Color.WHITE else theme.accent
                pressed -> theme.keyText
                else -> theme.keyTextMuted
            }
            iconPaint.color = tint
            iconFillPaint.color = tint
            iconPaint.strokeWidth = dp(1.8f)
            iconPaint.strokeCap = Paint.Cap.ROUND
            iconPaint.strokeJoin = Paint.Join.ROUND
            drawToolIcon(canvas, ids[i], cx, cy)
        }
    }

    private fun hasActivePress(now: Long): Boolean {
        for (pa in pressAnims.values) {
            if (pa.upTime == 0L || now - pa.upTime < 430L) return true
        }
        return false
    }

    private fun drawBackground(canvas: Canvas, now: Long) {
        val w = width.toFloat()
        val h = height.toFloat()
        val capH = bgCapHeight(w, h)
        canvas.drawRect(0f, 0f, w, capH, bgPaint)

        // The aurora blobs are soft and slow, so they are rendered into a third-resolution
        // bitmap and refreshed ~12 times a second. This keeps the gradient cost off the
        // per-frame path, which is what made fast typing stutter.
        val cw = (w / 3f).toInt().coerceAtLeast(1)
        val ch = (capH / 3f).toInt().coerceAtLeast(1)
        var cache = bgCache
        if (cache == null || cache.width != cw || cache.height != ch) {
            cache?.recycle()
            cache = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
            bgCache = cache
            bgCacheCanvas = Canvas(cache)
            bgCacheTime = 0L
        }
        val refreshMs = 60_000L // static wash: only redraws when config/size changes
        if (now - bgCacheTime >= refreshMs) {
            bgCacheTime = now
            val c = bgCacheCanvas
            if (c != null) {
                c.drawColor(0, PorterDuff.Mode.CLEAR)
                c.save()
                c.scale(cw / w, ch / capH)
                drawBlobs(c, now, w, capH)
                c.restore()
            }
        }
        bgRect.set(0f, 0f, w, capH)
        canvas.drawBitmap(cache, null, bgRect, bgScalePaint)
        dotBitmap?.let { canvas.drawBitmap(it, 0f, 0f, null) }
    }

    private fun bgCapHeight(w: Float, h: Float): Float {
        if (!compact) return h
        val d = resources.displayMetrics.density
        return (maxHeightDp(resources.configuration, w / d) * d).coerceAtMost(h).coerceAtLeast(dp(IF_COMPACT_MIN_H))
    }

    private fun drawBlobs(canvas: Canvas, now: Long, w: Float, h: Float) {
        // Static wash, like the iOS keyboard's fixed blurred backdrop. No per-frame drift,
        // no typing-energy pulsing — the background never animates.
        val t = 0f
        val level = config.animation
        val energy = if (level == 0) 0.45f else 0.72f
        val speed = 0f

        val x1 = w * (0.22f + 0.18f * sin(t * speed * 1.6f + 0.3f))
        val y1 = h * (0.24f + 0.18f * cos(t * speed * 1.25f + 0.8f))
        val x2 = w * (0.80f + 0.16f * cos(t * speed * 1.1f + 1.7f))
        val y2 = h * (0.42f + 0.22f * sin(t * speed * 1.45f + 0.2f))
        val x3 = w * (0.50f + 0.22f * sin(t * speed * 0.9f + 2.4f))
        val y3 = h * (0.88f + 0.10f * cos(t * speed * 1.2f + 1.0f))

        val base = when {
            theme.isIos && theme.isLight -> 0.15f
            theme.isIos -> 0.22f
            theme.isLight -> 0.42f
            else -> 0.55f
        }
        val flowBoost = 0.9f
        blobPaint1.alpha = (255f * base * energy * flowBoost * 0.52f).toInt().coerceIn(0, 255)
        blobPaint2.alpha = (255f * base * energy * flowBoost * 0.46f).toInt().coerceIn(0, 255)
        blobPaint3.alpha = (255f * base * energy * flowBoost * 0.36f).toInt().coerceIn(0, 255)
        drawBlob(canvas, blobPaint1, x1, y1)
        drawBlob(canvas, blobPaint2, x2, y2)
        drawBlob(canvas, blobPaint3, x3, y3)
    }

    private fun drawBlob(canvas: Canvas, paint: Paint, cx: Float, cy: Float) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.drawCircle(0f, 0f, blobRadius, paint)
        canvas.restore()
    }

    private fun drawToolbar(canvas: Canvas, now: Long) {
        val cy = toolbarRect.centerY()
        val left = contentLeft

        if (!theme.isIos) {
            // Logo gem
            canvas.save()
            canvas.translate(left + dp(11f), cy)
            canvas.rotate(45f)
            tmpRect.set(-dp(7.2f), -dp(7.2f), dp(7.2f), dp(7.2f))
            accentPaint.shader = gemShader ?: accentPaint.shader
            accentPaint.alpha = 255
            canvas.drawRoundRect(tmpRect, dp(3f), dp(3f), accentPaint)
            canvas.restore()
            miscTextPaint.textSize = sp(8.5f)
            miscTextPaint.typeface = LumenType.bold
            miscTextPaint.color = theme.accent.onColor()
            drawCenteredText(canvas, "L", miscTextPaint, left + dp(11f), cy - dp(0.3f), fit = false)

            // Wordmark
            if (config.oneHand == 0) {
                miscTextPaint.textSize = sp(11f)
                miscTextPaint.typeface = LumenType.bold
                miscTextPaint.letterSpacing = 0.14f
                miscTextPaint.color = theme.keyText.withAlpha(230)
                drawTextInRect(canvas, "LUMEN", miscTextPaint, RectF(left + dp(24f), toolbarRect.top, left + dp(58f), toolbarRect.bottom), fit = false)
                miscTextPaint.letterSpacing = 0f
            }
        }

        // Flow / WPM chip
        if (flowChipRect.width() >= dp(18f)) {
            val active = config.incognito || wpmShown >= 6
            val chipRadius = flowChipRect.height() / 2f
            if (theme.isIos) {
                miscFillPaint.color = theme.keyText.withAlphaF(0.06f + flow * 0.04f)
                canvas.drawRoundRect(flowChipRect, chipRadius, chipRadius, miscFillPaint)
            } else {
                miscFillPaint.color = theme.accent.withAlphaF(0.10f + flow * 0.16f)
                canvas.drawRoundRect(flowChipRect, chipRadius, chipRadius, miscFillPaint)
                miscStrokePaint.color = theme.accent.withAlphaF(0.22f + flow * 0.35f)
                miscStrokePaint.strokeWidth = dp(1f)
                canvas.drawRoundRect(flowChipRect, chipRadius, chipRadius, miscStrokePaint)
            }

            val pulse = 0.55f + 0.45f * sin(now / 380f)
            val dotX = flowChipRect.left + dp(11f)
            miscFillPaint.color = theme.accent.withAlphaF(0.55f + 0.45f * pulse)
            canvas.drawCircle(dotX, cy, dp(2.4f), miscFillPaint)
            if (flowChipRect.width() >= dp(44f)) {
                val label = when {
                    config.incognito -> "PRIVATE"
                    wpmShown >= 6 -> "$wpmShown WPM"
                    else -> "READY"
                }
                miscTextPaint.textSize = sp(9.2f)
                miscTextPaint.typeface = LumenType.bold
                miscTextPaint.letterSpacing = 0.04f
                miscTextPaint.color = when {
                    active && theme.isIos -> theme.accent
                    active -> theme.accent.mix(theme.keyText, 0.15f)
                    theme.isIos -> theme.keyTextMuted
                    else -> theme.keyTextMuted
                }
                drawCenteredText(canvas, label, miscTextPaint, (flowChipRect.left + dp(18f) + flowChipRect.right) / 2f, cy, flowChipRect.width() - dp(22f))
                miscTextPaint.letterSpacing = 0f
            }
        }

        // Tool buttons
        for (btn in toolButtons) {
            val active = when (btn.id) {
                "clip" -> panel == Panel.CLIP
                "phrase" -> panel == Panel.PHRASE
                "emoji" -> panel == Panel.EMOJI
                "onehand" -> config.oneHand != 0
                else -> false
            }
            val pressed = pressedTool == btn.id
            val r = if (theme.isIos) dp(16f) else dp(11f)
            if (theme.isIos) {
                if (active) {
                    miscFillPaint.color = theme.accent.withAlphaF(0.15f)
                    canvas.drawRoundRect(btn.rect, r, r, miscFillPaint)
                    iconPaint.color = theme.accent
                    iconFillPaint.color = theme.accent
                } else {
                    if (pressed) {
                        miscFillPaint.color = theme.keyText.withAlphaF(0.10f)
                        canvas.drawRoundRect(btn.rect, r, r, miscFillPaint)
                    }
                    iconPaint.color = theme.keyText.withAlpha(if (pressed) 255 else 205)
                    iconFillPaint.color = theme.keyText.withAlpha(if (pressed) 255 else 205)
                }
            } else if (active) {
                accentPaint.shader = toolShaders[btn.id]
                accentPaint.alpha = 255
                canvas.drawRoundRect(btn.rect, r, r, accentPaint)
                iconPaint.color = theme.accent.onColor()
                iconFillPaint.color = theme.accent.onColor()
            } else {
                miscFillPaint.color = theme.panel.withAlphaF(if (pressed) 0.98f else 0.72f)
                canvas.drawRoundRect(btn.rect, r, r, miscFillPaint)
                miscStrokePaint.color = theme.keyText.withAlphaF(if (pressed) 0.24f else 0.08f)
                miscStrokePaint.strokeWidth = dp(1f)
                canvas.drawRoundRect(btn.rect, r, r, miscStrokePaint)
                iconPaint.color = theme.keyText.withAlpha(225)
                iconFillPaint.color = theme.keyText.withAlpha(225)
            }
            iconPaint.strokeWidth = dp(1.8f)
            iconPaint.strokeCap = Paint.Cap.ROUND
            iconPaint.strokeJoin = Paint.Join.ROUND
            drawToolIcon(canvas, btn.id, btn.rect.centerX(), btn.rect.centerY())
        }
    }

    private fun drawToolIcon(canvas: Canvas, id: String, cx: Float, cy: Float) {
        when (id) {
            "clip" -> {
                tmpRect.set(cx - dp(6.5f), cy - dp(5.5f), cx + dp(6.5f), cy + dp(8f))
                canvas.drawRoundRect(tmpRect, dp(2.6f), dp(2.6f), iconPaint)
                tmpRect2.set(cx - dp(3.2f), cy - dp(8.5f), cx + dp(3.2f), cy - dp(4f))
                canvas.drawRoundRect(tmpRect2, dp(1.6f), dp(1.6f), iconFillPaint)
                canvas.drawLine(cx - dp(3f), cy + dp(0.8f), cx + dp(3f), cy + dp(0.8f), iconPaint)
                canvas.drawLine(cx - dp(3f), cy + dp(4f), cx + dp(1.8f), cy + dp(4f), iconPaint)
            }
            "phrase" -> {
                canvas.save()
                canvas.translate(cx, cy)
                canvas.drawPath(boltPath, iconFillPaint)
                canvas.restore()
            }
            "emoji" -> {
                canvas.drawCircle(cx, cy, dp(8.2f), iconPaint)
                canvas.drawCircle(cx - dp(2.8f), cy - dp(2.4f), dp(1.35f), iconFillPaint)
                canvas.drawCircle(cx + dp(2.8f), cy - dp(2.4f), dp(1.35f), iconFillPaint)
                tmpRect.set(cx - dp(4.6f), cy - dp(2.4f), cx + dp(4.6f), cy + dp(5.2f))
                canvas.drawArc(tmpRect, 22f, 136f, false, iconPaint)
            }
            "onehand" -> {
                tmpRect.set(cx - dp(5.6f), cy - dp(8.6f), cx + dp(5.6f), cy + dp(8.6f))
                canvas.drawRoundRect(tmpRect, dp(3f), dp(3f), iconPaint)
                if (config.oneHand == 1) {
                    tmpRect2.set(cx - dp(3.8f), cy - dp(5f), cx - dp(0.6f), cy + dp(5.6f))
                    canvas.drawRoundRect(tmpRect2, dp(1.2f), dp(1.2f), iconFillPaint)
                } else if (config.oneHand == 2) {
                    tmpRect2.set(cx + dp(0.6f), cy - dp(5f), cx + dp(3.8f), cy + dp(5.6f))
                    canvas.drawRoundRect(tmpRect2, dp(1.2f), dp(1.2f), iconFillPaint)
                } else {
                    tmpRect2.set(cx - dp(2.2f), cy + dp(5.2f), cx + dp(2.2f), cy + dp(6.8f))
                    canvas.drawRoundRect(tmpRect2, dp(0.8f), dp(0.8f), iconFillPaint)
                }
            }
            "settings" -> {
                val xs = floatArrayOf(-dp(3.2f), dp(3.4f), -dp(1.4f))
                val ys = floatArrayOf(cy - dp(5.2f), cy, cy + dp(5.2f))
                for (i in 0..2) {
                    canvas.drawLine(cx - dp(7.5f), ys[i], cx + dp(7.5f), ys[i], iconPaint)
                    canvas.drawCircle(cx + xs[i], ys[i], dp(2.4f), iconFillPaint)
                }
            }
        }
    }

    private fun drawSuggestions(canvas: Canvas, now: Long) {
        val suggestions = service.stripItems()
        val quickCount = service.quickKeys.size
        val ios = theme.isIos
        if (suggestions.isEmpty()) {
            drawProfileChip(canvas, now)
            return
        }
        for (i in 0 until min(3, suggestionRects.size)) {
            val rect = suggestionRects[i]
            val text = suggestions.getOrNull(i) ?: continue
            val isQuick = i < quickCount
            val appear = if (config.animation == 0) 1f else easeOutCubic(clamp01((now - suggestionsTime - i * 45L) / 230f))
            if (appear <= 0f) continue
            val flash = if (suggestionFlashIndex == i) {
                (1f - (now - suggestionFlashTime) / 260f).coerceIn(0f, 1f)
            } else 0f
            val pressed = pressedSuggestion == i
            val r = dp(11f)
            canvas.save()
            canvas.translate(0f, (1f - appear) * dp(8f))
            if (ios) {
                if (pressed || flash > 0.02f) {
                    miscFillPaint.color = if (flash > 0.02f) theme.accent.withAlphaF(0.16f * flash) else theme.keyText.withAlphaF(0.07f * appear)
                    canvas.drawRoundRect(rect, r, r, miscFillPaint)
                }
                if (i > 0) {
                    miscStrokePaint.color = theme.keyText.withAlphaF(0.16f * appear)
                    miscStrokePaint.strokeWidth = dp(0.8f)
                    val x = rect.left - dp(3f)
                    canvas.drawLine(x, rect.top + dp(8f), x, rect.bottom - dp(8f), miscStrokePaint)
                }
                miscTextPaint.textSize = sp(14.5f)
                miscTextPaint.typeface = LumenType.regular
                miscTextPaint.letterSpacing = 0f
                miscTextPaint.color = (if (isQuick) theme.accent else if (flash > 0.35f) theme.accent else theme.keyText)
                    .withAlphaF(appear * (if (pressed) 0.55f else 1f))
            } else {
                miscFillPaint.color = theme.panel.withAlphaF((0.74f + 0.12f * flash + if (pressed) 0.1f else 0f) * appear)
                canvas.drawRoundRect(rect, r, r, miscFillPaint)
                if (flash > 0f) {
                    accentPaint.shader = null
                    accentPaint.color = theme.accent.mix(theme.accent2, 0.45f)
                    accentPaint.alpha = (flash * 0.75f * 255f * appear).toInt().coerceIn(0, 255)
                    canvas.drawRoundRect(rect, r, r, accentPaint)
                }
                miscStrokePaint.color = if (flash > 0f) theme.accent2.withAlphaF(0.55f * flash * appear) else theme.keyText.withAlphaF(0.07f * appear)
                miscStrokePaint.strokeWidth = dp(1f)
                canvas.drawRoundRect(rect, r, r, miscStrokePaint)
                miscTextPaint.textSize = sp(13.2f)
                miscTextPaint.typeface = LumenType.medium
                miscTextPaint.letterSpacing = 0f
                miscTextPaint.color = (if (isQuick) theme.accent2 else if (flash > 0.45f) theme.accent.onColor() else theme.keyText.withAlpha(235)).withAlphaF(appear)
            }
            drawCenteredText(canvas, text, miscTextPaint, rect.centerX(), rect.centerY(), rect.width() - dp(16f))
            canvas.restore()
        }
        drawProfileChip(canvas, now)
    }

    /** Small always-visible chip naming the adaptive mode so per-app behaviour is transparent. */
    private fun drawProfileChip(canvas: Canvas, now: Long) {
        val label = appProfile.indicator
        if (label.isEmpty() || stripRect.isEmpty) return
        val chipW = dp(58f)
        val chipH = dp(24f)
        val right = stripRect.right - dp(3f)
        val rect = RectF(right - chipW, stripRect.centerY() - chipH / 2f, right, stripRect.centerY() + chipH / 2f)
        val r = chipH / 2f
        keyPaint.shader = null
        keyPaint.color = theme.accent.withAlphaF(if (theme.isIos) 0.16f else 0.28f)
        canvas.drawRoundRect(rect, r, r, keyPaint)
        miscTextPaint.textSize = sp(10.5f)
        miscTextPaint.typeface = LumenType.bold
        miscTextPaint.letterSpacing = 0.08f
        miscTextPaint.color = theme.accent
        drawCenteredText(canvas, label, miscTextPaint, rect.centerX(), rect.centerY(), chipW - dp(8f))
        miscTextPaint.letterSpacing = 0f
    }

    private fun drawKey(canvas: Canvas, lk: LaidKey, now: Long, animBase: Long, allowPopup: Boolean) {
        val key = lk.key
        if (key.type == KeyType.SPACER) return
        val ios = theme.isIos

        // iOS-style entrance: one quick, uniform fade with a tiny upward slide. No per-key
        // stagger and no spring overshoot — the whole board settles together, as on iOS.
        val entryT = if (config.animation == 0) 1f else clamp01((now - animBase) / 150f)
        if (entryT <= 0f) return
        val entryAlpha = easeOutCubic(entryT)
        val entryDy = if (config.animation == 0) 0f else (1f - entryT) * dp(6f)

        val pa = pressAnims[key.id]
        if (pa != null && pa.upTime > 0L && now - pa.upTime > 160L) {
            pressAnims.remove(key.id)
        }
        val anim = pressAnims[key.id]
        var pressAmount = 0f
        var glow = 0f
        if (anim != null) {
            if (anim.upTime == 0L) {
                val hold = clamp01((now - anim.downTime) / 55f)
                pressAmount = 0.05f * hold
                glow = hold
            } else {
                val t = clamp01((now - anim.upTime) / 120f)
                pressAmount = 0.05f * (1f - easeOutCubic(t))
                glow = 1f - easeOutCubic(t)
            }
        }

        val shiftOn = shiftActive
        val isFnKey = key.type == KeyType.SHIFT || key.type == KeyType.BACKSPACE ||
            key.type == KeyType.MODE_NUM || key.type == KeyType.MODE_ABC ||
            key.type == KeyType.MODE_SYMPAGE || key.type == KeyType.LANGUAGE
        val accentFill = if (ios) {
            key.type == KeyType.ENTER && enterLabel != "ENTER"
        } else {
            key.type == KeyType.ENTER || (key.type == KeyType.SHIFT && shiftOn)
        }
        val useSpecial = ios && !accentFill && (isFnKey || key.type == KeyType.ENTER) &&
            !(key.type == KeyType.SHIFT && shiftOn)
        val shiftWhite = ios && key.type == KeyType.SHIFT && shiftOn
        val bodyColor = when {
            shiftWhite -> 0xFFFFFFFF.toInt()
            useSpecial -> theme.specialKeyTop
            else -> theme.keyTop
        }
        val fg = when {
            accentFill -> theme.accent.onColor()
            shiftWhite -> 0xFF000000.toInt()
            useSpecial -> theme.specialKeyText
            else -> theme.keyText
        }

        val rect = lk.rect
        val radius = min(dp(config.keyRadiusDp.toFloat()), rect.height() / 2f)
        val cx = rect.centerX()
        val cy = rect.centerY()
        val scale = 1f - pressAmount

        canvas.save()
        canvas.translate(cx, cy + entryDy)
        canvas.scale(scale, scale)
        canvas.translate(-cx, -cy)

        // Soft depth shadow
        keyShadowPaint.color = if (ios) {
            Color.BLACK.withAlphaF(entryAlpha * (if (theme.isLight) 0.17f else 0.36f))
        } else {
            theme.shadow.withAlphaF(entryAlpha * (if (theme.isLight) 0.20f else 0.42f))
        }
        tmpRect.set(rect)
        tmpRect.offset(0f, dp(if (ios) 1.4f else 2.2f))
        if (!ios) tmpRect.inset(-dp(0.4f), -dp(0.4f))
        canvas.drawRoundRect(
            tmpRect,
            radius + (if (ios) 0f else dp(0.4f)),
            radius + (if (ios) 0f else dp(0.4f)),
            keyShadowPaint
        )

        // Key body
        if (ios) {
            keyPaint.shader = null
            keyPaint.color = bodyColor.withAlphaF(entryAlpha)
            canvas.drawRoundRect(rect, radius, radius, keyPaint)
        } else {
            val shader = keyShader
            if (shader != null) {
                keyMatrix.reset()
                keyMatrix.setScale(1f, rect.height())
                keyMatrix.postTranslate(0f, rect.top)
                shader.setLocalMatrix(keyMatrix)
                keyPaint.shader = shader
                keyPaint.alpha = (entryAlpha * 255f).toInt().coerceIn(0, 255)
                canvas.drawRoundRect(rect, radius, radius, keyPaint)
            } else {
                keyPaint.shader = null
                keyPaint.color = theme.keyBottom.withAlphaF(entryAlpha)
                canvas.drawRoundRect(rect, radius, radius, keyPaint)
            }
        }

        // Accent keys
        if (accentFill) {
            if (ios) {
                keyPaint.shader = null
                keyPaint.color = theme.accent.withAlphaF(entryAlpha)
                canvas.drawRoundRect(rect, radius, radius, keyPaint)
            } else {
                val shader = keyShaders[key.id]
                if (shader != null) {
                    accentPaint.shader = shader
                } else {
                    accentPaint.shader = null
                    accentPaint.color = theme.accent.mix(theme.accent2, 0.4f)
                }
                accentPaint.alpha = (entryAlpha * 255f).toInt().coerceIn(0, 255)
                canvas.drawRoundRect(rect, radius, radius, accentPaint)
            }
        }

        // Pressed wash
        if (glow > 0.01f) {
            keyOverlayPaint.color = when {
                ios && accentFill -> Color.WHITE.withAlphaF(glow * 0.16f)
                ios -> (if (theme.isLight) Color.BLACK else Color.WHITE)
                    .withAlphaF(glow * (if (theme.isLight) 0.08f else 0.10f))
                accentFill -> Color.WHITE.withAlphaF(glow * 0.18f)
                else -> theme.accent.withAlphaF(glow * 0.18f)
            }
            canvas.drawRoundRect(rect, radius, radius, keyOverlayPaint)
        }

        // Border + glow
        if (!ios) {
            tmpRect.set(rect)
            tmpRect.inset(dp(0.5f), dp(0.5f))
            keyBorderPaint.strokeWidth = dp(1f)
            keyBorderPaint.color = when {
                glow > 0.02f -> (if (accentFill) Color.WHITE else theme.accent).withAlphaF(entryAlpha * (0.35f + 0.45f * glow))
                accentFill -> Color.WHITE.withAlphaF(entryAlpha * 0.28f)
                else -> theme.keyBorder.withAlphaF(entryAlpha)
            }
            canvas.drawRoundRect(tmpRect, radius - dp(0.5f), radius - dp(0.5f), keyBorderPaint)
        }

        // Labels and icons
        when (key.type) {
            KeyType.SHIFT -> {
                keyIconPaint.strokeWidth = dp(2f)
                keyIconPaint.color = fg.withAlphaF(entryAlpha)
                keyIconPaint.strokeCap = Paint.Cap.ROUND
                keyIconPaint.strokeJoin = Paint.Join.ROUND
                canvas.save()
                canvas.translate(cx, cy)
                canvas.drawPath(shiftPath, keyIconPaint)
                canvas.restore()
                if (service.shiftState == KeyboardService.ShiftState.LOCKED) {
                    canvas.drawLine(cx - dp(4.5f), cy + dp(11.5f), cx + dp(4.5f), cy + dp(11.5f), keyIconPaint)
                }
            }
            KeyType.BACKSPACE -> {
                keyIconPaint.strokeWidth = dp(1.8f)
                keyIconPaint.color = fg.withAlphaF(entryAlpha)
                keyIconPaint.strokeCap = Paint.Cap.ROUND
                keyIconPaint.strokeJoin = Paint.Join.ROUND
                canvas.save()
                canvas.translate(cx, cy)
                canvas.drawPath(backspacePath, keyIconPaint)
                canvas.restore()
                canvas.drawLine(cx + dp(1f), cy - dp(3f), cx + dp(7f), cy + dp(3f), keyIconPaint)
                canvas.drawLine(cx + dp(7f), cy - dp(3f), cx + dp(1f), cy + dp(3f), keyIconPaint)
            }
            KeyType.ENTER -> {
                if (enterLabel == "ENTER") {
                    keyIconPaint.strokeWidth = dp(2.1f)
                    keyIconPaint.color = fg.withAlphaF(entryAlpha)
                    keyIconPaint.strokeCap = Paint.Cap.ROUND
                    keyIconPaint.strokeJoin = Paint.Join.ROUND
                    canvas.save()
                    canvas.translate(cx, cy)
                    canvas.drawPath(enterPath, keyIconPaint)
                    canvas.restore()
                } else {
                    var size = sp((if (ios) 13f else 12.5f) * textScale())
                    keyTextPaint.textSize = size
                    keyTextPaint.typeface = keyTypeface(if (ios) LumenType.medium else LumenType.bold)
                    keyTextPaint.color = fg.withAlphaF(entryAlpha)
                    keyTextPaint.letterSpacing = 0.04f
                    while (size > sp(9f) && keyTextPaint.measureText(enterLabel) > rect.width() - dp(7f)) {
                        size -= sp(0.5f)
                        keyTextPaint.textSize = size
                    }
                    drawCenteredText(canvas, enterLabel, keyTextPaint, cx, cy, fit = false)
                    keyTextPaint.letterSpacing = 0f
                }
            }
            KeyType.SPACE -> {
                if (!ios) {
                    // Subtle brand mark inside the spacebar
                    val barW = dp(15f)
                    val barH = dp(2.6f)
                    tmpRect.set(cx - barW, cy - barH, cx + barW, cy + barH)
                    accentPaint.shader = null
                    accentPaint.color = theme.accent.mix(theme.accent2, 0.5f)
                    accentPaint.alpha = (entryAlpha * 0.55f * 255f).toInt().coerceIn(0, 255)
                    canvas.drawRoundRect(tmpRect, barH, barH, accentPaint)
                    miscTextPaint.textSize = sp(7.6f)
                    miscTextPaint.typeface = LumenType.bold
                    miscTextPaint.letterSpacing = 0.18f
                    miscTextPaint.color = theme.keyTextMuted.withAlphaF(entryAlpha * 0.72f)
                    drawCenteredText(canvas, "LUMEN", miscTextPaint, cx, cy + dp(10f), fit = false)
                    miscTextPaint.letterSpacing = 0f
                }
            }
            KeyType.MODE_NUM, KeyType.MODE_ABC, KeyType.MODE_SYMPAGE -> {
                keyTextPaint.textSize = sp((if (ios) 15.5f else 12.5f) * textScale())
                keyTextPaint.typeface = keyTypeface(if (ios) LumenType.regular else LumenType.bold)
                keyTextPaint.color = fg.withAlphaF(entryAlpha)
                drawCenteredText(canvas, key.label, keyTextPaint, cx, cy, fit = false)
            }
            KeyType.LANGUAGE -> {
                // Globe icon: switch to the next keyboard on the phone.
                keyIconPaint.strokeWidth = dp(1.7f)
                keyIconPaint.color = fg.withAlphaF(entryAlpha)
                keyIconPaint.strokeCap = Paint.Cap.ROUND
                keyIconPaint.strokeJoin = Paint.Join.ROUND
                val r = min(rect.height() * 0.27f, dp(10.5f))
                canvas.drawCircle(cx, cy, r, keyIconPaint)
                tmpRect.set(cx - r * 0.48f, cy - r, cx + r * 0.48f, cy + r)
                canvas.drawOval(tmpRect, keyIconPaint)
                canvas.drawLine(cx - r, cy, cx + r, cy, keyIconPaint)
            }
            KeyType.EMOJI -> {
                // iOS-style smiley key
                val r = min(rect.height() * 0.30f, dp(11.5f))
                keyIconPaint.strokeWidth = dp(1.9f)
                keyIconPaint.color = fg.withAlphaF(entryAlpha)
                keyIconPaint.strokeCap = Paint.Cap.ROUND
                keyIconPaint.strokeJoin = Paint.Join.ROUND
                canvas.drawCircle(cx, cy, r, keyIconPaint)
                keyIconFillPaint.color = fg.withAlphaF(entryAlpha)
                canvas.drawCircle(cx - r * 0.36f, cy - r * 0.30f, r * 0.17f, keyIconFillPaint)
                canvas.drawCircle(cx + r * 0.36f, cy - r * 0.30f, r * 0.17f, keyIconFillPaint)
                tmpRect.set(cx - r * 0.62f, cy - r * 0.28f, cx + r * 0.62f, cy + r * 0.72f)
                canvas.drawArc(tmpRect, 22f, 136f, false, keyIconPaint)
            }
            KeyType.CHAR -> {
                val single = key.label.length == 1
                val sizeScale = textScale()
                val size = when {
                    ios && single -> sp(22.5f * sizeScale)
                    single -> sp(20.5f * sizeScale)
                    else -> sp(12.5f * sizeScale)
                }
                val shown = if (ios && single && key.label[0].isLetter()) {
                    if (shiftOn) lk.upper else lk.lower
                } else {
                    key.label
                }
                keyTextPaint.textSize = size
                keyTextPaint.typeface = keyTypeface(when {
                    ios && single -> LumenType.regular
                    single -> LumenType.medium
                    else -> LumenType.bold
                })
                keyTextPaint.color = fg.withAlphaF(entryAlpha)
                drawCenteredText(canvas, shown, keyTextPaint, cx, cy + dp(if (ios) 0f else 0.4f), fit = false)
            }
            KeyType.SPACER -> Unit
        }

        // Popup candidate. Long-press actions (accent fan, alternate symbols …) are driven by
        // a per-pointer timer in the touch handler rather than from the draw pass.
        if (allowPopup && anim != null && anim.upTime == 0L && config.popups && config.animation > 0 &&
            key.type == KeyType.CHAR && !variantActive
        ) {
            val held = now - anim.downTime
            val hold = clamp01(held / 90f)
            if (hold > 0.5f) popupCandidate = lk
        }

        canvas.restore()
    }

    private fun drawPopup(canvas: Canvas, now: Long) {
        val lk = popupCandidate ?: return
        val pa = pressAnims[lk.key.id] ?: return
        if (pa.upTime != 0L) return
        val hold = clamp01((now - pa.downTime) / 90f)
        if (hold <= 0.5f) return
        val ios = theme.isIos
        val raw = lk.key.label
        val text = if (raw.length == 1 && raw[0].isLetter()) {
            if (service.isShiftActive()) raw.uppercase() else raw.lowercase()
        } else raw

        popupTextPaint.textSize = sp((if (ios) 27f else 24f) * textScale())
        val bubbleW = max(
            lk.rect.width() + dp(if (ios) 8f else 16f),
            popupTextPaint.measureText(text) + dp(if (ios) 26f else 28f)
        ).coerceAtMost(dp(if (ios) 72f else 64f))
        val bubbleH = dp(if (ios) 50f else 46f)
        val cx = lk.rect.centerX().coerceIn(contentLeft + bubbleW / 2f, contentLeft + contentWidth - bubbleW / 2f)
        val bottom = lk.rect.top - dp(if (ios) 9f else 8f)
        val top = bottom - bubbleH
        if (top < dp(2f)) return
        val rect = RectF(cx - bubbleW / 2f, top, cx + bubbleW / 2f, bottom)
        val appear = easeOutCubic(clamp01((hold - 0.5f) / 0.5f))

        canvas.save()
        canvas.translate(cx, bottom)
        canvas.scale(0.62f + 0.38f * appear, 0.62f + 0.38f * appear)
        canvas.translate(-cx, -bottom)

        if (ios) {
            val r = dp(12f)
            keyShadowPaint.color = Color.BLACK.withAlphaF(if (theme.isLight) 0.26f else 0.46f)
            tmpRect.set(rect)
            tmpRect.offset(0f, dp(4f))
            canvas.drawRoundRect(tmpRect, r, r, keyShadowPaint)

            keyPaint.shader = null
            keyPaint.color = theme.keyTop
            canvas.drawRoundRect(rect, r, r, keyPaint)

            // Little pointer diamond, same keycap colour
            canvas.save()
            canvas.translate(cx, bottom - dp(1f))
            canvas.rotate(45f)
            tmpRect.set(-dp(6f), -dp(6f), dp(6f), dp(6f))
            canvas.drawRoundRect(tmpRect, dp(1.5f), dp(1.5f), keyPaint)
            canvas.restore()

            popupTextPaint.color = theme.keyText
        } else {
            keyShadowPaint.color = Color.BLACK.withAlphaF(0.28f)
            tmpRect.set(rect)
            tmpRect.offset(0f, dp(4f))
            canvas.drawRoundRect(tmpRect, dp(15f), dp(15f), keyShadowPaint)

            accentPaint.shader = null
            accentPaint.color = theme.accent.mix(theme.accent2, 0.4f)
            accentPaint.alpha = 255
            canvas.drawRoundRect(rect, dp(15f), dp(15f), accentPaint)

            // Little pointer diamond
            canvas.save()
            canvas.translate(cx, bottom - dp(2f))
            canvas.rotate(45f)
            accentPaint.shader = null
            accentPaint.color = theme.accent
            accentPaint.alpha = 255
            tmpRect.set(-dp(5f), -dp(5f), dp(5f), dp(5f))
            canvas.drawRoundRect(tmpRect, dp(1.5f), dp(1.5f), accentPaint)
            canvas.restore()

            popupTextPaint.color = theme.accent.onColor()
        }
        drawCenteredText(canvas, text, popupTextPaint, cx, rect.centerY(), fit = false)
        canvas.restore()
    }

    /** Geometry of the accent fan: one rounded cell per variant, centred over the key. */
    private fun variantFanRects(): List<RectF> {
        val lk = variantLk ?: return emptyList()
        val n = variantChars.length
        if (n <= 1) return emptyList()
        val maxFanW = (contentWidth - dp(8f)).coerceAtLeast(dp(80f))
        val cellW = min(dp(42f), maxFanW / n)
        val totalW = cellW * n
        val keyCx = lk.rect.centerX()
        val minLeft = contentLeft + dp(4f)
        val maxLeft = contentLeft + contentWidth - totalW - dp(4f)
        val left = (keyCx - totalW / 2f).coerceIn(minLeft, max(minLeft, maxLeft))
        val top = lk.rect.top - dp(58f)
        val bottom = lk.rect.top - dp(5f)
        return List(n) { i -> RectF(left + i * cellW, top, left + (i + 1) * cellW, bottom) }
    }

    private fun drawVariantFan(canvas: Canvas, now: Long) {
        if (!variantActive) return
        val rects = variantFanRects()
        if (rects.isEmpty()) return
        val appear = easeOutCubic(clamp01((now - variantStartTime) / 130f))
        val ios = theme.isIos
        val r = dp(10f)

        for (i in rects.indices) {
            val cell = rects[i]
            val selected = i == variantSelected
            // Highlighted cell pops up slightly, like iOS's variant picker.
            val raise = if (selected) dp(9f) * appear else 0f
            val box = RectF(cell.left + dp(1f), cell.top - raise + dp(1f), cell.right - dp(1f), cell.bottom - raise)
            tmpRect.set(box)

            keyShadowPaint.color = Color.BLACK.withAlphaF((if (theme.isLight) 0.22f else 0.42f) * appear)
            tmpRect2.set(box)
            tmpRect2.offset(0f, dp(3f))
            canvas.drawRoundRect(tmpRect2, r, r, keyShadowPaint)

            keyPaint.shader = null
            keyPaint.color = if (selected) {
                if (ios) theme.accent else theme.accent.mix(theme.accent2, 0.35f)
            } else {
                if (ios) theme.keyTop else theme.panel
            }
            keyPaint.alpha = (appear * 255f).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(box, r, r, keyPaint)
            keyPaint.alpha = 255

            popupTextPaint.textSize = sp(20f * textScale())
            popupTextPaint.typeface = keyTypeface(if (ios) LumenType.regular else LumenType.medium)
            popupTextPaint.color = if (selected) {
                if (ios) (if (theme.isLight) Color.WHITE else Color.WHITE) else theme.accent.onColor()
            } else theme.keyText
            drawCenteredText(canvas, variantChars[i].toString(), popupTextPaint, box.centerX(), box.centerY(), fit = false)
        }
        variantRect.set(rects.first().left, rects.first().top, rects.last().right, rects.first().bottom)
    }

    private fun drawPanel(canvas: Canvas, now: Long, animBase: Long) {
        val current = panel ?: return
        val appear = if (config.animation == 0) 1f else easeOutCubic(clamp01((now - modeChangeTime) / 260f))
        val slide = (1f - appear) * dp(18f)
        canvas.save()
        canvas.translate(0f, slide)

        when (current) {
            Panel.EMOJI -> drawEmojiPanel(canvas, now)
            Panel.CLIP -> drawClipPanel(canvas, now)
            Panel.PHRASE -> drawPhrasePanel(canvas, now)
        }

        for (bk in barKeys) drawKey(canvas, bk, now, animBase, allowPopup = false)
        canvas.restore()
    }

    private fun drawEmojiPanel(canvas: Canvas, now: Long) {
        // Category tabs
        for ((i, rect) in emojiTabRects.withIndex()) {
            val active = i == emojiCategory
            val pressed = pressedEmojiTab == i
            val r = rect.height() / 2f
            if (active) {
                keyPaint.shader = null
                keyPaint.color = theme.accent.withAlphaF(if (theme.isIos) 0.18f else 0.28f)
                canvas.drawRoundRect(rect, r, r, keyPaint)
            } else if (pressed) {
                keyPaint.shader = null
                keyPaint.color = theme.keyText.withAlphaF(0.08f)
                canvas.drawRoundRect(rect, r, r, keyPaint)
            }
            val icon = EmojiData.categories.getOrNull(i)?.id ?: "smileys"
            val tint = if (active) theme.accent else theme.keyTextMuted
            iconPaint.color = tint
            iconPaint.strokeWidth = dp(1.6f)
            iconPaint.strokeCap = Paint.Cap.ROUND
            iconPaint.strokeJoin = Paint.Join.ROUND
            drawEmojiCategoryIcon(canvas, icon, rect.centerX(), rect.centerY())
        }

        // Emoji grid for the active category
        val category = EmojiData.categories.getOrNull(emojiCategory) ?: return
        val emojis = category.emojis
        if (emojis.isEmpty()) {
            drawEmptyState(canvas, "emoji", "No recent emojis", "Tap an emoji from any category and it will appear here.")
            return
        }

        val cols = 8
        val rows = 5
        val cellW = emojiGridRect.width() / cols
        val cellH = emojiGridRect.height() / rows
        val size = min(cellW, cellH) * 0.72f * (config.emojiSize / 100f)
        emojiPaint.textSize = size
        emojiPaint.typeface = Typeface.DEFAULT
        val pageSize = cols * rows
        val pageStart = emojiPageOffset.coerceIn(0, (emojis.size - 1).coerceAtLeast(0))
        val visible = emojis.drop(pageStart).take(pageSize)

        for ((idx, emoji) in visible.withIndex()) {
            val i = pageStart + idx
            val appear = if (config.animation == 0) 1f else clamp01((now - modeChangeTime - idx * 8L) / 220f)
            if (appear <= 0f) continue
            val eased = easeOutCubic(appear).coerceAtLeast(0f)
            val cx = emojiGridRect.left + (idx % cols + 0.5f) * cellW
            val cy = emojiGridRect.top + (idx / cols + 0.5f) * cellH
            canvas.save()
            canvas.translate(cx, cy)
            val scale = 0.5f + 0.5f * eased
            canvas.scale(scale, scale)
            if (pressedEmoji == i) {
                val r = min(cellW, cellH) * 0.42f
                miscFillPaint.color = theme.accent.withAlphaF(0.24f * appear)
                canvas.drawCircle(0f, 0f, r, miscFillPaint)
                miscStrokePaint.color = theme.accent.withAlphaF(0.55f * appear)
                miscStrokePaint.strokeWidth = dp(1.5f)
                canvas.drawCircle(0f, 0f, r, miscStrokePaint)
            }
            emojiPaint.alpha = (easeOutCubic(appear) * 255f).toInt().coerceIn(0, 255)
            emojiPaint.color = theme.keyText
            drawCenteredText(canvas, emoji, emojiPaint, 0f, 0f, fit = false)
            canvas.restore()
        }
        emojiPaint.alpha = 255
    }

    private fun drawEmojiCategoryIcon(canvas: Canvas, id: String, cx: Float, cy: Float) {
        when (id) {
            "recent" -> {
                // Clock face
                canvas.drawCircle(cx, cy, dp(6.5f), iconPaint)
                canvas.drawLine(cx, cy - dp(1f), cx, cy + dp(2.5f), iconPaint)
                canvas.drawLine(cx, cy + dp(2.5f), cx + dp(2.5f), cy + dp(2.5f), iconPaint)
            }
            "smileys" -> {
                canvas.drawCircle(cx, cy, dp(6.5f), iconPaint)
                iconFillPaint.color = iconPaint.color
                canvas.drawCircle(cx - dp(2.2f), cy - dp(1.8f), dp(1.1f), iconFillPaint)
                canvas.drawCircle(cx + dp(2.2f), cy - dp(1.8f), dp(1.1f), iconFillPaint)
                tmpRect.set(cx - dp(3.8f), cy - dp(1.8f), cx + dp(3.8f), cy + dp(4.2f))
                canvas.drawArc(tmpRect, 22f, 136f, false, iconPaint)
            }
            "people" -> {
                canvas.drawCircle(cx, cy - dp(2.6f), dp(3f), iconPaint)
                tmpRect.set(cx - dp(6f), cy + dp(1.8f), cx + dp(6f), cy + dp(7.5f))
                canvas.drawArc(tmpRect, 0f, 180f, false, iconPaint)
            }
            "animals" -> {
                // Simple paw / pet face
                canvas.drawCircle(cx, cy, dp(5f), iconPaint)
                canvas.drawCircle(cx - dp(4.5f), cy - dp(3f), dp(2.2f), iconPaint)
                canvas.drawCircle(cx + dp(4.5f), cy - dp(3f), dp(2.2f), iconPaint)
            }
            "food" -> {
                // Apple-ish shape
                tmpRect.set(cx - dp(5f), cy - dp(4f), cx + dp(5f), cy + dp(5f))
                canvas.drawArc(tmpRect, 0f, 360f, false, iconPaint)
                canvas.drawLine(cx + dp(1.5f), cy - dp(4.5f), cx + dp(3.5f), cy - dp(6.5f), iconPaint)
            }
            "activities" -> {
                // Ball
                canvas.drawCircle(cx, cy, dp(6f), iconPaint)
                canvas.drawLine(cx - dp(4.2f), cy - dp(4.2f), cx + dp(4.2f), cy + dp(4.2f), iconPaint)
            }
            "travel" -> {
                // Plane
                canvas.drawLine(cx - dp(6f), cy + dp(2f), cx + dp(6f), cy - dp(2f), iconPaint)
                canvas.drawLine(cx + dp(2f), cy - dp(5f), cx + dp(6f), cy - dp(2f), iconPaint)
                canvas.drawLine(cx + dp(2f), cy - dp(5f), cx + dp(0.5f), cy + dp(1f), iconPaint)
            }
            "objects" -> {
                // Lightbulb / object
                tmpRect.set(cx - dp(3.5f), cy - dp(6f), cx + dp(3.5f), cy + dp(2f))
                canvas.drawArc(tmpRect, 0f, 360f, false, iconPaint)
                canvas.drawLine(cx - dp(3.5f), cy + dp(2f), cx - dp(3.5f), cy + dp(4.5f), iconPaint)
                canvas.drawLine(cx + dp(3.5f), cy + dp(2f), cx + dp(3.5f), cy + dp(4.5f), iconPaint)
                canvas.drawLine(cx - dp(3.5f), cy + dp(4.5f), cx + dp(3.5f), cy + dp(4.5f), iconPaint)
            }
            "symbols" -> {
                // Heart
                val path = Path()
                path.moveTo(cx, cy + dp(3.5f))
                path.cubicTo(cx - dp(6f), cy - dp(2f), cx - dp(6f), cy - dp(6f), cx, cy - dp(3f))
                path.cubicTo(cx + dp(6f), cy - dp(6f), cx + dp(6f), cy - dp(2f), cx, cy + dp(3.5f))
                path.close()
                canvas.drawPath(path, iconPaint)
            }
            "flags" -> {
                // Flag
                canvas.drawLine(cx - dp(5f), cy + dp(6f), cx - dp(5f), cy - dp(6f), iconPaint)
                tmpRect.set(cx - dp(5f), cy - dp(6f), cx + dp(6f), cy + dp(1f))
                canvas.drawRect(tmpRect, iconPaint)
            }
        }
    }

    private fun drawClipPanel(canvas: Canvas, now: Long) {
        if (config.incognito) {
            drawEmptyState(canvas, "clip", "Vault paused in Incognito", "Clipboard capture and history are hidden while private mode is on.")
            return
        }
        if (!config.clipHistory) {
            drawEmptyState(canvas, "clip", "Clipboard history is off", "Turn it on in Theme Studio → Clipboard to keep recent copies in the vault.")
            return
        }
        if (clipHits.isEmpty()) {
            drawEmptyState(canvas, "clip", "Your Clip Vault is empty", "Copy text in any app and it will land here, ready to paste.")
            return
        }
        val active = pressedClip
        for ((index, hit) in clipHits.withIndex()) {
            val appear = if (config.animation == 0) 1f else easeOutCubic(clamp01((now - modeChangeTime - index * 45L) / 260f))
            if (appear <= 0f) continue
            val r = dp(14f)
            val pressed = active?.clip == hit.clip
            canvas.save()
            canvas.translate((1f - appear) * dp(16f), 0f)
            miscFillPaint.color = theme.panel.withAlphaF((if (pressed) 0.96f else 0.74f) * appear)
            canvas.drawRoundRect(hit.card, r, r, miscFillPaint)
            miscStrokePaint.color = if (pressed) theme.accent.withAlphaF(0.55f * appear) else theme.keyText.withAlphaF(0.07f * appear)
            miscStrokePaint.strokeWidth = dp(1f)
            canvas.drawRoundRect(hit.card, r, r, miscStrokePaint)

            // Pinned accent bar
            if (hit.clip.pinned) {
                tmpRect.set(hit.card.left + dp(6f), hit.card.top + dp(11f), hit.card.left + dp(9f), hit.card.bottom - dp(11f))
                miscFillPaint.color = theme.accent.withAlphaF(appear)
                canvas.drawRoundRect(tmpRect, dp(1.5f), dp(1.5f), miscFillPaint)
            }

            val textRect = RectF(hit.card.left + dp(16f), hit.card.top, hit.pin.left - dp(6f), hit.card.bottom)
            miscTextPaint.textSize = sp(13f)
            miscTextPaint.typeface = LumenType.regular
            miscTextPaint.letterSpacing = 0f
            miscTextPaint.color = theme.keyText.withAlphaF(0.93f * appear)
            if (hit.clip.isImage) {
                val bmp = clipBitmap(hit.clip.imagePath)
                if (bmp != null) {
                    val pad = dp(5f)
                    val area = RectF(hit.card.left + dp(14f), hit.card.top + pad, hit.pin.left - dp(6f), hit.card.bottom - pad)
                    val scale = min(area.width() / bmp.width, area.height() / bmp.height)
                    val dw = bmp.width * scale
                    val dh = bmp.height * scale
                    tmpRect.set(area.centerX() - dw / 2f, area.centerY() - dh / 2f, area.centerX() + dw / 2f, area.centerY() + dh / 2f)
                    val save = canvas.save()
                    val clipPath = Path()
                    clipPath.addRoundRect(tmpRect, dp(8f), dp(8f), Path.Direction.CW)
                    canvas.clipPath(clipPath)
                    canvas.drawBitmap(bmp, null, tmpRect, bgScalePaint)
                    canvas.restoreToCount(save)
                } else {
                    drawTextInRect(canvas, hit.clip.displayText(), miscTextPaint, textRect, horizontalPadding = 0f)
                }
            } else {
                val shown = if (config.clipDetectInfo) hit.clip.displayText() else hit.clip.text
                drawTextInRect(canvas, shown.replace("\n", " "), miscTextPaint, textRect, horizontalPadding = 0f)
            }

            // Pin button
            drawPinIcon(canvas, hit.pin.centerX(), hit.pin.centerY(), hit.clip.pinned, (if (hit.clip.pinned) theme.accent else theme.keyTextMuted).withAlphaF(appear))
            // Delete button
            drawTrashIcon(canvas, hit.delete.centerX(), hit.delete.centerY(), theme.keyTextMuted.withAlphaF(appear))
            canvas.restore()
        }
    }

    /** Lazily decodes an image clip into a small thumbnail (max ~480px side). */
    private fun clipBitmap(path: String?): Bitmap? {
        if (path == null) return null
        if (clipBitmaps.containsKey(path)) return clipBitmaps[path]
        val bmp = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            val maxSide = max(bounds.outWidth, bounds.outHeight)
            while (maxSide > 0 && maxSide / sample > 480) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(path, opts)
        }.getOrNull()
        clipBitmaps[path] = bmp
        return bmp
    }

    private fun drawPhrasePanel(canvas: Canvas, now: Long) {
        if (phraseRects.isEmpty()) {
            drawEmptyState(canvas, "phrase", "Your Phrase Deck is empty", "Add quick replies in Theme Studio and they will appear here.")
            return
        }
        for (i in phraseRects.indices) {
            val rect = phraseRects[i]
            val text = config.phrases.getOrNull(i) ?: continue
            val appear = if (config.animation == 0) 1f else clamp01((now - modeChangeTime - i * 38L) / 260f)
            if (appear <= 0f) continue
            val eased = easeOutCubic(appear).coerceAtLeast(0f)
            val pressed = pressedPhrase == i
            val r = dp(14f)
            canvas.save()
            canvas.translate(rect.centerX(), rect.centerY())
            canvas.scale(0.88f + 0.12f * eased, 0.88f + 0.12f * eased)
            canvas.translate(-rect.centerX(), -rect.centerY())
            miscFillPaint.color = theme.panel.withAlphaF((if (pressed) 0.96f else 0.74f) * appear)
            canvas.drawRoundRect(rect, r, r, miscFillPaint)
            miscStrokePaint.color = if (pressed) theme.accent.withAlphaF(0.55f * appear) else theme.keyText.withAlphaF(0.07f * appear)
            miscStrokePaint.strokeWidth = dp(1f)
            canvas.drawRoundRect(rect, r, r, miscStrokePaint)

            // Accent notch
            tmpRect.set(rect.left + dp(7f), rect.top + dp(12f), rect.left + dp(10f), rect.bottom - dp(12f))
            accentPaint.shader = null
            accentPaint.color = theme.accent.mix(theme.accent2, 0.5f)
            accentPaint.alpha = (appear * 255f).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(tmpRect, dp(1.5f), dp(1.5f), accentPaint)

            miscTextPaint.textSize = sp(11.6f)
            miscTextPaint.typeface = LumenType.medium
            miscTextPaint.letterSpacing = 0f
            miscTextPaint.color = theme.keyText.withAlphaF(0.94f * appear)
            val textRect = RectF(rect.left + dp(16f), rect.top, rect.right - dp(9f), rect.bottom)
            drawTextInRect(canvas, text, miscTextPaint, textRect)
            canvas.restore()
        }
    }

    private fun drawEmptyState(canvas: Canvas, icon: String, title: String, subtitle: String) {
        val cx = panelRect.centerX()
        val cy = panelRect.centerY()
        // Icon badge
        val badgeR = dp(24f)
        miscFillPaint.color = theme.accent.withAlphaF(0.14f)
        canvas.drawCircle(cx, cy - dp(40f), badgeR, miscFillPaint)
        iconPaint.color = theme.accent
        iconFillPaint.color = theme.accent
        iconPaint.strokeWidth = dp(1.9f)
        drawToolIcon(canvas, icon, cx, cy - dp(40f))

        miscTextPaint.textSize = sp(14.5f)
        miscTextPaint.typeface = LumenType.bold
        miscTextPaint.letterSpacing = 0f
        miscTextPaint.color = theme.keyText
        drawCenteredText(canvas, title, miscTextPaint, cx, cy + dp(4f), panelRect.width() - dp(32f))

        miscTextPaint.textSize = sp(11.5f)
        miscTextPaint.typeface = LumenType.regular
        miscTextPaint.color = theme.keyTextMuted
        drawCenteredText(canvas, fitText(subtitle, miscTextPaint, panelRect.width() - dp(40f)), miscTextPaint, cx, cy + dp(26f), fit = false)
    }

    private fun drawPinIcon(canvas: Canvas, cx: Float, cy: Float, pinned: Boolean, color: Int) {
        iconPaint.color = color
        iconPaint.strokeWidth = dp(1.7f)
        iconPaint.strokeCap = Paint.Cap.ROUND
        iconPaint.strokeJoin = Paint.Join.ROUND
        val path = Path()
        val s = dp(1f)
        if (pinned) {
            path.moveTo(cx - 5.5f * s, cy - 6f * s)
            path.lineTo(cx + 5.5f * s, cy - 6f * s)
            path.lineTo(cx + 3.2f * s, cy - 1f * s)
            path.lineTo(cx + 3.2f * s, cy + 2f * s)
            path.lineTo(cx - 3.2f * s, cy + 2f * s)
            path.lineTo(cx - 3.2f * s, cy - 1f * s)
            path.close()
            canvas.drawPath(path, iconFillPaint)
            canvas.drawLine(cx, cy + 2f * s, cx, cy + 8f * s, iconPaint)
        } else {
            path.moveTo(cx - 5.5f * s, cy - 6f * s)
            path.lineTo(cx + 5.5f * s, cy - 6f * s)
            path.lineTo(cx + 3.2f * s, cy - 1f * s)
            path.lineTo(cx + 3.2f * s, cy + 2f * s)
            path.lineTo(cx - 3.2f * s, cy + 2f * s)
            path.lineTo(cx - 3.2f * s, cy - 1f * s)
            path.close()
            canvas.drawPath(path, iconPaint)
            canvas.drawLine(cx, cy + 2f * s, cx, cy + 8f * s, iconPaint)
        }
    }

    private fun drawTrashIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        iconPaint.color = color
        iconPaint.strokeWidth = dp(1.7f)
        iconPaint.strokeCap = Paint.Cap.ROUND
        iconPaint.strokeJoin = Paint.Join.ROUND
        val s = dp(1f)
        canvas.drawLine(cx - 6f * s, cy - 4.5f * s, cx + 6f * s, cy - 4.5f * s, iconPaint)
        canvas.drawLine(cx - 2.2f * s, cy - 7f * s, cx + 2.2f * s, cy - 7f * s, iconPaint)
        tmpRect.set(cx - 4.6f * s, cy - 4.5f * s, cx + 4.6f * s, cy + 7.2f * s)
        canvas.drawRoundRect(tmpRect, dp(1.6f), dp(1.6f), iconPaint)
        canvas.drawLine(cx - 1.5f * s, cy - 1.5f * s, cx - 1.5f * s, cy + 4.2f * s, iconPaint)
        canvas.drawLine(cx + 1.5f * s, cy - 1.5f * s, cx + 1.5f * s, cy + 4.2f * s, iconPaint)
    }

    private fun drawTrail(canvas: Canvas, now: Long) {
        // QuickPath-style swipe trail: a clean accent line through the keys the finger has
        // crossed, kept for the whole gesture and faded out briefly after release.
        if (swipeTrail.isNotEmpty()) {
            if (swipeTrailEnd > 0L && now - swipeTrailEnd > SWIPE_TRAIL_FADE_MS) {
                swipeTrail.clear()
                swipeTrailEnd = 0L
            }
            if (swipeTrail.size >= 2) {
                val fade = if (swipeTrailEnd > 0L) {
                    (1f - (now - swipeTrailEnd).toFloat() / SWIPE_TRAIL_FADE_MS).coerceIn(0f, 1f)
                } else {
                    1f
                }
                trailPaint.style = Paint.Style.STROKE
                trailPaint.strokeCap = Paint.Cap.ROUND
                trailPaint.strokeJoin = Paint.Join.ROUND
                trailPaint.strokeWidth = dp(5f)
                trailPaint.color = theme.accent.withAlphaF(0.72f * fade)
                var prevSwipe: TrailPoint? = null
                for (sp in swipeTrail) {
                    val pp = prevSwipe
                    if (pp != null) canvas.drawLine(pp.x, pp.y, sp.x, sp.y, trailPaint)
                    prevSwipe = sp
                }
                trailPaint.strokeWidth = dp(1.8f)
                trailPaint.color = Color.WHITE.withAlphaF(0.40f * fade)
                prevSwipe = null
                for (sp in swipeTrail) {
                    val pp = prevSwipe
                    if (pp != null) canvas.drawLine(pp.x, pp.y, sp.x, sp.y, trailPaint)
                    prevSwipe = sp
                }
                trailPaint.style = Paint.Style.FILL
            }
        }
        // iOS keyboards have no decorative comet/particles. The only trail kept is a thin,
        // clean line that appears while the finger slides across keys.
        while (trailPoints.isNotEmpty() && now - trailPoints.first().time > TRAIL_MS) {
            trailPoints.removeFirst()
        }
        if (trailPoints.size < 2) return
        trailPaint.style = Paint.Style.STROKE
        trailPaint.strokeCap = Paint.Cap.ROUND
        trailPaint.strokeJoin = Paint.Join.ROUND
        var prev: TrailPoint? = null
        for (p in trailPoints) {
            val prevPoint = prev
            if (prevPoint != null) {
                val f = 1f - (now - p.time).toFloat() / TRAIL_MS
                if (f > 0f) {
                    trailPaint.strokeWidth = dp(3.4f)
                    trailPaint.color = theme.accent.withAlphaF(0.34f * f)
                    canvas.drawLine(prevPoint.x, prevPoint.y, p.x, p.y, trailPaint)
                }
            }
            prev = p
        }
        trailPaint.style = Paint.Style.FILL
    }

    private fun drawParticles(canvas: Canvas, now: Long) {
        if (particles.isEmpty()) return
        val iterator = particles.iterator()
        while (iterator.hasNext()) {
            val p = iterator.next()
            val t = (now - p.born).toFloat() / p.life
            if (t >= 1f) {
                iterator.remove()
                continue
            }
            val x = p.x + p.vx * t
            val y = p.y + p.vy * t + 0.5f * dp(70f) * t * t
            val alpha = (1f - t).pow(2)
            trailPaint.color = p.color.withAlphaF(alpha)
            canvas.drawCircle(x, y, p.size * (1f - 0.45f * t), trailPaint)
        }
    }

    private fun drawShocks(canvas: Canvas, now: Long) {
        if (shocks.isEmpty()) return
        val strength = if (theme.isIos) 0.24f else 0.55f
        val iterator = shocks.iterator()
        while (iterator.hasNext()) {
            val shock = iterator.next()
            val t = (now - shock.born) / 380f
            if (t >= 1f) {
                iterator.remove()
                continue
            }
            val r = shock.maxR * (0.35f + 0.65f * easeOutCubic(t))
            trailPaint.style = Paint.Style.STROKE
            trailPaint.strokeWidth = dp(2.4f) * (1f - t)
            trailPaint.color = shock.color.withAlphaF((1f - t).pow(2) * strength)
            canvas.drawCircle(shock.cx, shock.cy, r, trailPaint)
            trailPaint.style = Paint.Style.FILL
        }
    }

    private fun drawThemeWash(canvas: Canvas, now: Long) {
        if (config.animation == 0) return
        val t = (now - themeChangeTime) / 520f
        if (t < 0f || t >= 1f) return
        val fade = (1f - easeOutCubic(t)) * (if (theme.isLight) 0.20f else 0.28f)
        themeWashPaint.alpha = (fade * 255f).toInt().coerceIn(0, 255)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), themeWashPaint)
    }

    private fun drawScrubPill(canvas: Canvas, now: Long) {
        if (!scrubbing) return
        val space = laidKeys.firstOrNull { it.key.id == "space" } ?: return
        val text = when {
            scrubOffset < 0 -> "←  ${-scrubOffset}"
            scrubOffset > 0 -> "${scrubOffset}  →"
            else -> "↔  cursor"
        }
        val w = dp(96f)
        val h = dp(34f)
        val cx = space.rect.centerX()
        val rect = RectF(cx - w / 2f, space.rect.top - h - dp(10f), cx + w / 2f, space.rect.top - dp(10f))
        if (rect.top < dp(2f)) rect.offset(0f, dp(2f) - rect.top)
        val pop = if (config.animation == 0 || scrubStartTime == 0L) 1f else easeOutCubic(clamp01((now - scrubStartTime) / 200f))
        canvas.save()
        canvas.translate(cx, rect.centerY())
        canvas.scale(0.7f + 0.3f * pop, 0.7f + 0.3f * pop)
        canvas.translate(-cx, -rect.centerY())
        keyShadowPaint.color = Color.BLACK.withAlphaF(0.26f)
        tmpRect.set(rect)
        tmpRect.offset(0f, dp(3f))
        canvas.drawRoundRect(tmpRect, h / 2f, h / 2f, keyShadowPaint)
        if (theme.isIos) {
            keyPaint.shader = null
            keyPaint.color = if (theme.isLight) 0xFFFFFFFF.toInt() else 0xFF3A3A3C.toInt()
            canvas.drawRoundRect(rect, h / 2f, h / 2f, keyPaint)
            miscTextPaint.color = theme.keyText
        } else {
            accentPaint.shader = null
            accentPaint.color = theme.accent.mix(theme.accent2, 0.4f)
            accentPaint.alpha = 255
            canvas.drawRoundRect(rect, h / 2f, h / 2f, accentPaint)
            miscTextPaint.color = theme.accent.onColor()
        }
        miscTextPaint.textSize = sp(12.5f)
        miscTextPaint.typeface = LumenType.bold
        miscTextPaint.letterSpacing = 0.02f
        drawCenteredText(canvas, text, miscTextPaint, cx, rect.centerY(), fit = false)
        canvas.restore()
    }

    // ---------------------------------------------------------------------------------------------
    // Touch handling
    // ---------------------------------------------------------------------------------------------

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    // ---------------------------------------------------------------------------------------------
    // Debug overlay: touch points + registered keys
    // ---------------------------------------------------------------------------------------------

    private fun drawDebugOverlay(canvas: Canvas, now: Long) {
        val boxW = min(width.toFloat() - dp(12f), dp(250f))
        tmpRect.set(dp(6f), dp(6f), dp(6f) + boxW, dp(6f) + dp(32f))
        miscFillPaint.color = 0xCC000000.toInt()
        canvas.drawRoundRect(tmpRect, dp(8f), dp(8f), miscFillPaint)
        miscTextPaint.textSize = sp(10f)
        miscTextPaint.typeface = LumenType.medium
        miscTextPaint.letterSpacing = 0f
        miscTextPaint.color = 0xFF9CFF9C.toInt()
        val list = if (registeredKeys.isEmpty()) "—" else registeredKeys.joinToString(" ")
        drawTextInRect(canvas, "keys: $list", miscTextPaint, tmpRect, horizontalPadding = dp(6f))

        for (p in pointers.values) {
            val col = 0xFFFF5252.toInt()
            miscStrokePaint.color = col
            miscStrokePaint.strokeWidth = dp(2f)
            canvas.drawCircle(p.x, p.y, dp(18f), miscStrokePaint)
            miscFillPaint.color = col
            canvas.drawCircle(p.x, p.y, dp(3f), miscFillPaint)
            canvas.drawLine(p.downX, p.downY, p.x, p.y, miscStrokePaint)
            tmpRect.set(p.x + dp(20f), p.y - dp(24f), p.x + dp(118f), p.y - dp(4f))
            miscFillPaint.color = 0xCC000000.toInt()
            canvas.drawRoundRect(tmpRect, dp(5f), dp(5f), miscFillPaint)
            miscTextPaint.textSize = sp(10f)
            miscTextPaint.color = 0xFFFFFFFF.toInt()
            val label = "#${p.id} " + (p.key?.key?.label ?: p.toolId ?: "—")
            drawTextInRect(canvas, label, miscTextPaint, tmpRect, horizontalPadding = dp(4f))
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Touch handling
    // ---------------------------------------------------------------------------------------------

    private fun touchSlopPx(): Float {
        if (swipeTouchSlop <= 0f) {
            swipeTouchSlop = max(dp(8f), ViewConfiguration.get(context).scaledTouchSlop.toFloat())
        }
        return swipeTouchSlop
    }

    private fun recordRegistered(token: String) {
        if (token.isEmpty()) return
        registeredKeys.addLast(token)
        while (registeredKeys.size > 24) registeredKeys.removeFirst()
    }

    private fun isLetterKey(lk: LaidKey?): Boolean {
        val key = lk?.key ?: return false
        return key.type == KeyType.CHAR && key.output.length == 1 && key.output[0].isLetter()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val now = SystemClock.uptimeMillis()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = event.actionIndex
                onPointerDown(event.getPointerId(i), event.getX(i), event.getY(i), now)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    onPointerMove(event.getPointerId(i), event.getX(i), event.getY(i), now)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = event.actionIndex
                onPointerUp(event.getPointerId(i), event.getX(i), event.getY(i), now)
            }
            MotionEvent.ACTION_CANCEL -> onPointerCancel(now)
        }
        return true
    }

    private fun onPointerDown(id: Int, x: Float, y: Float, now: Long) {
        if (pointers.containsKey(id)) return
        lastInteraction = now
        trailPoints.clear()
        if (pointers.isEmpty()) {
            swipeTrail.clear()
            swipeTrailEnd = 0L
        }
        addTrailPoint(x, y, now)

        // A second finger landing is a hard boundary for every finger already down:
        // commit/settle their held key immediately, in press order, so two thumbs never
        // share a swipe, an accent fan or a pending spacebar press.
        if (pointers.isNotEmpty()) {
            for (existing in pointers.values.toList()) {
                commitHeldPointer(existing, now)
            }
        }

        val p = Pointer(id, x, y, now)
        pointers[id] = p

        val tool = toolButtons.firstOrNull { it.rect.contains(x, y) }
        if (tool != null) {
            p.kind = PKind.TOOL
            p.toolId = tool.id
            feedback()
            syncVisuals()
            invalidate()
            return
        }

        val currentPanel = panel
        if (currentPanel != null) {
            if (panelTabs.isNotEmpty() && panelTabs[0].rect.contains(x, y)) {
                val idx = ((x - panelTabs[0].rect.left) / (panelTabs[0].rect.width() / 4f)).toInt().coerceIn(0, 3)
                p.kind = PKind.TAB
                p.toolId = "tab_" + TAB_IDS[idx]
                feedback()
                syncVisuals()
                invalidate()
                return
            }
            val barKey = barKeys.firstOrNull { it.rect.contains(x, y) }
            if (barKey != null) {
                pressKey(p, barKey, x, y, now)
                syncVisuals()
                invalidate()
                return
            }
            when (currentPanel) {
                Panel.EMOJI -> {
                    val tab = emojiTabAt(x, y)
                    if (tab >= 0) {
                        p.kind = PKind.EMOJI_TAB
                        p.emojiTab = tab
                        feedback()
                        syncVisuals()
                        invalidate()
                        return
                    }
                    val idx = emojiIndexAt(x, y)
                    if (idx >= 0) {
                        p.kind = PKind.EMOJI
                        p.emojiIndex = idx
                        feedback()
                        syncVisuals()
                        invalidate()
                    }
                }
                Panel.CLIP -> {
                    val hit = clipHits.firstOrNull { it.card.contains(x, y) }
                    if (hit != null) {
                        p.kind = PKind.CLIP
                        p.clip = hit
                        feedback()
                        syncVisuals()
                        invalidate()
                    }
                }
                Panel.PHRASE -> {
                    val idx = phraseRects.indexOfFirst { it.contains(x, y) }
                    if (idx >= 0) {
                        p.kind = PKind.PHRASE
                        p.phraseIndex = idx
                        feedback()
                        syncVisuals()
                        invalidate()
                    }
                }
            }
            return
        }

        if (stripVisible) {
            val idx = suggestionRects.indexOfFirst { it.contains(x, y) }
            if (idx >= 0) {
                p.kind = PKind.SUGGESTION
                p.suggestionIndex = idx
                syncVisuals()
                invalidate()
                return
            }
        }

        val lk = findKeyAt(x, y) ?: return
        pressKey(p, lk, x, y, now)
        syncVisuals()
        invalidate()
    }

    /**
     * Register a key press immediately on touch-down (commit-on-down preserves fast typing).
     * Space is the exception: it commits on release so cursor scrubbing can cancel it, unless
     * another finger lands first — then [commitHeldPointer] commits it immediately.
     */
    private fun pressKey(p: Pointer, lk: LaidKey, x: Float, y: Float, now: Long) {
        p.kind = PKind.KEY
        p.key = lk
        p.moved = 0f
        if (!p.pressedIds.contains(lk.key.id)) p.pressedIds.add(lk.key.id)
        pressAnims[lk.key.id] = PressAnim(now, x, y)
        feedback(clickKindFor(lk.key))
        noteCharacterPress(lk.key, now)

        when {
            lk.key.type == KeyType.BACKSPACE -> {
                service.onBackspace()
                recordRegistered("⌫")
                p.backspaceRepeat = true
                removeCallbacks(repeatBackspace)
                postDelayed(repeatBackspace, 420L)
            }
            lk.key.id == "space" || lk.key.id == "bar_space" -> {
                p.spacePending = true
                p.scrubbing = false
            }
            lk.key.type == KeyType.EMOJI -> {
                togglePanel(Panel.EMOJI)
                p.done = true
            }
            else -> {
                service.onKey(lk.key)
                recordRegistered(keyToken(lk.key))
                if (isLetterKey(lk) && config.swipeTyping) {
                    p.swipeEligible = true
                    p.swipe.setLength(0)
                    p.swipe.append(lk.key.output.lowercase())
                    p.lastSwipeKeyId = lk.key.id
                }
                if (lk.key.type == KeyType.CHAR) scheduleLongPress(p)
            }
        }
    }

    private fun keyToken(key: Key): String = when (key.type) {
        KeyType.CHAR -> key.label
        KeyType.SPACE -> "␣"
        KeyType.ENTER -> "⏎"
        KeyType.SHIFT -> "⇧"
        KeyType.BACKSPACE -> "⌫"
        KeyType.MODE_NUM -> "?123"
        KeyType.MODE_ABC -> "ABC"
        KeyType.MODE_SYMPAGE -> "#+="
        KeyType.EMOJI -> "☺"
        KeyType.LANGUAGE -> "🌐"
        KeyType.SPACER -> ""
    }

    private fun scheduleLongPress(p: Pointer) {
        val lk = p.key ?: return
        if (lk.key.type != KeyType.CHAR) return
        val runnable = Runnable { onLongPress(p.id) }
        p.longPress = runnable
        postDelayed(runnable, config.longPressMs.toLong())
    }

    private fun cancelLongPress(p: Pointer) {
        p.longPress?.let { removeCallbacks(it) }
        p.longPress = null
    }

    private fun onLongPress(id: Int) {
        val p = pointers[id] ?: return
        if (p.done || p.kind != PKind.KEY || p.swipeStarted) return
        val lk = p.key ?: return
        if (lk.key.type != KeyType.CHAR) return
        if (p.moved > dp(10f)) return
        if (pointers.values.any { it !== p && it.variantActive }) return
        val now = SystemClock.uptimeMillis()
        if (startLongPressAction(p, lk, now)) {
            feedback(ClickKind.LETTER)
            syncVisuals()
            invalidate()
        }
    }

    /**
     * Long-press action for a character key. Base behaviour: open the accent fan for letters
     * that have accented variants. Later stages hook alternate numbers/symbols in here too.
     * Returns true when a visible long-press state was started.
     */
    private fun startLongPressAction(p: Pointer, lk: LaidKey, now: Long): Boolean {
        val label = lk.key.label
        val variants = if (label.length == 1) {
            if (label[0].isLetter()) {
                KeyAlternates.variantsFor(label[0], config.longPressSymbols)
            } else {
                Accents.variantsFor(label[0])
            }
        } else null
        if (variants != null && variants.length > 1) {
            p.variantActive = true
            p.variantLk = lk
            p.variantChars = variants
            p.variantBaseIndex = label[0].let { c -> variants.indexOf(c, ignoreCase = true).coerceAtLeast(0) }
            p.variantSelected = p.variantBaseIndex
            p.variantStart = now
            p.swipeEligible = false
            p.longPress = null
            return true
        }
        return false
    }

    private fun onPointerMove(id: Int, x: Float, y: Float, now: Long) {
        val p = pointers[id] ?: return
        lastInteraction = now
        p.x = x
        p.y = y
        val dx = x - p.downX
        val dy = y - p.downY
        val dist = hypot(dx, dy)
        if (dist > p.moved) p.moved = dist
        if (pointers.size == 1 || p.id == swipePointerId) addTrailPoint(x, y, now)
        if (p.swipeStarted) addSwipeTrailPoint(x, y, now)

        if (p.done) return

        // Flick down on a letter for its digit/symbol alternate.
        if (!p.variantActive && p.kind == PKind.KEY && config.flickDownSymbols) {
            val fk = p.key
            if (fk != null && fk.key.type == KeyType.CHAR && fk.key.label.length == 1 && fk.key.label[0].isLetter() &&
                p.swipe.length <= 1
            ) {
                val threshold = dp(KeyAlternates.flickThresholdDp(config.flickSensitivity))
                if (dy > threshold && dy > abs(dx) * 1.5f && abs(dx) < dp(26f)) {
                    val alt = KeyAlternates.alternateFor(fk.key.label[0])
                    if (alt != null) {
                        cancelLongPress(p)
                        service.replaceLastCharacter(alt.toString())
                        recordRegistered(alt.toString())
                        feedback(ClickKind.LETTER)
                        p.done = true
                        p.swipeEligible = false
                        releaseKeyVisual(p, fk.key.id, now)
                        syncVisuals()
                        invalidate()
                        return
                    }
                }
            }
        }

        // Accent fan: slide horizontally over the bubbles to pick a variant.
        if (p.variantActive) {
            val rects = variantFanRects()
            if (rects.isNotEmpty()) {
                val idx = rects.indexOfFirst { x >= it.left && x <= it.right }
                if (idx >= 0 && idx != p.variantSelected) {
                    p.variantSelected = idx
                    feedback(ClickKind.LETTER)
                    syncVisuals()
                }
            }
            invalidate()
            return
        }

        when (p.kind) {
            PKind.TOOL -> {
                val btn = toolButtons.firstOrNull { it.id == p.toolId }
                if (btn == null || !btn.rect.contains(x, y)) {
                    p.done = true
                    syncVisuals()
                    invalidate()
                }
                return
            }
            PKind.TAB -> {
                if (!panelTabsRect.contains(x, y)) {
                    p.done = true
                    syncVisuals()
                    invalidate()
                }
                return
            }
            PKind.EMOJI_TAB -> {
                if (emojiTabAt(x, y) != p.emojiTab) {
                    p.emojiTab = -1
                    p.done = true
                    syncVisuals()
                    invalidate()
                }
                return
            }
            PKind.EMOJI -> {
                if (emojiIndexAt(x, y) != p.emojiIndex) {
                    p.emojiIndex = -1
                    p.done = true
                    syncVisuals()
                    invalidate()
                }
                return
            }
            PKind.CLIP -> {
                val hit = p.clip
                if (hit != null && !hit.card.contains(x, y)) {
                    p.clip = null
                    p.done = true
                    syncVisuals()
                    invalidate()
                }
                return
            }
            PKind.PHRASE -> {
                if (phraseRects.getOrNull(p.phraseIndex)?.contains(x, y) != true) {
                    p.done = true
                    syncVisuals()
                    invalidate()
                }
                return
            }
            PKind.SUGGESTION -> {
                if (suggestionRects.getOrNull(p.suggestionIndex)?.contains(x, y) != true) {
                    p.done = true
                    syncVisuals()
                    invalidate()
                }
                return
            }
            PKind.KEY -> Unit
            PKind.NONE -> return
        }

        val pk = p.key ?: return
        val slop = touchSlopPx()

        // Spacebar: hold and slide to scrub the cursor. It commits on release.
        if (pk.key.id == "space" || pk.key.id == "bar_space") {
            if (!p.scrubbing && abs(x - p.downX) > dp(9f)) {
                if (pointers.values.none { it !== p && it.scrubbing }) {
                    p.scrubbing = true
                    scrubOffset = 0
                    scrubStartTime = now
                    service.scrubBegin()
                }
            }
            if (p.scrubbing) {
                val target = ((x - p.downX) / dp(9f)).toInt()
                scrubOffset = service.scrubMove(target)
                syncVisuals()
                invalidate()
            }
            return
        }

        // Swipe typing: only after travelling past the slop does crossing another letter
        // start a swipe. Tiny jitter below the slop never turns a tap into a swipe.
        if (p.swipeEligible && config.swipeTyping && panel == null) {
            if (!GestureRules.pastSwipeSlop(p.moved, slop)) return
            val over = findKeyAt(x, y, likelyBias = false)
            if (!p.swipeStarted) {
                if (over != null && over !== pk && isLetterKey(over) && (swipePointerId == -1 || swipePointerId == p.id)) {
                    p.swipeStarted = true
                    swipePointerId = p.id
                    cancelLongPress(p)
                    swipeTrail.clear()
                    swipeTrailEnd = 0L
                    addSwipeTrailPoint(p.downX, p.downY, p.downTime)
                    addSwipeTrailPoint(x, y, now)
                    releaseKeyVisual(p, pk.key.id, now)
                    p.lastSwipeKeyId = over.key.id
                    p.swipe.append(over.key.output.lowercase())
                    p.key = over
                    if (!p.pressedIds.contains(over.key.id)) p.pressedIds.add(over.key.id)
                    pressAnims[over.key.id] = PressAnim(now, x, y)
                    invalidate()
                }
            } else if (over != null && isLetterKey(over) && over.key.id != p.lastSwipeKeyId) {
                releaseKeyVisual(p, pk.key.id, now)
                p.lastSwipeKeyId = over.key.id
                p.swipe.append(over.key.output.lowercase())
                p.key = over
                if (!p.pressedIds.contains(over.key.id)) p.pressedIds.add(over.key.id)
                pressAnims[over.key.id] = PressAnim(now, x, y)
                invalidate()
            }
            if (p.swipeStarted) addSwipeTrailPoint(x, y, now)
            return
        }

        // Normal held key: only cancel once the finger has clearly left it (slop ignores jitter).
        if (pk.key.type != KeyType.BACKSPACE) {
            hitRect(pk, tmpRect)
            if (!GestureRules.withinTapSlop(p.moved, slop) && !tmpRect.contains(x, y)) {
                cancelPointerKey(p, now)
            }
        }
    }

    private fun finishVariant(p: Pointer, commit: Boolean, now: Long) {
        val chosen = p.variantChars.getOrNull(p.variantSelected)
        val base = p.variantChars.getOrNull(p.variantBaseIndex)
        val hadVariant = p.variantActive
        p.variantActive = false
        p.variantLk = null
        if (hadVariant && commit && chosen != null && chosen != base) {
            feedback(ClickKind.LETTER)
            service.replaceLastCharacter(chosen.toString())
            recordRegistered(chosen.toString())
        }
        p.done = true
        p.swipeEligible = false
    }

    private fun finishSwipe(p: Pointer, now: Long, commit: Boolean) {
        val path = p.swipe.toString()
        swipeTrailEnd = now
        p.swipeStarted = false
        p.swipeEligible = false
        p.done = true
        if (swipePointerId == p.id) swipePointerId = -1
        p.key?.key?.id?.let { releaseKeyVisual(p, it, now) }
        if (commit && config.swipeTyping && path.length >= 2) {
            feedback(ClickKind.LETTER)
            service.commitSwipe(path)
            recordRegistered(path)
        }
    }

    /**
     * Called for every finger already down when a new finger lands. Settles/commits their
     * held key immediately, in press order, so a half-held space, accent fan or swipe is
     * never lost and never swallows the new finger's touch.
     */
    private fun commitHeldPointer(p: Pointer, now: Long) {
        if (p.done) return
        cancelLongPress(p)
        if (p.variantActive) {
            finishVariant(p, commit = true, now)
            releaseVisual(p, now)
            return
        }
        if (p.swipeStarted) {
            finishSwipe(p, now, commit = true)
            releaseVisual(p, now)
            return
        }
        p.swipeEligible = false
        if (p.spacePending) {
            p.spacePending = false
            p.done = true
            if (p.scrubbing) {
                p.scrubbing = false
                service.scrubEnd()
                scrubOffset = 0
            } else {
                service.onSpace()
                recordRegistered("␣")
            }
            releaseVisual(p, now)
        }
    }

    private fun onPointerUp(id: Int, x: Float, y: Float, now: Long) {
        val p = pointers.remove(id) ?: return
        lastInteraction = now
        p.x = x
        p.y = y
        cancelLongPress(p)

        when {
            p.variantActive -> finishVariant(p, commit = true, now)
            p.swipeStarted -> finishSwipe(p, now, commit = true)
            p.done -> Unit
            else -> finishPointerAction(p, x, y, now)
        }

        if (swipePointerId == id) swipePointerId = -1
        releaseVisual(p, now)
        stopBackspaceRepeatIfIdle()
        syncVisuals()
        invalidate()
    }

    private fun finishPointerAction(p: Pointer, x: Float, y: Float, now: Long) {
        when (p.kind) {
            PKind.TOOL -> {
                val toolId = p.toolId ?: return
                val btn = toolButtons.firstOrNull { it.id == toolId }
                if (btn != null && btn.rect.contains(x, y)) {
                    feedback()
                    handleTool(toolId)
                }
            }
            PKind.TAB -> {
                val toolId = p.toolId ?: return
                val idx = TAB_IDS.indexOf(toolId.removePrefix("tab_"))
                val rect = panelTabsRect.takeIf { it.width() > 0f }
                if (idx >= 0 && rect != null && rect.contains(x, y)) {
                    val segLeft = rect.left + rect.width() / 4f * idx
                    val segRight = rect.left + rect.width() / 4f * (idx + 1)
                    if (x in segLeft..segRight) {
                        feedback()
                        handleTool(TAB_IDS[idx])
                    }
                }
            }
            PKind.EMOJI_TAB -> {
                val tab = p.emojiTab
                if (tab >= 0 && emojiTabAt(x, y) == tab) {
                    feedback()
                    emojiCategory = tab
                    emojiPageOffset = 0
                }
            }
            PKind.EMOJI -> {
                val idx = p.emojiIndex
                if (idx >= 0 && emojiIndexAt(x, y) == idx) {
                    feedback()
                    val emoji = EmojiData.categories.getOrNull(emojiCategory)?.emojis?.getOrNull(idx)
                    if (emoji != null) {
                        service.commitEmoji(emoji)
                        recordRegistered(emoji)
                    }
                }
            }
            PKind.CLIP -> {
                val hit = p.clip ?: return
                when {
                    hit.pin.contains(x, y) -> {
                        feedback()
                        service.toggleClipPin(hit.clip)
                        recompute()
                    }
                    hit.delete.contains(x, y) -> {
                        feedback()
                        service.removeClip(hit.clip)
                        recompute()
                    }
                    hit.card.contains(x, y) -> {
                        feedback()
                        service.commitClipItem(hit.clip)
                        closePanelAndReturn()
                    }
                }
            }
            PKind.PHRASE -> {
                val idx = p.phraseIndex
                if (idx >= 0 && phraseRects.getOrNull(idx)?.contains(x, y) == true) {
                    val phrase = config.phrases.getOrNull(idx)
                    if (phrase != null) {
                        feedback()
                        service.commitPhrase(phrase)
                        closePanelAndReturn()
                    }
                }
            }
            PKind.SUGGESTION -> {
                val idx = p.suggestionIndex
                if (idx >= 0 && suggestionRects.getOrNull(idx)?.contains(x, y) == true) {
                    feedback()
                    suggestionFlashIndex = idx
                    suggestionFlashTime = now
                    val rect = suggestionRects.getOrNull(idx)
                    if (rect != null) {
                        spawnShock(rect.centerX(), rect.centerY(), now, if (theme.isIos) theme.keyText else theme.accent)
                    }
                    service.applyStripItem(idx)
                }
            }
            PKind.KEY -> {
                val pk = p.key ?: return
                if (pk.key.id == "space" || pk.key.id == "bar_space") {
                    if (p.scrubbing) {
                        p.scrubbing = false
                        service.scrubEnd()
                        scrubOffset = 0
                    } else if (p.spacePending) {
                        hitRect(pk, tmpRect)
                        val inZone = x >= tmpRect.left - dp(12f) && x <= tmpRect.right + dp(12f) &&
                            y >= tmpRect.top - dp(24f) && y <= tmpRect.bottom + dp(24f)
                        if (inZone) {
                            service.onSpace()
                            recordRegistered("␣")
                        }
                    }
                }
                // Characters, Enter, Shift and mode keys already fired on touch-down.
            }
            PKind.NONE -> Unit
        }
    }

    private fun onPointerCancel(now: Long) {
        for (p in pointers.values) {
            cancelLongPress(p)
            if (p.scrubbing) {
                p.scrubbing = false
                service.scrubEnd()
                scrubOffset = 0
            }
            releaseVisual(p, now)
        }
        pointers.clear()
        swipePointerId = -1
        removeCallbacks(repeatBackspace)
        syncVisuals()
        invalidate()
    }

    private fun cancelPointerKey(p: Pointer, now: Long) {
        val pk = p.key ?: return
        cancelLongPress(p)
        releaseKeyVisual(p, pk.key.id, now)
        p.key = null
        p.done = true
        p.swipeEligible = false
        p.spacePending = false
        if (p.scrubbing) {
            p.scrubbing = false
            service.scrubEnd()
            scrubOffset = 0
        }
        if (p.backspaceRepeat) p.backspaceRepeat = false
        stopBackspaceRepeatIfIdle()
    }

    private fun stopBackspaceRepeatIfIdle() {
        if (pointers.values.none { it.backspaceRepeat && !it.done }) removeCallbacks(repeatBackspace)
    }

    /** End the visual press for a key unless another finger is still holding it. */
    private fun releaseKeyVisual(p: Pointer, keyId: String, now: Long) {
        val stillHeld = pointers.values.any { it !== p && it.pressedIds.contains(keyId) && !it.done }
        if (!stillHeld) pressAnims[keyId]?.upTime = now
    }

    private fun releaseVisual(p: Pointer, now: Long) {
        for (id in p.pressedIds) releaseKeyVisual(p, id, now)
        p.pressedIds.clear()
    }

    /** Mirror per-pointer state into the single fields the draw pass reads. */
    private fun syncVisuals() {
        val list = pointers.values
        pressedKey = list.lastOrNull { it.kind == PKind.KEY && !it.done }?.key
        pressedTool = list.lastOrNull { (it.kind == PKind.TOOL || it.kind == PKind.TAB) && !it.done }?.toolId
        pressedSuggestion = list.lastOrNull { it.kind == PKind.SUGGESTION && !it.done }?.suggestionIndex ?: -1
        pressedEmojiTab = list.lastOrNull { it.kind == PKind.EMOJI_TAB && !it.done }?.emojiTab ?: -1
        pressedEmoji = list.lastOrNull { it.kind == PKind.EMOJI && !it.done }?.emojiIndex ?: -1
        pressedClip = list.lastOrNull { it.kind == PKind.CLIP && !it.done }?.clip
        pressedPhrase = list.lastOrNull { it.kind == PKind.PHRASE && !it.done }?.phraseIndex ?: -1
        val vp = list.lastOrNull { it.variantActive }
        variantActive = vp != null
        variantLk = vp?.variantLk
        variantChars = vp?.variantChars ?: ""
        variantSelected = vp?.variantSelected ?: 0
        variantBaseIndex = vp?.variantBaseIndex ?: 0
        variantStartTime = vp?.variantStart ?: 0L
        scrubbing = list.any { it.scrubbing }
    }

    private fun handleTool(id: String) {
        when (id) {
            "clip" -> togglePanel(Panel.CLIP)
            "phrase" -> togglePanel(Panel.PHRASE)
            "emoji" -> togglePanel(Panel.EMOJI)
            "onehand" -> {
                val next = (config.oneHand + 1) % 3
                prefs.oneHand = next
                config = config.copy(oneHand = next)
                modeChangeTime = SystemClock.uptimeMillis()
                clearPressedState()
                pressAnims.clear()
                recompute()
                invalidate()
            }
            "settings" -> service.openSettings()
        }
    }

    private fun togglePanel(target: Panel) {
        measuredHeight = 0
        panel = if (panel == target) null else target
        modeChangeTime = SystemClock.uptimeMillis()
        lastInteraction = modeChangeTime
        clearPressedState()
        pressAnims.clear()
        recompute()
        invalidate()
    }

    private fun closePanelAndReturn() {
        panel = null
        modeChangeTime = SystemClock.uptimeMillis()
        clearPressedState()
        pressAnims.clear()
        recompute()
        invalidate()
    }

    private fun clearPressedState() {
        for (p in pointers.values) cancelLongPress(p)
        pointers.clear()
        swipePointerId = -1
        pressedKey = null
        pressedTool = null
        pressedSuggestion = -1
        pressedEmojiTab = -1
        pressedEmoji = -1
        pressedClip = null
        pressedPhrase = -1
        variantActive = false
        variantLk = null
        variantChars = ""
        variantSelected = 0
        if (scrubbing) {
            scrubbing = false
            service.scrubEnd()
            scrubOffset = 0
        }
        removeCallbacks(repeatBackspace)
        val now = SystemClock.uptimeMillis()
        for ((_, pa) in pressAnims) if (pa.upTime == 0L) pa.upTime = now
    }

    private fun emojiIndexAt(x: Float, y: Float): Int {
        if (!emojiGridRect.contains(x, y)) return -1
        val cols = 8
        val rows = 5
        val col = ((x - emojiGridRect.left) / (emojiGridRect.width() / cols)).toInt().coerceIn(0, cols - 1)
        val row = ((y - emojiGridRect.top) / (emojiGridRect.height() / rows)).toInt().coerceIn(0, rows - 1)
        val idx = emojiPageOffset + row * cols + col
        val emojis = EmojiData.categories.getOrNull(emojiCategory)?.emojis ?: return -1
        return if (idx in emojis.indices) idx else -1
    }

    private fun emojiTabAt(x: Float, y: Float): Int {
        for ((i, rect) in emojiTabRects.withIndex()) {
            if (rect.contains(x, y)) return i
        }
        return -1
    }

    // ---------------------------------------------------------------------------------------------
    // Feedback & effects
    // ---------------------------------------------------------------------------------------------

    private fun feedback(kind: ClickKind = ClickKind.SPECIAL) {
        if (config.haptics) {
            if (!playHaptic(config.hapticStrength)) {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
        }
        if (config.sound) {
            service.playKeySound(kind)
        }
    }

    /** Short vibration scaled by the user's strength setting (0..100). */
    private fun playHaptic(strength: Int): Boolean {
        val v = vibrator ?: return false
        return runCatching {
            if (!v.hasVibrator()) return@runCatching false
            val amp = (strength * 255 / 100).coerceIn(1, 255)
            val ms = (8 + strength * 0.07f).toLong().coerceIn(8L, 18L)
            v.vibrate(VibrationEffect.createOneShot(ms, amp))
            true
        }.getOrDefault(false)
    }

    /** Maps a laid-out key to the recorded click that the iPhone keyboard plays for it. */
    private fun clickKindFor(key: Key): ClickKind = when {
        key.type == KeyType.SPACE -> ClickKind.SPACE
        key.type == KeyType.CHAR -> ClickKind.LETTER
        else -> ClickKind.SPECIAL
    }

    private fun noteCharacterPress(key: Key, now: Long) {
        if (config.incognito) return
        if (key.type == KeyType.CHAR || key.type == KeyType.SPACE) {
            keyTimes.addLast(now)
            while (keyTimes.size > 80) keyTimes.removeFirst()
        }
    }

    private fun addTrailPoint(x: Float, y: Float, now: Long) {
        if (config.animation == 0) return
        trailPoints.addLast(TrailPoint(x, y, now))
        val limit = (28 * quality).toInt().coerceAtLeast(8)
        while (trailPoints.size > limit) trailPoints.removeFirst()
    }

    private fun addSwipeTrailPoint(x: Float, y: Float, now: Long) {
        val last = swipeTrail.lastOrNull()
        if (last != null && hypot(x - last.x, y - last.y) < dp(1.5f)) return
        swipeTrail.add(TrailPoint(x, y, now))
        while (swipeTrail.size > 180) swipeTrail.removeAt(0)
    }

    // iOS keyboards stay visually quiet: no confetti, no shockwaves, no release bursts.
    // The bodies are intentionally empty; calls remain so future styles can opt back in.
    private fun spawnParticles(cx: Float, cy: Float, now: Long) = Unit
    private fun spawnShock(cx: Float, cy: Float, now: Long, color: Int) = Unit
    private fun spawnReleaseBurst(cx: Float, cy: Float, now: Long) = Unit

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(repeatBackspace)
        dotBitmap?.recycle()
        dotBitmap = null
    }

    companion object {
        private const val PAD_TOP = 4f
        private const val PAD_BOTTOM = 8f
        private const val TOOLBAR_H = 40f
        private const val STRIP_H = 40f
        private const val PANEL_TABS_H = 40f
        private const val PANEL_BAR_H = 44f
        private const val BAR_GAP = 6f
        private const val CLIP_VISIBLE = 4
        private const val TRAIL_MS = 190L
        private const val SWIPE_TRAIL_FADE_MS = 320L
        private val TAB_IDS = arrayOf("emoji", "clip", "phrase", "settings")

        /** Room reserved under the keys for the gesture bar / navigation buttons. */
        private const val IF_COMPACT_MIN_H = 168f

        /** Height the keyboard would like, in dp, for the current configuration. */
        fun naturalHeightDp(
            cfg: LumenConfig,
            panelOpen: Boolean = false,
            landscape: Boolean = false
        ): Float {
            val margin = 6f + PAD_TOP + PAD_BOTTOM
            if (panelOpen) {
                return margin + TOOLBAR_H + 6f + PANEL_TABS_H + 6f + PANEL_BAR_H + BAR_GAP + 186f
            }
            // Letters and every symbol slide use the same number of rows, so one height fits all
            // and the keys always sit flush above the navigation bar.
            val punctuationRow = if (cfg.iosLayout && landscape) 1 else 0
            val rows = (if (cfg.numberRow) 5 else 4) + punctuationRow
            val header = if (cfg.toolbarVisible) TOOLBAR_H + 4f else 0f
            val strip = if (cfg.suggestions) STRIP_H + (if (cfg.iosLayout) 9f else 4f) else 2f
            return margin + header + strip +
                rows * cfg.keyHeightDp +
                (rows - 1) * cfg.rowGapDp
        }

        /** Largest share of the screen the keyboard may take, in dp. */
        fun maxHeightDp(cfg: android.content.res.Configuration, widthDp: Float): Float {
            val screenH = cfg.screenHeightDp.toFloat().takeIf { it > 0f } ?: 640f
            val landscape = cfg.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val short = screenH < 480f || widthDp > screenH
            val fraction = when {
                short || landscape -> 0.62f
                screenH < 560f -> 0.46f
                else -> 0.50f
            }
            return (screenH * fraction).coerceIn(120f, 420f)
        }

        fun requiredHeightPx(context: Context, cfg: LumenConfig, panelOpen: Boolean = false): Int {
            val wDp = context.resources.configuration.screenWidthDp.toFloat()
            val landscape = context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val natural = naturalHeightDp(cfg, panelOpen, landscape)
            val capped = min(natural, maxHeightDp(context.resources.configuration, wDp))
            return context.dpInt(capped)
        }

        /** Room taken by system bars and the IME window insets at the bottom of the screen. */
        fun bottomGapPx(context: Context, topInset: Int, bottomInset: Int, screenHeightPx: Int): Int {
            val insets = (if (bottomInset > 0) bottomInset else topInset)
                .coerceAtMost((screenHeightPx * 0.35f).toInt())
            return insets + context.dpInt(4f)
        }
    }
}
