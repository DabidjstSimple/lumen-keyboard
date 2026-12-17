package com.lumen.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioManager
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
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

    private data class LaidKey(val key: Key, val rect: RectF, val index: Int, val row: Int)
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
    private var symbols: Boolean = false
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
    private val suggestionRects = mutableListOf<RectF>()
    private val laidKeys = mutableListOf<LaidKey>()
    private val barKeys = mutableListOf<LaidKey>()
    private val clipHits = mutableListOf<ClipHit>()
    private val phraseRects = mutableListOf<RectF>()
    private val tmpRect = RectF()
    private val tmpRect2 = RectF()

    // Interaction state
    private var activePointerId = -1
    private var pressedKey: LaidKey? = null
    private var pressedTool: String? = null
    private var pressedSuggestion: Int = -1
    private var pressedEmoji: Int = -1
    private var pressedClip: ClipHit? = null
    private var pressedPhrase: Int = -1
    private var spaceDownX = 0f
    private var scrubbing = false
    private var scrubOffset = 0
    private var scrubStartTime = 0L
    private var popupCandidate: LaidKey? = null
    private val pressAnims = HashMap<String, PressAnim>()
    private val trailPoints = ArrayDeque<TrailPoint>()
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
    private val emojiPaint = textPaint(Color.WHITE, 24f, Typeface.DEFAULT, Paint.Align.CENTER)
    private val popupTextPaint = textPaint(Color.WHITE, 24f, LumenType.bold, Paint.Align.CENTER)
    private val clipIconPaint = strokePaint(Color.WHITE, 2f)
    private val audioManager: AudioManager? by lazy {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    private val repeatBackspace = object : Runnable {
        override fun run() {
            val pk = pressedKey
            if (pk?.key?.type == KeyType.BACKSPACE) {
                service.onBackspace()
                lastInteraction = SystemClock.uptimeMillis()
                invalidate()
                postDelayed(this, 62L)
            }
        }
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
        val previousTheme = theme.id
        config = prefs.config()
        theme = config.theme
        if (previousTheme != theme.id) themeChangeTime = SystemClock.uptimeMillis()
        if (resetMode) {
            symbols = false
            panel = null
        }
        clearPressedState()
        pressAnims.clear()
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

    fun showSymbols(show: Boolean) {
        val targetSymbols = show
        if (symbols == targetSymbols && panel == null) return
        symbols = targetSymbols
        panel = null
        modeChangeTime = SystemClock.uptimeMillis()
        lastInteraction = modeChangeTime
        clearPressedState()
        pressAnims.clear()
        recompute()
        invalidate()
    }

    fun showLetters() {
        if (!symbols && panel == null) return
        symbols = false
        panel = null
        modeChangeTime = SystemClock.uptimeMillis()
        lastInteraction = modeChangeTime
        clearPressedState()
        pressAnims.clear()
        recompute()
        invalidate()
    }

    fun onSuggestionsChanged() {
        suggestionsTime = SystemClock.uptimeMillis()
        invalidate()
    }

    fun onClipsChanged() {
        if (panel == Panel.CLIP) {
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

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildPaints()
        recompute()
    }

    private fun recompute() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val padH = dp(7f)
        val fullW = w - padH * 2f
        contentWidth = when (config.oneHand) {
            0 -> min(fullW, dp(560f))
            else -> fullW * 0.84f
        }
        contentLeft = when (config.oneHand) {
            1 -> padH
            2 -> w - padH - contentWidth
            else -> (w - contentWidth) / 2f
        }

        toolbarRect.set(contentLeft, dp(PAD_TOP), contentLeft + contentWidth, dp(PAD_TOP + TOOLBAR_H))
        val toolbarBottom = toolbarRect.bottom
        stripVisible = panel == null && config.suggestions
        if (stripVisible) {
            stripRect.set(contentLeft, toolbarBottom + dp(4f), contentLeft + contentWidth, toolbarBottom + dp(4f + STRIP_H))
            rowsTop = stripRect.bottom + dp(4f)
        } else {
            stripRect.setEmpty()
            rowsTop = toolbarBottom + dp(6f)
        }
        rowH = dp(config.keyHeightDp.toFloat())

        // Toolbar buttons
        toolButtons.clear()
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

        // Suggestions
        suggestionRects.clear()
        if (stripVisible) {
            val gap = dp(6f)
            val pillW = (stripRect.width() - gap * 2f) / 3f
            for (i in 0..2) {
                val left = stripRect.left + i * (pillW + gap)
                suggestionRects.add(RectF(left, stripRect.top, left + pillW, stripRect.bottom))
            }
        }

        // Keys
        laidKeys.clear()
        if (panel == null) {
            layoutRows(Layouts.rows(symbols, config.numberRow), rowsTop, laidKeys)
        }

        // Panel + bottom bar
        val bottom = h - dp(PAD_BOTTOM)
        barRect.set(contentLeft, bottom - dp(PANEL_BAR_H), contentLeft + contentWidth, bottom)
        panelRect.set(contentLeft, toolbarBottom + dp(6f), contentLeft + contentWidth, barRect.top - dp(BAR_GAP))
        emojiGridRect.set(panelRect)
        barKeys.clear()
        if (panel != null) {
            val weights = floatArrayOf(1.5f, 3.0f, 1.5f)
            val keys = listOf(
                Key("bar_abc", "ABC", KeyType.MODE_ABC, weight = 1.5f),
                Key("bar_space", "space", KeyType.SPACE, weight = 3.0f),
                Key("bar_backspace", "backspace", KeyType.BACKSPACE, weight = 1.5f)
            )
            val unit = (barRect.width() - dp(KEY_GAP) * (weights.size - 1)) / weights.sum()
            var x = barRect.left
            for (i in keys.indices) {
                val kw = unit * weights[i]
                barKeys.add(LaidKey(keys[i], RectF(x, barRect.top, x + kw, barRect.bottom), i, 0))
                x += kw + dp(KEY_GAP)
            }
        }

        // Clipboard hits
        clipHits.clear()
        if (panel == Panel.CLIP && !config.incognito) {
            val clips = service.clipStore.all().take(CLIP_VISIBLE)
            if (clips.isNotEmpty()) {
                val gap = dp(6f)
                val itemH = (panelRect.height() - gap * (CLIP_VISIBLE - 1)) / CLIP_VISIBLE
                for (i in clips.indices) {
                    val top = panelRect.top + i * (itemH + gap)
                    val card = RectF(panelRect.left, top, panelRect.right, top + itemH)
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
                    val top = panelRect.top + row * (cellH + gy)
                    phraseRects.add(RectF(left, top, left + cellW, top + cellH))
                }
            }
        }
    }

    private fun layoutRows(rows: List<KeyRow>, startY: Float, out: MutableList<LaidKey>) {
        var y = startY
        var index = 0
        val gapX = dp(KEY_GAP)
        for ((rowIndex, row) in rows.withIndex()) {
            val totalWeight = row.keys.sumOf { it.weight.toDouble() }.toFloat()
            val unit = (contentWidth - gapX * (row.keys.size - 1)) / totalWeight
            var x = contentLeft
            for (key in row.keys) {
                val kw = unit * key.weight
                if (key.type != KeyType.SPACER) {
                    out.add(LaidKey(key, RectF(x, y, x + kw, y + rowH), index, rowIndex))
                    index++
                }
                x += kw + gapX
            }
            y += rowH + dp(ROW_GAP)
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
        invalidate()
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

        // Sliding 8-second window for WPM and flow.
        while (keyTimes.isNotEmpty() && now - keyTimes.first() > 8000L) keyTimes.removeFirst()
        wpmShown = (keyTimes.size * 1.5f).roundToInt().coerceIn(0, 160)
        val targetFlow = if (config.incognito) 0.25f else (wpmShown / 68f).coerceIn(0f, 1f)
        flow += (targetFlow - flow) * 0.07f
        if (config.animation == 0) flow *= 0.5f

        drawBackground(canvas, now)
        drawThemeWash(canvas, now)
        drawToolbar(canvas, now)

        val animBase = max(openTime, modeChangeTime)
        if (panel == null) {
            if (stripVisible) drawSuggestions(canvas, now)
            popupCandidate = null
            for (lk in laidKeys) drawKey(canvas, lk, now, animBase, allowPopup = true)
            drawPopup(canvas, now)
        } else {
            drawPanel(canvas, now, animBase)
            popupCandidate = null
        }

        drawTrail(canvas, now)
        drawParticles(canvas, now)
        drawShocks(canvas, now)
        drawScrubPill(canvas, now)

        if (isAttachedToWindow) {
            val busy = visible && (
                now - lastInteraction < 2200L ||
                    hasActivePress(now) ||
                    particles.isNotEmpty() ||
                    trailPoints.isNotEmpty() ||
                    shocks.isNotEmpty() ||
                    now - openTime < 700L ||
                    now - modeChangeTime < 420L ||
                    now - themeChangeTime < 520L ||
                    now - suggestionsTime < 360L
                )
            if (busy) postInvalidateOnAnimation() else postInvalidateDelayed(70L)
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
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val t = now / 1000f
        val level = config.animation
        val energy = if (level == 0) 0.45f else 0.62f + flow * 0.55f + level * 0.05f
        val speed = 0.05f + flow * 0.11f + level * 0.008f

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
        val flowBoost = 0.55f + flow * 0.7f
        blobPaint1.alpha = (255f * base * energy * flowBoost * 0.52f).toInt().coerceIn(0, 255)
        blobPaint2.alpha = (255f * base * energy * flowBoost * 0.46f).toInt().coerceIn(0, 255)
        blobPaint3.alpha = (255f * base * energy * flowBoost * 0.36f).toInt().coerceIn(0, 255)
        drawBlob(canvas, blobPaint1, x1, y1)
        drawBlob(canvas, blobPaint2, x2, y2)
        drawBlob(canvas, blobPaint3, x3, y3)

        dotBitmap?.let { canvas.drawBitmap(it, 0f, 0f, null) }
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
            accentPaint.shader = LinearGradient(-dp(7f), -dp(7f), dp(7f), dp(7f), theme.accent, theme.accent2, Shader.TileMode.CLAMP)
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
                accentPaint.shader = LinearGradient(btn.rect.left, btn.rect.top, btn.rect.right, btn.rect.bottom, theme.accent, theme.accent2, Shader.TileMode.CLAMP)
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
                val path = Path()
                path.moveTo(cx + dp(1.8f), cy - dp(9f))
                path.lineTo(cx - dp(5.8f), cy + dp(0.8f))
                path.lineTo(cx - dp(0.6f), cy + dp(0.8f))
                path.lineTo(cx - dp(1.8f), cy + dp(9f))
                path.lineTo(cx + dp(5.8f), cy - dp(1.8f))
                path.lineTo(cx + dp(0.6f), cy - dp(1.8f))
                path.close()
                canvas.drawPath(path, iconFillPaint)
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
        val suggestions = service.suggestions
        if (suggestions.isEmpty()) return
        val ios = theme.isIos
        for (i in 0 until min(3, suggestionRects.size)) {
            val rect = suggestionRects[i]
            val text = suggestions.getOrNull(i) ?: continue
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
                miscTextPaint.color = (if (flash > 0.35f) theme.accent else theme.keyText)
                    .withAlphaF(appear * (if (pressed) 0.55f else 1f))
            } else {
                miscFillPaint.color = theme.panel.withAlphaF((0.74f + 0.12f * flash + if (pressed) 0.1f else 0f) * appear)
                canvas.drawRoundRect(rect, r, r, miscFillPaint)
                if (flash > 0f) {
                    accentPaint.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, theme.accent, theme.accent2, Shader.TileMode.CLAMP)
                    accentPaint.alpha = (flash * 0.75f * 255f * appear).toInt().coerceIn(0, 255)
                    canvas.drawRoundRect(rect, r, r, accentPaint)
                }
                miscStrokePaint.color = if (flash > 0f) theme.accent2.withAlphaF(0.55f * flash * appear) else theme.keyText.withAlphaF(0.07f * appear)
                miscStrokePaint.strokeWidth = dp(1f)
                canvas.drawRoundRect(rect, r, r, miscStrokePaint)
                miscTextPaint.textSize = sp(13.2f)
                miscTextPaint.typeface = LumenType.medium
                miscTextPaint.letterSpacing = 0f
                miscTextPaint.color = (if (flash > 0.45f) theme.accent.onColor() else theme.keyText.withAlpha(235)).withAlphaF(appear)
            }
            drawCenteredText(canvas, text, miscTextPaint, rect.centerX(), rect.centerY(), rect.width() - dp(16f))
            canvas.restore()
        }
    }

    private fun drawKey(canvas: Canvas, lk: LaidKey, now: Long, animBase: Long, allowPopup: Boolean) {
        val key = lk.key
        if (key.type == KeyType.SPACER) return
        val ios = theme.isIos

        // Staggered entry
        val delay = lk.row * 24L + (lk.index % 10) * 9L
        val entryT = if (config.animation == 0) 1f else clamp01((now - animBase - delay) / 360f)
        if (entryT <= 0f) return
        val entryAlpha = easeOutCubic(entryT)
        val entryDy = if (config.animation == 0) 0f else (1f - easeOutBack(entryT)) * dp(if (ios) 14f else 11f)

        val pa = pressAnims[key.id]
        if (pa != null && pa.upTime > 0L && now - pa.upTime > 460L) {
            pressAnims.remove(key.id)
        }
        val anim = pressAnims[key.id]
        var pressAmount = 0f
        var glow = 0f
        var rippleOn = false
        var rippleProgress = 0f
        if (anim != null) {
            if (anim.upTime == 0L) {
                val hold = clamp01((now - anim.downTime) / 85f)
                pressAmount = (if (ios) 0.06f else 0.078f) * hold
                glow = hold
                rippleOn = true
                rippleProgress = clamp01((now - anim.downTime) / 480f)
            } else {
                val t = (now - anim.upTime) / 440f
                if (t < 1f) {
                    pressAmount = (if (ios) 0.06f else 0.078f) * springDecay(t)
                    glow = (1f - t).pow(2) * 0.75f
                    rippleOn = true
                    rippleProgress = clamp01((now - anim.downTime) / 480f)
                }
            }
        }

        val shiftOn = service.isShiftActive()
        val isFnKey = key.type == KeyType.SHIFT || key.type == KeyType.BACKSPACE ||
            key.type == KeyType.MODE_NUM || key.type == KeyType.MODE_ABC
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
                accentPaint.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, theme.accent, theme.accent2, Shader.TileMode.CLAMP)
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
            if (glow > 0.02f) {
                keyGlowPaint.strokeWidth = dp(2f)
                keyGlowPaint.color = (if (accentFill) Color.WHITE else theme.accent).withAlphaF(entryAlpha * glow * 0.28f)
                tmpRect2.set(rect)
                tmpRect2.inset(-dp(1.2f), -dp(1.2f))
                canvas.drawRoundRect(tmpRect2, radius + dp(1.2f), radius + dp(1.2f), keyGlowPaint)
            }
        } else if (glow > 0.02f) {
            keyBorderPaint.strokeWidth = dp(0.8f)
            keyBorderPaint.color = theme.keyText.withAlphaF(entryAlpha * glow * 0.10f)
            tmpRect.set(rect)
            tmpRect.inset(dp(0.4f), dp(0.4f))
            canvas.drawRoundRect(tmpRect, radius - dp(0.4f), radius - dp(0.4f), keyBorderPaint)
        }

        // Ripple
        if (!ios && rippleOn && rippleProgress < 1f && config.animation > 0 && anim != null) {
            rippleClipPath.reset()
            rippleClipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(rippleClipPath)
            val eased = easeOutCubic(rippleProgress)
            val rippleRadius = hypot(rect.width(), rect.height()) * 0.78f * eased + dp(1f)
            val fade = (1f - rippleProgress).pow(2)
            val rippleColor = if (accentFill) Color.WHITE else theme.accent
            ripplePaint.style = Paint.Style.FILL
            ripplePaint.color = rippleColor.withAlphaF(fade * 0.18f)
            canvas.drawCircle(anim.downX, anim.downY - entryDy, rippleRadius, ripplePaint)
            ripplePaint.style = Paint.Style.STROKE
            ripplePaint.strokeWidth = dp(2f)
            ripplePaint.color = rippleColor.withAlphaF(fade * 0.62f)
            canvas.drawCircle(anim.downX, anim.downY - entryDy, rippleRadius, ripplePaint)
            canvas.restore()
        }

        // Labels and icons
        when (key.type) {
            KeyType.SHIFT -> {
                keyIconPaint.strokeWidth = dp(2f)
                keyIconPaint.color = fg.withAlphaF(entryAlpha)
                keyIconPaint.strokeCap = Paint.Cap.ROUND
                keyIconPaint.strokeJoin = Paint.Join.ROUND
                val path = Path()
                val s = dp(1f)
                path.moveTo(cx, cy - 8f * s)
                path.lineTo(cx + 8f * s, cy + 0.5f * s)
                path.lineTo(cx + 3.4f * s, cy + 0.5f * s)
                path.lineTo(cx + 3.4f * s, cy + 8f * s)
                path.lineTo(cx - 3.4f * s, cy + 8f * s)
                path.lineTo(cx - 3.4f * s, cy + 0.5f * s)
                path.lineTo(cx - 8f * s, cy + 0.5f * s)
                path.close()
                canvas.drawPath(path, keyIconPaint)
                if (service.shiftState == KeyboardService.ShiftState.LOCKED) {
                    canvas.drawLine(cx - dp(4.5f), cy + dp(11.5f), cx + dp(4.5f), cy + dp(11.5f), keyIconPaint)
                }
            }
            KeyType.BACKSPACE -> {
                keyIconPaint.strokeWidth = dp(1.8f)
                keyIconPaint.color = fg.withAlphaF(entryAlpha)
                keyIconPaint.strokeCap = Paint.Cap.ROUND
                keyIconPaint.strokeJoin = Paint.Join.ROUND
                val path = Path()
                val s = dp(1f)
                path.moveTo(cx - 11f * s, cy)
                path.lineTo(cx - 4f * s, cy - 7.5f * s)
                path.lineTo(cx + 10f * s, cy - 7.5f * s)
                path.quadTo(cx + 12f * s, cy - 7.5f * s, cx + 12f * s, cy - 5.5f * s)
                path.lineTo(cx + 12f * s, cy + 5.5f * s)
                path.quadTo(cx + 12f * s, cy + 7.5f * s, cx + 10f * s, cy + 7.5f * s)
                path.lineTo(cx - 4f * s, cy + 7.5f * s)
                path.close()
                canvas.drawPath(path, keyIconPaint)
                canvas.drawLine(cx + dp(1f), cy - dp(3f), cx + dp(7f), cy + dp(3f), keyIconPaint)
                canvas.drawLine(cx + dp(7f), cy - dp(3f), cx + dp(1f), cy + dp(3f), keyIconPaint)
            }
            KeyType.ENTER -> {
                if (enterLabel == "ENTER") {
                    keyIconPaint.strokeWidth = dp(2.1f)
                    keyIconPaint.color = fg.withAlphaF(entryAlpha)
                    keyIconPaint.strokeCap = Paint.Cap.ROUND
                    keyIconPaint.strokeJoin = Paint.Join.ROUND
                    val path = Path()
                    val s = dp(1f)
                    path.moveTo(cx + 7.5f * s, cy - 7f * s)
                    path.lineTo(cx + 7.5f * s, cy + 1.5f * s)
                    path.lineTo(cx - 7f * s, cy + 1.5f * s)
                    path.moveTo(cx - 2.5f * s, cy - 3f * s)
                    path.lineTo(cx - 7.5f * s, cy + 1.5f * s)
                    path.lineTo(cx - 2.5f * s, cy + 6f * s)
                    canvas.drawPath(path, keyIconPaint)
                } else {
                    var size = sp(if (ios) 13f else 12.5f)
                    keyTextPaint.textSize = size
                    keyTextPaint.typeface = if (ios) LumenType.medium else LumenType.bold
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
                    accentPaint.shader = LinearGradient(cx - barW, cy, cx + barW, cy, theme.accent, theme.accent2, Shader.TileMode.CLAMP)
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
            KeyType.MODE_NUM, KeyType.MODE_ABC -> {
                keyTextPaint.textSize = sp(if (ios) 15.5f else 12.5f)
                keyTextPaint.typeface = if (ios) LumenType.regular else LumenType.bold
                keyTextPaint.color = fg.withAlphaF(entryAlpha)
                drawCenteredText(canvas, key.label, keyTextPaint, cx, cy, rect.width() - dp(4f))
            }
            KeyType.CHAR -> {
                val single = key.label.length == 1
                val size = when {
                    ios && single -> sp(22.5f)
                    single -> sp(20.5f)
                    else -> sp(12.5f)
                }
                val shown = if (ios && single && key.label[0].isLetter()) {
                    if (shiftOn) key.label.uppercase() else key.label.lowercase()
                } else {
                    key.label
                }
                keyTextPaint.textSize = size
                keyTextPaint.typeface = when {
                    ios && single -> LumenType.regular
                    single -> LumenType.medium
                    else -> LumenType.bold
                }
                keyTextPaint.color = fg.withAlphaF(entryAlpha)
                drawCenteredText(canvas, shown, keyTextPaint, cx, cy + dp(if (ios) 0f else 0.4f), rect.width() - dp(6f))
            }
            KeyType.SPACER -> Unit
        }

        // Popup candidate
        if (allowPopup && anim != null && anim.upTime == 0L && config.popups && config.animation > 0 && key.type == KeyType.CHAR) {
            val hold = clamp01((now - anim.downTime) / 90f)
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

        popupTextPaint.textSize = sp(if (ios) 27f else 24f)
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
        val appear = easeOutBack(clamp01((hold - 0.5f) / 0.5f))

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

            accentPaint.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, theme.accent, theme.accent2, Shader.TileMode.CLAMP)
            accentPaint.alpha = 255
            canvas.drawRoundRect(rect, dp(15f), dp(15f), accentPaint)

            // Little pointer diamond
            canvas.save()
            canvas.translate(cx, bottom - dp(2f))
            canvas.rotate(45f)
            accentPaint.shader = LinearGradient(-dp(5f), -dp(5f), dp(5f), dp(5f), theme.accent, theme.accent2, Shader.TileMode.CLAMP)
            tmpRect.set(-dp(5f), -dp(5f), dp(5f), dp(5f))
            canvas.drawRoundRect(tmpRect, dp(1.5f), dp(1.5f), accentPaint)
            canvas.restore()

            popupTextPaint.color = theme.accent.onColor()
        }
        drawCenteredText(canvas, text, popupTextPaint, cx, rect.centerY(), fit = false)
        canvas.restore()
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
        val cols = 8
        val rows = 5
        val cellW = panelRect.width() / cols
        val cellH = panelRect.height() / rows
        val emojiSize = min(sp(24f), cellH * 0.6f)
        emojiPaint.textSize = emojiSize
        for (i in Layouts.emojis.indices) {
            val appear = if (config.animation == 0) 1f else clamp01((now - modeChangeTime - i * 11L) / 240f)
            if (appear <= 0f) continue
            val eased = easeOutBack(appear).coerceAtLeast(0f)
            val cx = panelRect.left + (i % cols + 0.5f) * cellW
            val cy = panelRect.top + (i / cols + 0.5f) * cellH
            canvas.save()
            canvas.translate(cx, cy)
            val scale = 0.5f + 0.5f * eased
            canvas.scale(scale, scale)
            canvas.translate(-cx, -cy)
            if (pressedEmoji == i) {
                val r = min(cellW, cellH) * 0.42f
                miscFillPaint.color = theme.accent.withAlphaF(0.24f * appear)
                canvas.drawCircle(cx, cy, r, miscFillPaint)
                miscStrokePaint.color = theme.accent.withAlphaF(0.55f * appear)
                miscStrokePaint.strokeWidth = dp(1.5f)
                canvas.drawCircle(cx, cy, r, miscStrokePaint)
            }
            emojiPaint.alpha = (easeOutCubic(appear) * 255f).toInt().coerceIn(0, 255)
            drawCenteredText(canvas, Layouts.emojis[i], emojiPaint, cx, cy, fit = false)
            canvas.restore()
        }
        emojiPaint.alpha = 255
    }

    private fun drawClipPanel(canvas: Canvas, now: Long) {
        if (config.incognito) {
            drawEmptyState(canvas, "clip", "Vault paused in Incognito", "Clipboard capture and history are hidden while private mode is on.")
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
            drawTextInRect(canvas, hit.clip.text.replace("\n", " "), miscTextPaint, textRect, horizontalPadding = 0f)

            // Pin button
            drawPinIcon(canvas, hit.pin.centerX(), hit.pin.centerY(), hit.clip.pinned, (if (hit.clip.pinned) theme.accent else theme.keyTextMuted).withAlphaF(appear))
            // Delete button
            drawTrashIcon(canvas, hit.delete.centerX(), hit.delete.centerY(), theme.keyTextMuted.withAlphaF(appear))
            canvas.restore()
        }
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
            val eased = easeOutBack(appear).coerceAtLeast(0f)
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
            accentPaint.shader = LinearGradient(rect.left, rect.top, rect.left, rect.bottom, theme.accent, theme.accent2, Shader.TileMode.CLAMP)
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
        if (config.animation == 0) return
        while (trailPoints.isNotEmpty() && now - trailPoints.first().time > TRAIL_MS) {
            trailPoints.removeFirst()
        }
        if (trailPoints.isEmpty()) return
        val level = config.animation

        // Comet ribbon connecting the recent points
        if (level >= 2 && trailPoints.size > 1) {
            var prev: TrailPoint? = null
            for (p in trailPoints) {
                val prevPoint = prev
                if (prevPoint != null) {
                    val f = 1f - (now - p.time).toFloat() / TRAIL_MS
                    if (f > 0f) {
                        trailPaint.style = Paint.Style.STROKE
                        trailPaint.strokeCap = Paint.Cap.ROUND
                        trailPaint.strokeWidth = dp(10f) * f
                        trailPaint.color = theme.accent2.withAlphaF(0.14f * f)
                        canvas.drawLine(prevPoint.x, prevPoint.y, p.x, p.y, trailPaint)
                        trailPaint.strokeWidth = dp(3.4f) * f
                        trailPaint.color = Color.WHITE.withAlphaF(0.5f * f)
                        canvas.drawLine(prevPoint.x, prevPoint.y, p.x, p.y, trailPaint)
                        trailPaint.style = Paint.Style.FILL
                    }
                }
                prev = p
            }
        }

        for (p in trailPoints) {
            val f = 1f - (now - p.time).toFloat() / TRAIL_MS
            if (f <= 0f) continue
            if (level >= 2) {
                trailPaint.color = theme.accent.withAlphaF(0.10f * f)
                canvas.drawCircle(p.x, p.y, dp(22f) * f, trailPaint)
            }
            trailPaint.color = theme.accent2.withAlphaF((if (level == 1) 0.16f else 0.24f) * f)
            canvas.drawCircle(p.x, p.y, dp(9f) * f, trailPaint)
            trailPaint.color = Color.WHITE.withAlphaF((if (level == 1) 0.5f else 0.78f) * f)
            canvas.drawCircle(p.x, p.y, dp(3f) * f, trailPaint)
        }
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
        val pop = if (config.animation == 0 || scrubStartTime == 0L) 1f else easeOutBack(clamp01((now - scrubStartTime) / 200f))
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
            accentPaint.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, theme.accent, theme.accent2, Shader.TileMode.CLAMP)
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

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val now = SystemClock.uptimeMillis()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                handleDown(event.x, event.y, now)
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(activePointerId)
                if (index >= 0) handleMove(event.getX(index), event.getY(index), now)
            }
            MotionEvent.ACTION_UP -> {
                val index = event.findPointerIndex(activePointerId)
                if (index >= 0) handleUp(event.getX(index), event.getY(index), now) else cancelTouch(now)
                activePointerId = -1
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelTouch(now)
                activePointerId = -1
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> Unit
        }
        return true
    }

    private fun handleDown(x: Float, y: Float, now: Long) {
        lastInteraction = now
        trailPoints.clear()
        addTrailPoint(x, y, now)

        val tool = toolButtons.firstOrNull { it.rect.contains(x, y) }
        if (tool != null) {
            pressedTool = tool.id
            feedback()
            invalidate()
            return
        }

        val currentPanel = panel
        if (currentPanel != null) {
            val barKey = barKeys.firstOrNull { it.rect.contains(x, y) }
            if (barKey != null) {
                pressKey(barKey, x, y, now)
                return
            }
            when (currentPanel) {
                Panel.EMOJI -> {
                    val idx = emojiIndexAt(x, y)
                    if (idx >= 0) {
                        pressedEmoji = idx
                        feedback()
                        invalidate()
                    }
                }
                Panel.CLIP -> {
                    val hit = clipHits.firstOrNull { it.card.contains(x, y) }
                    if (hit != null) {
                        pressedClip = hit
                        feedback()
                        invalidate()
                    }
                }
                Panel.PHRASE -> {
                    val idx = phraseRects.indexOfFirst { it.contains(x, y) }
                    if (idx >= 0) {
                        pressedPhrase = idx
                        feedback()
                        invalidate()
                    }
                }
            }
            return
        }

        if (stripVisible) {
            val idx = suggestionRects.indexOfFirst { it.contains(x, y) }
            if (idx >= 0) {
                pressedSuggestion = idx
                invalidate()
                return
            }
        }

        val lk = laidKeys.firstOrNull { it.rect.contains(x, y) } ?: return
        pressKey(lk, x, y, now)
    }

    private fun pressKey(lk: LaidKey, x: Float, y: Float, now: Long) {
        pressedKey = lk
        pressAnims[lk.key.id] = PressAnim(now, x, y)
        popupCandidate = null
        feedback()
        noteCharacterPress(lk.key, now)
        spawnParticles(lk.rect.centerX(), lk.rect.centerY(), now)

        if (lk.key.type == KeyType.BACKSPACE) {
            service.onBackspace()
            removeCallbacks(repeatBackspace)
            postDelayed(repeatBackspace, 420L)
        }
        if (lk.key.id == "space") {
            spaceDownX = x
            scrubbing = false
            scrubOffset = 0
            scrubStartTime = 0L
        }
        invalidate()
    }

    private fun handleMove(x: Float, y: Float, now: Long) {
        lastInteraction = now
        addTrailPoint(x, y, now)

        val toolId = pressedTool
        if (toolId != null) {
            val btn = toolButtons.firstOrNull { it.id == toolId }
            if (btn != null && !btn.rect.contains(x, y)) {
                pressedTool = null
                invalidate()
            }
            return
        }

        val currentPanel = panel
        if (currentPanel != null) {
            if (pressedKey != null) {
                val pk = pressedKey!!
                if (pk.key.type != KeyType.BACKSPACE && !pk.rect.contains(x, y)) cancelPressedKey(now)
                return
            }
            when (currentPanel) {
                Panel.EMOJI -> {
                    if (pressedEmoji >= 0 && emojiIndexAt(x, y) != pressedEmoji) {
                        pressedEmoji = -1
                        invalidate()
                    }
                }
                Panel.CLIP -> {
                    val hit = pressedClip
                    if (hit != null && !hit.card.contains(x, y)) {
                        pressedClip = null
                        invalidate()
                    }
                }
                Panel.PHRASE -> {
                    if (pressedPhrase >= 0 && phraseRects.getOrNull(pressedPhrase)?.contains(x, y) != true) {
                        pressedPhrase = -1
                        invalidate()
                    }
                }
            }
            return
        }

        if (pressedSuggestion >= 0) {
            if (suggestionRects.getOrNull(pressedSuggestion)?.contains(x, y) != true) {
                pressedSuggestion = -1
                invalidate()
            }
            return
        }

        val pk = pressedKey ?: return
        if (pk.key.id == "space") {
            if (!scrubbing && abs(x - spaceDownX) > dp(9f)) {
                scrubbing = true
                scrubStartTime = now
                service.scrubBegin()
            }
            if (scrubbing) {
                val target = ((x - spaceDownX) / dp(9f)).toInt()
                scrubOffset = service.scrubMove(target)
                invalidate()
            }
            return
        }
        if (!pk.rect.contains(x, y)) {
            cancelPressedKey(now)
        }
    }

    private fun handleUp(x: Float, y: Float, now: Long) {
        lastInteraction = now

        val toolId = pressedTool
        if (toolId != null) {
            pressedTool = null
            val btn = toolButtons.firstOrNull { it.id == toolId }
            if (btn != null && btn.rect.contains(x, y)) {
                feedback()
                handleTool(toolId)
            }
            invalidate()
            return
        }

        val currentPanel = panel
        if (currentPanel != null) {
            val pk = pressedKey
            if (pk != null) {
                finishKeyUp(pk, x, y, now)
                return
            }
            when (currentPanel) {
                Panel.EMOJI -> {
                    val idx = pressedEmoji
                    pressedEmoji = -1
                    if (idx >= 0 && emojiIndexAt(x, y) == idx) {
                        feedback()
                        service.commitEmoji(Layouts.emojis[idx])
                    }
                }
                Panel.CLIP -> {
                    val hit = pressedClip
                    pressedClip = null
                    if (hit != null) {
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
                                service.commitClip(hit.clip.text)
                                closePanelAndReturn()
                            }
                        }
                    }
                }
                Panel.PHRASE -> {
                    val idx = pressedPhrase
                    pressedPhrase = -1
                    if (idx >= 0 && phraseRects.getOrNull(idx)?.contains(x, y) == true) {
                        val phrase = config.phrases.getOrNull(idx)
                        if (phrase != null) {
                            feedback()
                            service.commitPhrase(phrase)
                            closePanelAndReturn()
                        }
                    }
                }
            }
            invalidate()
            return
        }

        if (pressedSuggestion >= 0) {
            val idx = pressedSuggestion
            pressedSuggestion = -1
            if (suggestionRects.getOrNull(idx)?.contains(x, y) == true) {
                feedback()
                suggestionFlashIndex = idx
                suggestionFlashTime = now
                val rect = suggestionRects.getOrNull(idx)
                if (rect != null) {
                    spawnShock(rect.centerX(), rect.centerY(), now, if (theme.isIos) theme.keyText else theme.accent)
                }
                service.applySuggestion(idx)
            }
            invalidate()
            return
        }

        val pk = pressedKey
        if (pk != null) {
            finishKeyUp(pk, x, y, now)
        }
    }

    private fun finishKeyUp(pk: LaidKey, x: Float, y: Float, now: Long) {
        pressedKey = null
        removeCallbacks(repeatBackspace)
        pressAnims[pk.key.id]?.upTime = now
        if (pk.key.type == KeyType.CHAR || pk.key.type == KeyType.SPACE || pk.key.type == KeyType.ENTER) {
            spawnShock(pk.rect.centerX(), pk.rect.centerY(), now, if (theme.isIos) theme.keyText else theme.accent)
            spawnReleaseBurst(pk.rect.centerX(), pk.rect.centerY(), now)
        }

        if (pk.key.id == "space") {
            if (scrubbing) {
                scrubbing = false
                service.scrubEnd()
                scrubOffset = 0
                invalidate()
                return
            }
            val inZone = x >= pk.rect.left - dp(8f) && x <= pk.rect.right + dp(8f) &&
                y >= pk.rect.top - dp(18f) && y <= pk.rect.bottom + dp(18f)
            if (inZone) service.onSpace()
            invalidate()
            return
        }
        if (pk.key.id == "bar_space") {
            if (pk.rect.contains(x, y)) service.onSpace()
            invalidate()
            return
        }
        if (pk.key.type == KeyType.BACKSPACE) {
            // Backspace already fired on touch-down, including auto-repeat.
            invalidate()
            return
        }
        if (pk.rect.contains(x, y)) {
            service.onKey(pk.key)
        }
        invalidate()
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

    private fun cancelPressedKey(now: Long) {
        val pk = pressedKey ?: return
        pressAnims[pk.key.id]?.upTime = now
        pressedKey = null
        removeCallbacks(repeatBackspace)
        invalidate()
    }

    private fun cancelTouch(now: Long) {
        pressedTool = null
        pressedSuggestion = -1
        pressedEmoji = -1
        pressedClip = null
        pressedPhrase = -1
        if (scrubbing) {
            scrubbing = false
            service.scrubEnd()
            scrubOffset = 0
        }
        cancelPressedKey(now)
        invalidate()
    }

    private fun clearPressedState() {
        pressedTool = null
        pressedSuggestion = -1
        pressedEmoji = -1
        pressedClip = null
        pressedPhrase = -1
        if (scrubbing) {
            scrubbing = false
            service.scrubEnd()
            scrubOffset = 0
        }
        pressedKey = null
        removeCallbacks(repeatBackspace)
    }

    private fun emojiIndexAt(x: Float, y: Float): Int {
        if (!emojiGridRect.contains(x, y)) return -1
        val col = ((x - emojiGridRect.left) / (emojiGridRect.width() / 8f)).toInt().coerceIn(0, 7)
        val row = ((y - emojiGridRect.top) / (emojiGridRect.height() / 5f)).toInt().coerceIn(0, 4)
        val idx = row * 8 + col
        return if (idx in Layouts.emojis.indices) idx else -1
    }

    // ---------------------------------------------------------------------------------------------
    // Feedback & effects
    // ---------------------------------------------------------------------------------------------

    private fun feedback() {
        if (config.haptics) {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        if (config.sound) {
            audioManager?.playSoundEffect(AudioManager.FX_KEY_CLICK, 0.45f)
        }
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
        while (trailPoints.size > 28) trailPoints.removeFirst()
    }

    private fun spawnParticles(cx: Float, cy: Float, now: Long) {
        val level = config.animation
        if (level == 0) return
        val count = when (level) {
            1 -> 3
            2 -> 6
            else -> 11
        }
        val w = width.toFloat()
        repeat(count) {
            val angle = Random.nextFloat() * Math.PI.toFloat() * 2f
            val speed = dp(26f + Random.nextFloat() * 74f)
            val color = when (Random.nextInt(4)) {
                0 -> theme.accent
                1 -> theme.accent2
                2 -> Color.WHITE
                else -> theme.accent.mix(Color.WHITE, 0.45f)
            }
            particles.add(
                Particle(
                    x = cx + (Random.nextFloat() - 0.5f) * dp(22f),
                    y = cy + (Random.nextFloat() - 0.5f) * dp(10f),
                    vx = cos(angle) * speed,
                    vy = -abs(sin(angle)) * speed - dp(16f),
                    born = now,
                    life = (330 + Random.nextInt(300)).toLong(),
                    size = dp(1.6f + Random.nextFloat() * 2.2f),
                    color = color
                )
            )
        }
        while (particles.size > 140) particles.removeAt(0)
        if (w > 0f) lastInteraction = now
    }

    private fun spawnShock(cx: Float, cy: Float, now: Long, color: Int) {
        if (config.animation == 0) return
        shocks.add(Shock(cx, cy, now, dp(48f), color))
        while (shocks.size > 12) shocks.removeAt(0)
        lastInteraction = now
    }

    private fun spawnReleaseBurst(cx: Float, cy: Float, now: Long) {
        val level = config.animation
        if (level < 2) return
        val count = if (level == 2) 4 else 8
        repeat(count) {
            val angle = -Math.PI.toFloat() / 2f + (Random.nextFloat() - 0.5f) * 2.1f
            val speed = dp(40f + Random.nextFloat() * 80f)
            val color = when (Random.nextInt(3)) {
                0 -> theme.accent
                1 -> theme.accent2
                else -> Color.WHITE
            }
            particles.add(
                Particle(
                    x = cx + (Random.nextFloat() - 0.5f) * dp(26f),
                    y = cy + (Random.nextFloat() - 0.5f) * dp(8f),
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed,
                    born = now,
                    life = (260 + Random.nextInt(240)).toLong(),
                    size = dp(1.4f + Random.nextFloat() * 2f),
                    color = color
                )
            )
        }
        while (particles.size > 160) particles.removeAt(0)
        lastInteraction = now
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(repeatBackspace)
        dotBitmap?.recycle()
        dotBitmap = null
    }

    companion object {
        private const val PAD_TOP = 5f
        private const val PAD_BOTTOM = 8f
        private const val TOOLBAR_H = 40f
        private const val STRIP_H = 34f
        private const val ROW_GAP = 7f
        private const val KEY_GAP = 5f
        private const val PANEL_BAR_H = 44f
        private const val BAR_GAP = 6f
        private const val CLIP_VISIBLE = 4
        private const val TRAIL_MS = 190L

        fun requiredHeightPx(context: Context, cfg: LumenConfig): Int {
            val rows = if (cfg.numberRow) 5 else 4
            val heightDp = PAD_TOP + TOOLBAR_H + 4f +
                (if (cfg.suggestions) STRIP_H + 4f else 2f) +
                rows * cfg.keyHeightDp +
                (rows - 1) * ROW_GAP +
                PAD_BOTTOM
            return context.dpInt(heightDp)
        }
    }
}
