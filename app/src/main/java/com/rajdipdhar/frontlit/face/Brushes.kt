package com.rajdipdhar.frontlit.face

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Region
import android.graphics.Shader
import androidx.core.graphics.withSave
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Small drawing vocabulary shared by all the filter art. */
internal fun ink(color: Long, alpha: Float = 1f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.color = color.toInt()
    this.alpha = (Color.alpha(color.toInt()) * alpha).toInt()
}

internal fun line(color: Long, width: Float, alpha: Float = 1f) = ink(color, alpha).apply {
    style = Paint.Style.STROKE
    strokeWidth = width
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
}

internal fun Paint.blur(radius: Float) = apply { maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL) }

internal fun Paint.down(top: Float, bottom: Float, vararg colors: Long) = apply {
    shader = LinearGradient(0f, top, 0f, bottom, colors.map(Long::toInt).toIntArray(), null, Shader.TileMode.CLAMP)
}

internal fun Paint.across(left: Float, right: Float, vararg colors: Long) = apply {
    shader = LinearGradient(left, 0f, right, 0f, colors.map(Long::toInt).toIntArray(), null, Shader.TileMode.CLAMP)
}

internal fun Paint.round(x: Float, y: Float, radius: Float, vararg colors: Long) = apply {
    shader = RadialGradient(x, y, radius, colors.map(Long::toInt).toIntArray(), null, Shader.TileMode.CLAMP)
}

internal fun shape(build: Path.() -> Unit) = Path().apply(build)

internal fun oval(x: Float, y: Float, rx: Float, ry: Float) = RectF(x - rx, y - ry, x + rx, y + ry)

internal fun Path.moved(dx: Float = 0f, dy: Float = 0f, scale: Float = 1f, aroundX: Float = 0f, aroundY: Float = 0f) = Path(this).also {
    it.transform(Matrix().apply { setScale(scale, scale, aroundX, aroundY); postTranslate(dx, dy) })
}

/** A soft patch of colour that fades to nothing at its edge. */
internal fun Canvas.glow(x: Float, y: Float, rx: Float, ry: Float, color: Long, alpha: Float) {
    withSave {
        scale(1f, ry / rx, x, y)
        val solid = color.toInt() and 0xFFFFFF
        fun step(a: Float) = ((a * alpha * 255).toInt() shl 24 or solid).toLong()
        drawCircle(x, y, rx, ink(0xFF000000).round(x, y, rx, step(1f), step(0.82f), step(0.48f), step(0.16f), step(0f)))
    }
}

internal fun heart(x: Float, y: Float, size: Float) = shape {
    moveTo(x, y + size * 0.92f)
    cubicTo(x - size * 0.35f, y + size * 0.55f, x - size * 1.12f, y + size * 0.12f, x - size * 1.02f, y - size * 0.44f)
    cubicTo(x - size * 0.94f, y - size * 0.98f, x - size * 0.24f, y - size * 1.0f, x, y - size * 0.42f)
    cubicTo(x + size * 0.24f, y - size * 1.0f, x + size * 0.94f, y - size * 0.98f, x + size * 1.02f, y - size * 0.44f)
    cubicTo(x + size * 1.12f, y + size * 0.12f, x + size * 0.35f, y + size * 0.55f, x, y + size * 0.92f)
    close()
}

/**
 * Fills [outline] with short hairs. [flow] gives the direction hair lies in at a point, in radians,
 * and [tone] its colour. Hairs that start near the edge spill over it, which is what makes it look soft.
 */
internal fun Canvas.fur(
    outline: Path, count: Int, length: Float, width: Float, seed: Int, alpha: Float = 0.85f,
    flow: (x: Float, y: Float) -> Float, tone: (x: Float, y: Float, random: Random) -> Long,
) {
    // Regions work in whole numbers, so the test is done on an enlarged copy.
    val grid = 8f
    val large = Path(outline).apply { transform(Matrix().apply { setScale(grid, grid) }) }
    val bounds = RectF().also { large.computeBounds(it, true) }
    val area = Region().apply {
        setPath(large, Region(bounds.left.toInt() - 1, bounds.top.toInt() - 1, bounds.right.toInt() + 1, bounds.bottom.toInt() + 1))
    }
    val random = Random(seed)
    val paint = line(0xFFFFFFFF, width)
    var drawn = 0
    var tries = 0
    while (drawn < count && tries < count * 6) {
        tries++
        val gx = bounds.left + random.nextFloat() * bounds.width()
        val gy = bounds.top + random.nextFloat() * bounds.height()
        if (!area.contains(gx.toInt(), gy.toInt())) continue
        drawn++
        val x = gx / grid
        val y = gy / grid
        val angle = flow(x, y) + (random.nextFloat() - 0.5f) * 0.5f
        val reach = length * (0.6f + random.nextFloat() * 0.7f)
        val bend = (random.nextFloat() - 0.5f) * 0.5f
        val hair = shape {
            moveTo(x, y)
            quadTo(
                x + cos(angle) * reach * 0.5f, y + sin(angle) * reach * 0.5f,
                x + cos(angle + bend) * reach, y + sin(angle + bend) * reach,
            )
        }
        paint.color = tone(x, y, random).toInt()
        paint.alpha = (alpha * 255 * (0.55f + random.nextFloat() * 0.45f)).toInt()
        paint.strokeWidth = width * (0.6f + random.nextFloat() * 0.7f)
        drawPath(hair, paint)
    }
}

/** Mixes two colours and varies the brightness a little, so no two hairs match. */
internal fun shade(from: Long, to: Long, amount: Float, random: Random, spread: Float = 0.12f): Long {
    val t = amount.coerceIn(0f, 1f)
    val k = 1f + (random.nextFloat() - 0.5f) * 2f * spread
    fun part(shift: Int): Long {
        val a = (from shr shift and 255).toFloat()
        val b = (to shr shift and 255).toFloat()
        return ((a + (b - a) * t) * k).toInt().coerceIn(0, 255).toLong() shl shift
    }
    return 0xFF000000 or part(16) or part(8) or part(0)
}

/** A four-pointed glint. */
internal fun Canvas.sparkle(x: Float, y: Float, size: Float, color: Long = 0xFFFFFFFF, alpha: Float = 1f) {
    glow(x, y, size * 0.7f, size * 0.7f, color, alpha * 0.5f)
    drawPath(
        shape {
            for (i in 0..7) {
                val a = i * PI.toFloat() / 4f
                val r = if (i % 2 == 0) size else size * 0.13f
                if (i == 0) moveTo(x + cos(a) * r, y + sin(a) * r) else lineTo(x + cos(a) * r, y + sin(a) * r)
            }
            close()
        },
        ink(color, alpha),
    )
}

internal fun away(x: Float, y: Float, fromX: Float, fromY: Float) = atan2(y - fromY, x - fromX)
