package com.lumen.keyboard

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import androidx.appcompat.widget.AppCompatTextView
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Pill button with either a gradient fill or a quiet glass outline. */
class LumenButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatTextView(context, attrs) {

    private var accent = 0xFF7C5CFF.toInt()
    private var accent2 = 0xFF2EE6FF.toInt()
    private var primary = true

    init {
        gravity = Gravity.CENTER
        includeFontPadding = false
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = LumenType.medium
        isClickable = true
        isFocusable = true
        minHeight = dpInt(48f)
        setPadding(dpInt(18f), dpInt(13f), dpInt(18f), dpInt(13f))
        styleButton(true, accent, accent2)
    }

    fun styleButton(primary: Boolean, accent: Int, accent2: Int) {
        this.primary = primary
        this.accent = accent
        this.accent2 = accent2
        if (primary) {
            background = gradientDrawable(intArrayOf(accent, accent2), dp(16f))
            setTextColor(accent.onColor())
        } else {
            background = roundedDrawable(0xFF161D36.toInt(), dp(16f), 0xFF2B3459.toInt(), dp(1f))
            setTextColor(Color.WHITE)
        }
        isAllCaps = false
        letterSpacing = 0.01f
    }

    fun setDangerStyle(accent: Int) {
        primary = false
        background = roundedDrawable(0xFF1B1420.toInt(), dp(16f), accent.withAlphaF(0.35f), dp(1f))
        setTextColor(0xFFFF9AA8.toInt())
    }
}

/** Small animated switch used across Theme Studio. */
class LumenSwitch @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var checked: Boolean = false
        private set
    var onChange: ((Boolean) -> Unit)? = null

    private var accent = 0xFF7C5CFF.toInt()
    private var accent2 = 0xFF2EE6FF.toInt()
    private var fraction = 0f
    private var animator: ValueAnimator? = null

    private val trackOffPaint = fillPaint(0xFF2A3152.toInt())
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbShadowPaint = fillPaint(0x55000000)
    private val thumbPaint = fillPaint(Color.WHITE)
    private val tmpRect = RectF()

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener { toggle() }
    }

    fun setColors(accent: Int, accent2: Int) {
        this.accent = accent
        this.accent2 = accent2
        invalidate()
    }

    fun setCheckedSilent(value: Boolean) {
        animator?.cancel()
        checked = value
        fraction = if (value) 1f else 0f
        invalidate()
    }

    private fun toggle() {
        checked = !checked
        val target = if (checked) 1f else 0f
        animator?.cancel()
        animator = ValueAnimator.ofFloat(fraction, target).apply {
            duration = 190L
            interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener {
                fraction = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        onChange?.invoke(checked)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize(dpInt(50f), widthMeasureSpec),
            resolveSize(dpInt(30f), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val r = h / 2f
        tmpRect.set(dp(1f), dp(1f), w - dp(1f), h - dp(1f))
        canvas.drawRoundRect(tmpRect, r, r, trackOffPaint)

        if (fraction > 0.01f) {
            accentPaint.shader = LinearGradient(tmpRect.left, tmpRect.top, tmpRect.right, tmpRect.bottom, accent, accent2, Shader.TileMode.CLAMP)
            accentPaint.alpha = (clamp01(fraction) * 255f).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(tmpRect, r, r, accentPaint)
            accentPaint.alpha = 255
        }

        val thumbR = dp(11.2f)
        val left = tmpRect.left + thumbR + dp(1.2f)
        val right = tmpRect.right - thumbR - dp(1.2f)
        val cx = lerp(left, right, easeInOut(fraction))
        canvas.drawCircle(cx, h / 2f + dp(1.2f), thumbR + dp(0.6f), thumbShadowPaint)
        canvas.drawCircle(cx, h / 2f, thumbR, thumbPaint)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.Switch"
        info.isCheckable = true
        info.isChecked = checked
    }
}

/** Canvas-drawn segmented control with a sliding gradient pill. */
class SegmentedView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var options: List<String> = emptyList()
    private var selected: Int = 0
    private var animPos: Float = 0f
    private var downIndex: Int = -1
    private var accent = 0xFF7C5CFF.toInt()
    private var accent2 = 0xFF2EE6FF.toInt()
    private var animator: ValueAnimator? = null

    var onSelect: ((Int) -> Unit)? = null

    private val containerPaint = fillPaint(0xFF11172D.toInt())
    private val borderPaint = strokePaint(0xFF262E4F.toInt(), 1f)
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = textPaint(Color.WHITE, 12f)
    private val tmpRect = RectF()

    init {
        isClickable = true
        isFocusable = true
    }

    fun configure(options: List<String>, selected: Int, accent: Int, accent2: Int) {
        animator?.cancel()
        this.options = options
        this.selected = selected.coerceIn(0, max(0, options.size - 1))
        this.animPos = this.selected.toFloat()
        this.accent = accent
        this.accent2 = accent2
        invalidate()
    }

    fun setColors(accent: Int, accent2: Int) {
        this.accent = accent
        this.accent2 = accent2
        invalidate()
    }

    private fun choose(index: Int) {
        if (index !in options.indices || index == selected) return
        selected = index
        animator?.cancel()
        animator = ValueAnimator.ofFloat(animPos, index.toFloat()).apply {
            duration = 230L
            interpolator = PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener {
                animPos = it.animatedValue as Float
                invalidate()
            }
            start()
        }
        onSelect?.invoke(index)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) dpInt(280f) else MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, resolveSize(dpInt(44f), heightMeasureSpec))
    }

    private fun indexAt(x: Float): Int {
        if (options.isEmpty()) return -1
        val pad = dp(4f)
        val pillW = (width - pad * 2f) / options.size
        val idx = ((x - pad) / pillW).toInt()
        return if (idx in options.indices) idx else -1
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downIndex = indexAt(event.x)
                return true
            }
            MotionEvent.ACTION_UP -> {
                val idx = indexAt(event.x)
                if (idx >= 0 && idx == downIndex) {
                    choose(idx)
                    performClick()
                }
                downIndex = -1
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                downIndex = -1
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val r = dp(14f)
        tmpRect.set(0f, 0f, w, h)
        canvas.drawRoundRect(tmpRect, r, r, containerPaint)
        borderPaint.strokeWidth = dp(1f)
        tmpRect.inset(dp(0.5f), dp(0.5f))
        canvas.drawRoundRect(tmpRect, r, r, borderPaint)
        if (options.isEmpty()) return

        val pad = dp(4f)
        val pillW = (w - pad * 2f) / options.size
        val pillH = h - pad * 2f
        val pillLeft = pad + animPos * pillW
        tmpRect.set(pillLeft + dp(1f), pad, pillLeft + pillW - dp(1f), pad + pillH)
        accentPaint.shader = LinearGradient(tmpRect.left, tmpRect.top, tmpRect.right, tmpRect.bottom, accent, accent2, Shader.TileMode.CLAMP)
        accentPaint.alpha = 255
        canvas.drawRoundRect(tmpRect, dp(11f), dp(11f), accentPaint)

        val nearest = animPos.roundToInt()
        labelPaint.textSize = sp(12f)
        labelPaint.typeface = LumenType.medium
        for (i in options.indices) {
            val cx = pad + (i + 0.5f) * pillW
            labelPaint.color = if (i == nearest) accent.onColor() else 0xFF98A2C8.toInt()
            drawCenteredText(canvas, options[i], labelPaint, cx, h / 2f, pillW - dp(6f))
        }
    }
}

/** Grid of tappable theme cards with live gradient swatches. */
class ThemePickerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var selectedId = "ios_light"
    private var accent = 0xFF007AFF.toInt()
    private var downIndex = -1

    var onPick: ((LumenTheme) -> Unit)? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val miniKeyPaint = fillPaint(Color.WHITE)
    private val namePaint = textPaint(Color.WHITE, 11.5f, LumenType.bold)
    private val checkPaint = strokePaint(Color.WHITE, 1.8f)
    private val tmpRect = RectF()

    init {
        isClickable = true
        isFocusable = true
    }

    fun setSelected(id: String) {
        selectedId = id
        invalidate()
    }

    fun setAccent(color: Int) {
        accent = color
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) dpInt(300f) else MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, resolveSize(dpInt(164f), heightMeasureSpec))
    }

    private fun cardRect(index: Int, out: RectF) {
        val cols = 4
        val rows = (ThemeCatalog.themes.size + cols - 1) / cols
        val gap = dp(8f)
        val cardW = (width - gap * (cols - 1)) / cols
        val cardH = (height - gap * (rows - 1)) / rows
        val col = index % cols
        val row = index / cols
        val left = col * (cardW + gap)
        val top = row * (cardH + gap)
        out.set(left, top, left + cardW, top + cardH)
    }

    private fun indexAt(x: Float, y: Float): Int {
        val rect = RectF()
        for (i in ThemeCatalog.themes.indices) {
            cardRect(i, rect)
            if (rect.contains(x, y)) return i
        }
        return -1
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downIndex = indexAt(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_UP -> {
                val idx = indexAt(event.x, event.y)
                if (idx >= 0 && idx == downIndex) {
                    val theme = ThemeCatalog.themes[idx]
                    selectedId = theme.id
                    invalidate()
                    performClick()
                    onPick?.invoke(theme)
                }
                downIndex = -1
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                downIndex = -1
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val card = RectF()
        for (i in ThemeCatalog.themes.indices) {
            val theme = ThemeCatalog.themes[i]
            cardRect(i, card)
            val r = dp(15f)

            bgPaint.shader = LinearGradient(card.left, card.top, card.right, card.bottom, theme.bgTop, theme.bgBottom, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(card, r, r, bgPaint)
            bgPaint.shader = null

            // Three tiny keycaps
            val keySize = dp(12f)
            val keyGap = dp(3f)
            val keyTop = card.bottom - dp(21f)
            var keyX = card.left + dp(9f)
            for (k in 0..2) {
                val keyColor = when (k) {
                    0 -> theme.keyTop
                    1 -> theme.keyBottom.mix(theme.keyTop, 0.5f)
                    else -> if (theme.id == selectedId) accent else theme.accent
                }
                miniKeyPaint.color = keyColor
                tmpRect.set(keyX, keyTop, keyX + keySize, keyTop + keySize)
                canvas.drawRoundRect(tmpRect, dp(3.8f), dp(3.8f), miniKeyPaint)
                keyX += keySize + keyGap
            }

            // Name
            namePaint.textSize = sp(10f)
            namePaint.color = theme.keyText
            drawTextInRect(canvas, theme.name, namePaint, RectF(card.left + dp(9f), card.top + dp(7f), card.right - dp(4f), card.top + dp(28f)))

            // Border / selection
            tmpRect.set(card)
            tmpRect.inset(dp(1f), dp(1f))
            if (theme.id == selectedId) {
                strokePaint.color = accent
                strokePaint.strokeWidth = dp(2f)
                canvas.drawRoundRect(tmpRect, r - dp(1f), r - dp(1f), strokePaint)
                val cx = card.right - dp(11f)
                val cy = card.top + dp(11f)
                miniKeyPaint.color = accent
                canvas.drawCircle(cx, cy, dp(6.2f), miniKeyPaint)
                checkPaint.color = accent.onColor()
                checkPaint.strokeWidth = dp(1.6f)
                val path = Path()
                path.moveTo(cx - dp(2.6f), cy + dp(0.2f))
                path.lineTo(cx - dp(0.7f), cy + dp(2.2f))
                path.lineTo(cx + dp(3f), cy - dp(2f))
                canvas.drawPath(path, checkPaint)
            } else {
                strokePaint.color = theme.keyText.withAlpha(if (theme.isLight) 34 else 22)
                strokePaint.strokeWidth = dp(1f)
                canvas.drawRoundRect(tmpRect, r - dp(1f), r - dp(1f), strokePaint)
            }
        }
    }
}

/** Accent colour circles: index 0 is "Auto" (use the theme's own accent). */
class AccentPickerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var selected = 0
    private var baseAccent = 0xFF7C5CFF.toInt()
    private var baseAccent2 = 0xFF2EE6FF.toInt()
    private var downIndex = -1

    var onSelect: ((Int) -> Unit)? = null

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = strokePaint(Color.WHITE, 2f)
    private val checkPaint = strokePaint(Color.WHITE, 1.9f)

    init {
        isClickable = true
        isFocusable = true
    }

    fun configure(selected: Int, baseAccent: Int, baseAccent2: Int) {
        this.selected = selected.coerceIn(0, ThemeCatalog.accentPresets.lastIndex)
        this.baseAccent = baseAccent
        this.baseAccent2 = baseAccent2
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) dpInt(300f) else MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, resolveSize(dpInt(54f), heightMeasureSpec))
    }

    private fun indexAt(x: Float): Int {
        val count = ThemeCatalog.accentPresets.size
        val cellW = width / count.toFloat()
        val idx = (x / cellW).toInt()
        return if (idx in 0 until count) idx else -1
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downIndex = indexAt(event.x)
                return true
            }
            MotionEvent.ACTION_UP -> {
                val idx = indexAt(event.x)
                if (idx >= 0 && idx == downIndex) {
                    selected = idx
                    invalidate()
                    performClick()
                    onSelect?.invoke(idx)
                }
                downIndex = -1
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                downIndex = -1
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val count = ThemeCatalog.accentPresets.size
        val cellW = width / count.toFloat()
        val cy = height / 2f
        val r = dp(13.5f)
        for (i in 0 until count) {
            val cx = (i + 0.5f) * cellW
            val preset = ThemeCatalog.accentPresets[i]
            val color = if (preset == 0) baseAccent else preset
            if (preset == 0) {
                fillPaint.shader = LinearGradient(cx - r, cy - r, cx + r, cy + r, baseAccent, baseAccent2, Shader.TileMode.CLAMP)
                fillPaint.alpha = 255
                canvas.drawCircle(cx, cy, r, fillPaint)
                fillPaint.shader = null
            } else {
                fillPaint.color = color
                canvas.drawCircle(cx, cy, r, fillPaint)
            }
            if (i == selected) {
                ringPaint.color = Color.WHITE
                ringPaint.strokeWidth = dp(2f)
                canvas.drawCircle(cx, cy, r + dp(4.2f), ringPaint)
                checkPaint.color = color.onColor()
                checkPaint.strokeWidth = dp(1.9f)
                val path = Path()
                path.moveTo(cx - dp(4.2f), cy + dp(0.2f))
                path.lineTo(cx - dp(1.1f), cy + dp(3.4f))
                path.lineTo(cx + dp(4.8f), cy - dp(3.2f))
                canvas.drawPath(path, checkPaint)
            }
        }
    }
}

/**
 * Animated miniature keyboard used at the top of Theme Studio. It reacts live to every
 * theme, accent, radius, height and animation change, and performs a looping demo keypress.
 */
class ThemePreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private data class MiniKey(val id: String, val label: String, val rect: RectF, val accent: Boolean, val index: Int, val row: Int)
    private data class Spark(val x: Float, val y: Float, val vx: Float, val vy: Float, val born: Long, val life: Long, val size: Float, val color: Int)

    private var config: LumenConfig = Prefs(context).config()
    private var theme: LumenTheme = config.theme
    private val startedAt = SystemClock.uptimeMillis()
    private var lastCycle = -1
    private val miniKeys = mutableListOf<MiniKey>()
    private val sparks = mutableListOf<Spark>()
    private val demoIds = listOf("q_w", "q_e", "q_r", "q_t", "q_y", "q_u", "q_i")

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blob1 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blob2 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blob3 = Paint(Paint.ANTI_ALIAS_FLAG)
    private var blobRadius = 0f
    private val keyFillPaint = fillPaint(Color.WHITE)
    private val keyAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyStrokePaint = strokePaint(Color.WHITE, 1f)
    private val keyTextPaint = textPaint(Color.WHITE, 9f)
    private val keyShadowPaint = fillPaint(0x55000000)
    private val miscFillPaint = fillPaint(Color.WHITE)
    private val miscStrokePaint = strokePaint(Color.WHITE, 1f)
    private val miscTextPaint = textPaint(Color.WHITE, 9f)
    private val iconPaint = strokePaint(Color.WHITE, 1.4f)
    private val iconFillPaint = fillPaint(Color.WHITE)
    private val popupPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val popupTextPaint = textPaint(Color.WHITE, 14f, LumenType.bold, Paint.Align.CENTER)
    private val sparkPaint = fillPaint(Color.WHITE)
    private val trailStroke = strokePaint(Color.WHITE, 1f)
    private val clipPath = Path()
    private val tmpRect = RectF()
    private val tmpRect2 = RectF()

    init {
        isClickable = false
    }

    fun setConfig(newConfig: LumenConfig) {
        config = newConfig
        theme = newConfig.theme
        rebuild()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuild()
    }

    private fun rebuild() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        bgPaint.shader = LinearGradient(0f, 0f, 0f, h, theme.bgTop, theme.bgBottom, Shader.TileMode.CLAMP)
        blobRadius = max(w * 0.6f, dp(180f))
        val b1 = when { theme.isIos && theme.isLight -> 26; theme.isIos -> 38; theme.isLight -> 92; else -> 140 }
        val b2 = when { theme.isIos && theme.isLight -> 20; theme.isIos -> 30; theme.isLight -> 78; else -> 112 }
        val b3 = when { theme.isIos && theme.isLight -> 14; theme.isIos -> 22; theme.isLight -> 50; else -> 78 }
        blob1.shader = RadialGradient(0f, 0f, blobRadius, intArrayOf(theme.accent.withAlpha(b1), theme.accent.withAlpha(0)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        blob2.shader = RadialGradient(0f, 0f, blobRadius, intArrayOf(theme.accent2.withAlpha(b2), theme.accent2.withAlpha(0)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        blob3.shader = RadialGradient(0f, 0f, blobRadius, intArrayOf(theme.accent.mix(theme.accent2, 0.5f).withAlpha(b3), Color.TRANSPARENT), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        buildMiniKeys(w, h)
    }

    private fun buildMiniKeys(w: Float, h: Float) {
        miniKeys.clear()
        val pad = dp(12f)
        val left = pad
        val right = w - pad
        val contentW = right - left
        val gap = dp(4f)
        val top = dp(58f)
        val keyH = dp(20f + (config.keyHeightDp - 44) * 0.48f)
        val rows = listOf(
            listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P").map { it to 1f },
            listOf("A", "S", "D", "F", "G", "H", "J", "K", "L").map { it to 1f },
            listOf("⇧" to 1.4f, "" to 4.6f, "." to 0.9f, "↵" to 1.6f)
        )
        var y = top
        var globalIndex = 0
        for ((rowIndex, row) in rows.withIndex()) {
            val inset = if (rowIndex == 1) 0.5f else 0f
            val total = row.sumOf { it.second.toDouble() }.toFloat() + inset * 2f
            val unit = (contentW - gap * (row.size - 1)) / total
            var x = left + inset * unit
            for ((col, pair) in row.withIndex()) {
                val rawLabel = pair.first
                val label = if (theme.isIos && rawLabel.length == 1 && rawLabel[0].isLetter()) rawLabel.lowercase() else rawLabel
                val weight = pair.second
                val kw = unit * weight
                val accent = rowIndex == 2 && (if (theme.isIos) col == 3 else (col == 3 || col == 0))
                val id = when {
                    rowIndex == 0 -> "q_${label.lowercase()}"
                    rowIndex == 1 -> "q_${label.lowercase()}"
                    col == 0 -> "mini_shift"
                    col == 1 -> "mini_space"
                    col == 2 -> "mini_period"
                    else -> "mini_enter"
                }
                miniKeys.add(MiniKey(id, label, RectF(x, y, x + kw, y + keyH), accent, globalIndex, rowIndex))
                globalIndex++
                x += kw + gap
            }
            y += keyH + gap
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) dpInt(300f) else MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, resolveSize(dpInt(166f), heightMeasureSpec))
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val now = SystemClock.uptimeMillis()
        val level = config.animation
        val t = if (level == 0) 0f else (now - startedAt) / 1000f

        // Rounded card clip
        clipPath.reset()
        clipPath.addRoundRect(RectF(0f, 0f, w, h), dp(22f), dp(22f), Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPath)

        canvas.drawRect(0f, 0f, w, h, bgPaint)
        blob1.alpha = (150f + 35f * sin(t * 0.4f)).toInt().coerceIn(0, 255)
        blob2.alpha = (130f + 30f * cos(t * 0.33f)).toInt().coerceIn(0, 255)
        blob3.alpha = 110
        drawBlob(canvas, blob1, w * (0.2f + 0.08f * sin(t * 0.23f + 0.4f)), h * (0.25f + 0.08f * cos(t * 0.19f)))
        drawBlob(canvas, blob2, w * (0.82f + 0.07f * cos(t * 0.17f + 1.2f)), h * (0.4f + 0.1f * sin(t * 0.21f + 0.6f)))
        drawBlob(canvas, blob3, w * (0.5f + 0.1f * sin(t * 0.15f + 2.1f)), h * 0.9f)

        // Mini toolbar
        val toolbarY = dp(21f)
        val gemX = dp(21f)
        canvas.save()
        canvas.translate(gemX, toolbarY)
        canvas.rotate(45f)
        tmpRect.set(-dp(5.5f), -dp(5.5f), dp(5.5f), dp(5.5f))
        keyAccentPaint.shader = LinearGradient(-dp(5f), -dp(5f), dp(5f), dp(5f), theme.accent, theme.accent2, Shader.TileMode.CLAMP)
        keyAccentPaint.alpha = 255
        canvas.drawRoundRect(tmpRect, dp(2f), dp(2f), keyAccentPaint)
        canvas.restore()

        miscTextPaint.textSize = sp(8.8f)
        miscTextPaint.typeface = LumenType.bold
        miscTextPaint.letterSpacing = 0.14f
        miscTextPaint.color = theme.keyText.withAlpha(235)
        drawTextInRect(canvas, "LUMEN", miscTextPaint, RectF(dp(31f), dp(12f), dp(74f), dp(30f)), fit = false)
        miscTextPaint.letterSpacing = 0f

        // Flow chip
        tmpRect.set(dp(82f), toolbarY - dp(8.5f), dp(134f), toolbarY + dp(8.5f))
        miscFillPaint.color = theme.accent.withAlphaF(0.15f)
        canvas.drawRoundRect(tmpRect, dp(8.5f), dp(8.5f), miscFillPaint)
        miscFillPaint.color = theme.accent
        canvas.drawCircle(tmpRect.left + dp(8f), toolbarY, dp(1.9f), miscFillPaint)
        miscTextPaint.textSize = sp(7.4f)
        miscTextPaint.typeface = LumenType.bold
        miscTextPaint.color = theme.accent.mix(theme.keyText, 0.15f)
        drawCenteredText(canvas, "62 WPM", miscTextPaint, tmpRect.left + dp(32f), toolbarY, fit = false)

        // Four faux tool buttons
        for (i in 0..3) {
            val cx = w - dp(22f) - i * dp(22f)
            miscFillPaint.color = theme.panel.withAlphaF(0.75f)
            canvas.drawCircle(cx, toolbarY, dp(8.5f), miscFillPaint)
            miscFillPaint.color = theme.keyTextMuted.withAlpha(220)
            if (i == 0) {
                canvas.drawCircle(cx, toolbarY, dp(2.4f), miscFillPaint)
            } else {
                canvas.drawRoundRect(RectF(cx - dp(3.2f), toolbarY - dp(2.6f), cx + dp(3.2f), toolbarY + dp(2.6f)), dp(1.2f), dp(1.2f), miscFillPaint)
            }
        }

        // Mini suggestion strip
        val stripTop = dp(36f)
        val stripH = dp(16f)
        val stripGap = dp(5f)
        val stripW = (w - dp(24f) - stripGap * 2f) / 3f
        val words = listOf("flow", "lumen", "type")
        for (i in 0..2) {
            val left = dp(12f) + i * (stripW + stripGap)
            tmpRect.set(left, stripTop, left + stripW, stripTop + stripH)
            if (theme.isIos) {
                if (i > 0) {
                    miscStrokePaint.color = theme.keyText.withAlpha(36)
                    miscStrokePaint.strokeWidth = dp(0.7f)
                    val x = left - stripGap / 2f
                    canvas.drawLine(x, stripTop + dp(3f), x, stripTop + stripH - dp(3f), miscStrokePaint)
                }
                miscTextPaint.textSize = sp(8.2f)
                miscTextPaint.typeface = LumenType.regular
                miscTextPaint.color = theme.keyText.withAlpha(240)
            } else {
                miscFillPaint.color = theme.panel.withAlphaF(0.74f)
                canvas.drawRoundRect(tmpRect, dp(6f), dp(6f), miscFillPaint)
                miscTextPaint.textSize = sp(7.8f)
                miscTextPaint.typeface = LumenType.medium
                miscTextPaint.color = theme.keyText.withAlpha(230)
            }
            drawCenteredText(canvas, words[i], miscTextPaint, tmpRect.centerX(), tmpRect.centerY(), fit = false)
        }

        // Demo press timing
        val period = when (level) {
            0 -> Long.MAX_VALUE / 4
            1 -> 1500L
            2 -> 1100L
            else -> 800L
        }
        val elapsedTotal = now - startedAt
        val cycle = ((elapsedTotal / period).toInt()) % demoIds.size
        val elapsed = elapsedTotal % period
        val pressedId = if (level == 0) "" else demoIds[cycle]
        val prevId = if (level == 0) "" else demoIds[(cycle + demoIds.size - 1) % demoIds.size]
        if (level > 0 && cycle != lastCycle) {
            lastCycle = cycle
            val pressed = miniKeys.firstOrNull { it.id == pressedId }
            if (pressed != null) {
                val count = if (level >= 3) 8 else 5
                repeat(count) {
                    val angle = Random.nextFloat() * Math.PI.toFloat() * 2f
                    val speed = dp(18f + Random.nextFloat() * 46f)
                    sparks.add(
                        Spark(
                            pressed.rect.centerX(), pressed.rect.centerY(),
                            cos(angle) * speed, -abs(sin(angle)) * speed - dp(10f),
                            now, (260 + Random.nextInt(220)).toLong(), dp(1.1f + Random.nextFloat() * 1.5f),
                            if (Random.nextBoolean()) theme.accent else theme.accent2
                        )
                    )
                }
                while (sparks.size > 40) sparks.removeAt(0)
            }
        }

        // Glide trail from previous key to current key
        if (level >= 2 && elapsed < 480L) {
            val a = miniKeys.firstOrNull { it.id == prevId }?.rect?.centerX()
            val b = miniKeys.firstOrNull { it.id == pressedId }?.rect?.centerX()
            val keyY = miniKeys.firstOrNull { it.id == pressedId }?.rect?.centerY()
            if (a != null && b != null && keyY != null) {
                val fade = (1f - elapsed / 480f).coerceIn(0f, 1f)
                val path = Path()
                path.moveTo(a, keyY)
                path.quadTo((a + b) / 2f, keyY - dp(26f), b, keyY)
                trailStroke.strokeWidth = dp(5f)
                trailStroke.color = theme.accent.withAlphaF(fade * 0.18f)
                canvas.drawPath(path, trailStroke)
                trailStroke.strokeWidth = dp(1.8f)
                trailStroke.color = theme.accent2.withAlphaF(fade * 0.7f)
                canvas.drawPath(path, trailStroke)
            }
        }

        // Keys
        for (mk in miniKeys) {
            drawMiniKey(canvas, mk, pressedId, elapsed, level)
        }

        // Sparks
        val it = sparks.iterator()
        while (it.hasNext()) {
            val s = it.next()
            val st = (now - s.born).toFloat() / s.life
            if (st >= 1f) {
                it.remove()
                continue
            }
            val sx = s.x + s.vx * st
            val sy = s.y + s.vy * st + 0.5f * dp(40f) * st * st
            sparkPaint.color = s.color.withAlphaF((1f - st) * (1f - st))
            canvas.drawCircle(sx, sy, s.size * (1f - 0.4f * st), sparkPaint)
        }

        // Popup bubble above the demo key
        if (level > 0 && elapsed < 320L) {
            val pressed = miniKeys.firstOrNull { it.id == pressedId }
            if (pressed != null) {
                val label = pressed.label
                val hold = clamp01(elapsed / 90f)
                val appear = easeOutBack(clamp01((hold - 0.35f) / 0.65f))
                val bubbleW = dp(34f)
                val bubbleH = dp(28f)
                val cx = pressed.rect.centerX().coerceIn(dp(22f), w - dp(22f))
                val bottom = pressed.rect.top - dp(6f)
                val top = bottom - bubbleH
                tmpRect.set(cx - bubbleW / 2f, top, cx + bubbleW / 2f, bottom)
                canvas.save()
                canvas.translate(cx, bottom)
                canvas.scale(0.75f + 0.25f * appear, 0.75f + 0.25f * appear)
                canvas.translate(-cx, -bottom)
                keyShadowPaint.color = if (theme.isIos) (if (theme.isLight) 0x33000000 else 0x55000000) else 0x44000000
                tmpRect2.set(tmpRect)
                tmpRect2.offset(0f, dp(2.5f))
                canvas.drawRoundRect(tmpRect2, dp(9f), dp(9f), keyShadowPaint)
                if (theme.isIos) {
                    keyFillPaint.color = theme.keyTop
                    canvas.drawRoundRect(tmpRect, dp(9f), dp(9f), keyFillPaint)
                    popupTextPaint.textSize = sp(15f)
                    popupTextPaint.typeface = LumenType.regular
                    popupTextPaint.color = theme.keyText
                } else {
                    popupPaint.shader = LinearGradient(tmpRect.left, tmpRect.top, tmpRect.right, tmpRect.bottom, theme.accent, theme.accent2, Shader.TileMode.CLAMP)
                    popupPaint.alpha = 255
                    canvas.drawRoundRect(tmpRect, dp(9f), dp(9f), popupPaint)
                    popupTextPaint.textSize = sp(13f)
                    popupTextPaint.typeface = LumenType.bold
                    popupTextPaint.color = theme.accent.onColor()
                }
                drawCenteredText(canvas, label, popupTextPaint, cx, tmpRect.centerY(), fit = false)
                canvas.restore()
            }
        }

        canvas.restore()

        if (isAttachedToWindow && level > 0) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawBlob(canvas: Canvas, paint: Paint, cx: Float, cy: Float) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.drawCircle(0f, 0f, blobRadius, paint)
        canvas.restore()
    }

    private fun drawMiniKey(canvas: Canvas, mk: MiniKey, pressedId: String, elapsed: Long, level: Int) {
        val key = mk.rect
        val radius = min(dp(config.keyRadiusDp * 0.44f), key.height() / 2f)
        var pressAmount = 0f
        var glow = 0f
        var rippleProgress = -1f
        if (level > 0 && mk.id == pressedId) {
            if (elapsed < 260L) {
                val hold = clamp01(elapsed / 85f)
                pressAmount = 0.085f * hold
                glow = hold
                rippleProgress = clamp01(elapsed / 500f)
            } else {
                val st = (elapsed - 260L) / 360f
                if (st < 1f) {
                    pressAmount = 0.085f * springDecay(st)
                    glow = (1f - st) * (1f - st) * 0.75f
                    rippleProgress = clamp01(elapsed / 500f)
                }
            }
        }
        val cx = key.centerX()
        val cy = key.centerY()
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(1f - pressAmount, 1f - pressAmount)
        canvas.translate(-cx, -cy)

        val ios = theme.isIos
        val special = ios && mk.id == "mini_shift"

        // Shadow
        keyShadowPaint.color = when {
            ios && theme.isLight -> 0x26000000
            ios -> 0x4D000000
            theme.isLight -> 0x221B1F4B
            else -> 0x55000000
        }
        tmpRect.set(key)
        tmpRect.offset(0f, dp(if (ios) 1f else 1.8f))
        canvas.drawRoundRect(tmpRect, radius, radius, keyShadowPaint)

        // Body
        if (mk.accent) {
            keyAccentPaint.shader = LinearGradient(key.left, key.top, key.right, key.bottom, theme.accent, theme.accent2, Shader.TileMode.CLAMP)
            keyAccentPaint.alpha = 255
            canvas.drawRoundRect(key, radius, radius, keyAccentPaint)
        } else {
            keyFillPaint.color = when {
                ios && special -> theme.specialKeyTop
                ios -> theme.keyTop
                else -> theme.keyBottom.mix(theme.keyTop, 0.45f)
            }
            canvas.drawRoundRect(key, radius, radius, keyFillPaint)
        }
        if (glow > 0.01f) {
            keyFillPaint.color = when {
                ios && mk.accent -> Color.WHITE.withAlphaF(glow * 0.18f)
                ios -> (if (theme.isLight) Color.BLACK else Color.WHITE).withAlphaF(glow * 0.09f)
                mk.accent -> Color.WHITE.withAlphaF(glow * 0.2f)
                else -> theme.accent.withAlphaF(glow * 0.2f)
            }
            canvas.drawRoundRect(key, radius, radius, keyFillPaint)
        }
        if (!ios) {
            keyStrokePaint.strokeWidth = dp(0.9f)
            keyStrokePaint.color = if (glow > 0.02f) theme.accent.withAlphaF(0.65f * glow) else theme.keyBorder
            tmpRect.set(key)
            tmpRect.inset(dp(0.45f), dp(0.45f))
            canvas.drawRoundRect(tmpRect, radius - dp(0.45f), radius - dp(0.45f), keyStrokePaint)
        }

        // Ripple
        if (!ios && rippleProgress in 0f..0.999f) {
            clipPath.reset()
            clipPath.addRoundRect(key, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clipPath)
            val rr = hypot(key.width(), key.height()) * 0.8f * easeOutCubic(rippleProgress) + dp(1f)
            val fade = (1f - rippleProgress) * (1f - rippleProgress)
            val color = if (mk.accent) Color.WHITE else theme.accent
            sparkPaint.color = color.withAlphaF(fade * 0.25f)
            canvas.drawCircle(cx, cy, rr, sparkPaint)
            trailStroke.strokeWidth = dp(1.4f)
            trailStroke.color = color.withAlphaF(fade * 0.75f)
            canvas.drawCircle(cx, cy, rr, trailStroke)
            canvas.restore()
        }

        // Label
        val fg = when {
            mk.accent -> theme.accent.onColor()
            special -> theme.specialKeyText
            else -> theme.keyText
        }
        if (mk.label.isEmpty()) {
            if (!ios) {
                // Space bar flow mark
                val barW = dp(11f)
                val barH = dp(2f)
                tmpRect.set(cx - barW, cy - barH, cx + barW, cy + barH)
                keyAccentPaint.shader = LinearGradient(cx - barW, cy, cx + barW, cy, theme.accent, theme.accent2, Shader.TileMode.CLAMP)
                keyAccentPaint.alpha = 170
                canvas.drawRoundRect(tmpRect, barH, barH, keyAccentPaint)
            }
        } else {
            keyTextPaint.textSize = if (mk.label.length == 1) sp(if (ios) 10.4f else 9.6f) else sp(9f)
            keyTextPaint.typeface = if (ios) LumenType.regular else if (mk.label == "⇧" || mk.label == "↵") LumenType.regular else LumenType.medium
            keyTextPaint.color = fg
            drawCenteredText(canvas, mk.label, keyTextPaint, cx, cy + dp(0.3f), key.width() - dp(3f))
        }
        canvas.restore()
    }
}

/** Decorative animated hero used on the Lumen home screen. */
class HeroView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private data class Keycap(val letter: String, val x: Float, val y: Float, val primary: Boolean)

    private val startedAt = SystemClock.uptimeMillis()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blob1 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blob2 = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blob3 = Paint(Paint.ANTI_ALIAS_FLAG)
    private var blobRadius = 0f
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyPaint = fillPaint(Color.WHITE)
    private val keyBorder = strokePaint(Color.WHITE, 1f)
    private val keyTextPaint = textPaint(Color.WHITE, 21f, LumenType.bold, Paint.Align.CENTER)
    private val keyShadowPaint = fillPaint(0x66000000)
    private val brandPaint = textPaint(0xFF9D8CFF.toInt(), 11f, LumenType.bold, Paint.Align.LEFT, 0.2f)
    private val titlePaint = textPaint(0xFFF6F7FF.toInt(), 36f, LumenType.bold)
    private val subtitlePaint = textPaint(0xFFA2ACD0.toInt(), 12.5f, LumenType.regular)
    private val tmpRect = RectF()

    init {
        isClickable = false
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) dpInt(360f) else MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, resolveSize(dpInt(236f), heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        bgPaint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF070A18.toInt(), 0xFF0B0F25.toInt(), Shader.TileMode.CLAMP)
        blobRadius = max(w * 0.62f, dp(230f))
        blob1.shader = RadialGradient(0f, 0f, blobRadius, intArrayOf(0xFF7C5CFF.toInt().withAlpha(170), 0x007C5CFF), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        blob2.shader = RadialGradient(0f, 0f, blobRadius, intArrayOf(0xFF2EE6FF.toInt().withAlpha(120), 0x002EE6FF), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        blob3.shader = RadialGradient(0f, 0f, blobRadius, intArrayOf(0xFFFF5CA8.toInt().withAlpha(80), 0x00FF5CA8), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = (SystemClock.uptimeMillis() - startedAt) / 1000f
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        drawBlob(canvas, blob1, w * (0.22f + 0.06f * sin(t * 0.22f)), h * (0.28f + 0.08f * cos(t * 0.19f + 0.5f)))
        drawBlob(canvas, blob2, w * (0.82f + 0.06f * cos(t * 0.18f + 1.2f)), h * (0.36f + 0.08f * sin(t * 0.21f)))
        drawBlob(canvas, blob3, w * (0.55f + 0.08f * sin(t * 0.16f + 2.2f)), h * 0.94f)

        val contentW = min(w.toFloat(), dp(560f))
        val left = (w - contentW) / 2f + dp(22f)
        val right = (w + contentW) / 2f

        brandPaint.textSize = sp(11f)
        brandPaint.color = 0xFFA99BFF.toInt()
        canvas.drawText("LUMEN KEYBOARD", left, dp(42f), brandPaint)

        titlePaint.textSize = sp(36f)
        titlePaint.color = 0xFFF6F7FF.toInt()
        canvas.drawText("Type in", left, dp(92f), titlePaint)
        canvas.drawText("motion.", left, dp(134f), titlePaint)

        subtitlePaint.textSize = sp(12.5f)
        subtitlePaint.color = 0xFFA2ACD0.toInt()
        canvas.drawText("A fluid keyboard, uniquely yours.", left, dp(164f), subtitlePaint)

        // Floating keycaps
        val keys = listOf(
            Keycap("L", right - dp(38f), dp(80f), true),
            Keycap("U", right - dp(88f), dp(132f), false),
            Keycap("X", right - dp(36f), dp(182f), false)
        )
        for ((i, k) in keys.withIndex()) {
            val letter = k.letter
            val baseX = k.x
            val baseY = k.y
            val primary = k.primary
            val bob = sin(t * 1.1f + i * 1.4f) * dp(5f)
            val rot = sin(t * 0.7f + i * 0.9f) * 6f
            val size = dp(50f)
            canvas.save()
            canvas.translate(baseX, baseY + bob)
            canvas.rotate(rot)
            tmpRect.set(-size / 2f, -size / 2f, size / 2f, size / 2f)
            keyShadowPaint.color = 0x66000000
            tmpRect.offset(0f, dp(4f))
            canvas.drawRoundRect(tmpRect, dp(16f), dp(16f), keyShadowPaint)
            tmpRect.offset(0f, -dp(4f))
            if (primary) {
                accentPaint.shader = LinearGradient(-size / 2f, -size / 2f, size / 2f, size / 2f, 0xFF7C5CFF.toInt(), 0xFF2EE6FF.toInt(), Shader.TileMode.CLAMP)
                accentPaint.alpha = 255
                canvas.drawRoundRect(tmpRect, dp(16f), dp(16f), accentPaint)
            } else {
                keyPaint.color = 0xFF1C2347.toInt()
                canvas.drawRoundRect(tmpRect, dp(16f), dp(16f), keyPaint)
                keyBorder.color = 0x33FFFFFF
                keyBorder.strokeWidth = dp(1f)
                canvas.drawRoundRect(tmpRect, dp(16f), dp(16f), keyBorder)
            }
            keyTextPaint.textSize = sp(21f)
            keyTextPaint.color = if (primary) 0xFF7C5CFF.toInt().onColor() else 0xFFF4F6FF.toInt()
            drawCenteredText(canvas, letter, keyTextPaint, 0f, 0f, fit = false)
            canvas.restore()
        }

        // Bottom fade into the page background
        val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        fadePaint.shader = LinearGradient(0f, h - dp(54f), 0f, h, 0x00080B18, 0xFF080B18.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, h - dp(54f), w, h, fadePaint)

        if (isAttachedToWindow) postInvalidateDelayed(33L)
    }

    private fun drawBlob(canvas: Canvas, paint: Paint, cx: Float, cy: Float) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.drawCircle(0f, 0f, blobRadius, paint)
        canvas.restore()
    }
}
