package com.lumen.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

fun Context.dp(value: Float): Float = value * resources.displayMetrics.density

fun Context.dpInt(value: Float): Int = (dp(value) + 0.5f).toInt()

fun Context.sp(value: Float): Float = value * resources.displayMetrics.scaledDensity

fun View.dp(value: Float): Float = context.dp(value)

fun View.dpInt(value: Float): Int = context.dpInt(value)

fun View.sp(value: Float): Float = context.sp(value)

fun clamp01(value: Float): Float = value.coerceIn(0f, 1f)

fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

fun Int.mix(other: Int, t: Float): Int {
    val f = clamp01(t)
    val a = lerp(Color.alpha(this).toFloat(), Color.alpha(other).toFloat(), f).toInt()
    val r = lerp(Color.red(this).toFloat(), Color.red(other).toFloat(), f).toInt()
    val g = lerp(Color.green(this).toFloat(), Color.green(other).toFloat(), f).toInt()
    val b = lerp(Color.blue(this).toFloat(), Color.blue(other).toFloat(), f).toInt()
    return Color.argb(a, r, g, b)
}

fun Int.withAlpha(alpha: Int): Int = (this and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

fun Int.withAlphaF(fraction: Float): Int = withAlpha((clamp01(fraction) * 255f).toInt())

/** Picks a readable foreground for a coloured surface. */
fun Int.onColor(): Int {
    val lum = (0.299f * Color.red(this) + 0.587f * Color.green(this) + 0.114f * Color.blue(this)) / 255f
    return if (lum > 0.62f) 0xFF0B1020.toInt() else Color.WHITE
}

fun easeOutCubic(t: Float): Float {
    val x = clamp01(t)
    return 1f - (1f - x).pow(3)
}

fun easeOutBack(t: Float): Float {
    val x = clamp01(t)
    val c1 = 1.70158f
    val c3 = c1 + 1f
    return 1f + c3 * (x - 1f).pow(3) + c1 * (x - 1f).pow(2)
}

fun easeInOut(t: Float): Float {
    val x = clamp01(t)
    return if (x < 0.5f) 2f * x * x else 1f - (-2f * x + 2f).pow(2) / 2f
}

/** Damped spring that starts at 0 and settles at 0, used for key release bounce. */
fun springDecay(t: Float): Float {
    if (t <= 0f || t >= 1f) return 0f
    return exp(-8.5f * t) * cos(13.5f * t)
}

object LumenType {
    val regular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val bold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
}

fun fillPaint(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
    this.color = color
}

fun strokePaint(color: Int, width: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    this.color = color
    strokeWidth = width
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
}

fun textPaint(
    color: Int,
    size: Float,
    typeface: Typeface = LumenType.medium,
    align: Paint.Align = Paint.Align.LEFT,
    letterSpacing: Float = 0f
): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.color = color
    textSize = size
    this.typeface = typeface
    textAlign = align
    this.letterSpacing = letterSpacing
}

fun fitText(text: String, paint: Paint, maxWidth: Float): String {
    if (maxWidth <= 0f) return ""
    if (paint.measureText(text) <= maxWidth) return text
    val ellipsis = "…"
    val ellipsisWidth = paint.measureText(ellipsis)
    var end = text.length
    while (end > 1 && paint.measureText(text, 0, end) + ellipsisWidth > maxWidth) {
        end--
    }
    return text.substring(0, end).trimEnd() + ellipsis
}

fun drawCenteredText(
    canvas: Canvas,
    text: String,
    paint: Paint,
    cx: Float,
    cy: Float,
    maxWidth: Float? = null,
    fit: Boolean = true
) {
    val shown = if (fit && maxWidth != null) fitText(text, paint, maxWidth) else text
    val metrics = paint.fontMetrics
    val baseline = cy - (metrics.ascent + metrics.descent) / 2f
    val oldAlign = paint.textAlign
    paint.textAlign = Paint.Align.CENTER
    canvas.drawText(shown, cx, baseline, paint)
    paint.textAlign = oldAlign
}

fun drawTextInRect(
    canvas: Canvas,
    text: String,
    paint: Paint,
    rect: RectF,
    horizontalPadding: Float = 0f,
    fit: Boolean = true
) {
    val shown = if (fit) fitText(text, paint, rect.width() - horizontalPadding * 2f) else text
    val metrics = paint.fontMetrics
    val baseline = rect.centerY() - (metrics.ascent + metrics.descent) / 2f
    val oldAlign = paint.textAlign
    paint.textAlign = Paint.Align.LEFT
    canvas.drawText(shown, rect.left + horizontalPadding, baseline, paint)
    paint.textAlign = oldAlign
}

fun roundedDrawable(
    color: Int,
    radius: Float,
    strokeColor: Int = Color.TRANSPARENT,
    strokeWidth: Float = 0f
): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.RECTANGLE
    cornerRadius = radius
    setColor(color)
    if (strokeWidth > 0f) setStroke(strokeWidth.toInt().coerceAtLeast(1), strokeColor)
}

fun gradientDrawable(
    colors: IntArray,
    radius: Float,
    orientation: GradientDrawable.Orientation = GradientDrawable.Orientation.TL_BR,
    strokeColor: Int = Color.TRANSPARENT,
    strokeWidth: Float = 0f
): GradientDrawable = GradientDrawable(orientation, colors).apply {
    shape = GradientDrawable.RECTANGLE
    cornerRadius = radius
    if (strokeWidth > 0f) setStroke(strokeWidth.toInt().coerceAtLeast(1), strokeColor)
}

/** Simple deterministic pseudo-random helper so previews look alive without allocating Random objects. */
fun wave(time: Float, speed: Float, phase: Float): Float = sin(time * speed + phase)

fun orbit(time: Float, speed: Float, phase: Float): Float = cos(time * speed + phase)

fun almostEqual(a: Float, b: Float, epsilon: Float = 0.001f): Boolean = abs(a - b) < epsilon
