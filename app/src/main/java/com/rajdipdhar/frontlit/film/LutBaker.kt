package com.rajdipdhar.frontlit.film

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * Turns a [FilmLook] into a 3D lookup table.
 *
 * The order follows how film works: light is balanced and exposed in linear space, each layer
 * responds through its own curve, and the dyes then give the result its colour. Hue work happens in
 * OKLab so that moving one colour does not quietly change its brightness.
 */
object LutBaker {
    const val SIZE = 33

    /** Mid-grey in display encoding; the point contrast pivots around. */
    private const val PIVOT = 0.46f

    /** Linear light above which highlights start to compress. */
    private const val KNEE = 0.72f

    /** RGB triples with red varying fastest, ready for `glTexImage3D`. */
    fun bake(look: FilmLook, size: Int = SIZE): FloatArray {
        val out = FloatArray(size * size * size * 3)
        val rgb = FloatArray(3)
        var i = 0
        for (b in 0 until size) for (g in 0 until size) for (r in 0 until size) {
            rgb[0] = r / (size - 1f)
            rgb[1] = g / (size - 1f)
            rgb[2] = b / (size - 1f)
            if (!look.isIdentity) develop(look, rgb)
            rgb.copyInto(out, i)
            i += 3
        }
        return out
    }

    /** Applies [look] in place to one display-encoded sRGB colour. */
    fun develop(look: FilmLook, rgb: FloatArray) {
        val gain = 2f.pow(look.exposure)
        // Warmth trades red against blue; green moves slightly so neutrals keep their brightness.
        var whiteR = gain * (1f + look.warmth * 0.55f)
        var whiteG = gain * (1f - look.warmth * 0.09f)
        var whiteB = gain * (1f - look.warmth * 0.75f)
        var r = toLinear(rgb[0]) * whiteR
        var g = toLinear(rgb[1]) * whiteG
        var b = toLinear(rgb[2]) * whiteB

        look.mono?.let { (wr, wg, wb) ->
            val total = wr + wg + wb
            r = (r * wr + g * wg + b * wb) / total
            g = r
            b = r
            whiteR = (whiteR * wr + whiteG * wg + whiteB * wb) / total
            whiteG = whiteR
            whiteB = whiteR
        }

        r = toLinear(curve(toDisplay(shoulder(r, whiteR)), look.red))
        g = toLinear(curve(toDisplay(shoulder(g, whiteG)), look.green))
        b = toLinear(curve(toDisplay(shoulder(b, whiteB)), look.blue))

        // Linear sRGB to OKLab.
        val l = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
        val m = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
        val s = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
        var light = 0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s
        var labA = 1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s
        var labB = 0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s

        if (look.mono == null) {
            var chroma = hypot(labA, labB)
            var hue = atan2(labB, labA)
            val degrees = Math.toDegrees(hue.toDouble()).toFloat()
            // Near-neutral colours have no meaningful hue, so hue work fades in with chroma.
            val confidence = smooth(chroma / 0.06f)
            var scale = look.saturation
            for (shift in look.hues) {
                val weight = confidence * smooth(1f - angleBetween(degrees, shift.center) / shift.width)
                hue += Math.toRadians((shift.rotate * weight).toDouble()).toFloat()
                scale *= 1f + (shift.chroma - 1f) * weight
                light += shift.lightness * weight
            }
            chroma *= scale
            labA = chroma * cos(hue)
            labB = chroma * sin(hue)
        }

        val high = smooth(light)
        // Tints fade out at the very ends so black stays black and white stays white.
        val room = smooth(light / 0.18f) * smooth((1.04f - light) / 0.16f)
        labA += (look.shadowTint.a * (1f - high) + look.highlightTint.a * high) * room
        labB += (look.shadowTint.b * (1f - high) + look.highlightTint.b * high) * room

        toRgbInGamut(light.coerceIn(0f, 1f), labA, labB, rgb)
    }

    /**
     * Rolls off light pushed past white instead of clipping it. [white] is where an unexposed white
     * ends up; it lands exactly on 1, and the curve leaves the straight part without a kink.
     */
    private fun shoulder(x: Float, white: Float): Float {
        if (x <= KNEE || white <= 1f) return x
        val span = ((white - KNEE) / (1f - KNEE)).coerceAtMost(2f)
        val t = ((x - KNEE) / (1f - KNEE)).coerceAtMost(span)
        return KNEE + (1f - KNEE) * (t - t * t * (span - 1f) / (span * span))
    }

    private fun curve(value: Float, tone: ToneCurve): Float {
        val x = value.coerceIn(0f, 1f)
        val s = if (x < PIVOT) {
            PIVOT * (x / PIVOT).pow(tone.contrast)
        } else {
            1f - (1f - PIVOT) * ((1f - x) / (1f - PIVOT)).pow(tone.contrast)
        }
        return tone.black + (tone.white - tone.black) * s
    }

    /** Converts OKLab to display sRGB, giving up chroma rather than hue when out of gamut. */
    private fun toRgbInGamut(light: Float, a: Float, b: Float, out: FloatArray) {
        if (!writeLinear(light, a, b, out)) {
            var low = 0f
            var high = 1f
            repeat(10) {
                val mid = (low + high) / 2
                if (writeLinear(light, a * mid, b * mid, out)) low = mid else high = mid
            }
            writeLinear(light, a * low, b * low, out)
        }
        for (i in 0..2) out[i] = toDisplay(out[i].coerceIn(0f, 1f))
    }

    private fun writeLinear(light: Float, a: Float, b: Float, out: FloatArray): Boolean {
        val l = (light + 0.3963377774f * a + 0.2158037573f * b).let { it * it * it }
        val m = (light - 0.1055613458f * a - 0.0638541728f * b).let { it * it * it }
        val s = (light - 0.0894841775f * a - 1.2914855480f * b).let { it * it * it }
        out[0] = 4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s
        out[1] = -1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s
        out[2] = -0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s
        return out.all { it in -0.0005f..1.0005f }
    }

    private fun toLinear(v: Float): Float =
        if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)

    private fun toDisplay(v: Float): Float =
        if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1f / 2.4f) - 0.055f

    private fun smooth(v: Float): Float {
        val x = v.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    private fun angleBetween(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }
}
