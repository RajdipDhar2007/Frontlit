package com.rajdipdhar.frontlit.portrait

/**
 * How much of each point is person rather than background. Instead of the answer itself it holds four
 * numbers for each point: red, green and blue weights and an offset. Applied to the picture's own colours
 * at full size, they follow every hair, although the matte itself is small.
 */
class Matte(val width: Int, val height: Int, val weights: FloatArray, val hasPerson: Boolean)

/**
 * Turns a rough outline into a fine one with a guided filter (He, Sun and Tang, 2010): within every
 * small window it finds how the outline follows from colour, so that edges land where colours change.
 */
class MatteMaker(private val width: Int, private val height: Int, private val radius: Int) {
    private val size = width * height
    private val columns = FloatArray(width)
    private val scratch = FloatArray(size)

    /** [colors] is the picture as 0xRRGGBB, [mask] the rough outline from 0 to 1. */
    fun make(colors: IntArray, mask: FloatArray): Matte {
        val r = FloatArray(size) { (colors[it] shr 16 and 255) / 255f }
        val g = FloatArray(size) { (colors[it] shr 8 and 255) / 255f }
        val b = FloatArray(size) { (colors[it] and 255) / 255f }
        val mr = mean(r)
        val mg = mean(g)
        val mb = mean(b)
        val mp = mean(mask)
        val rr = mean(times(r, r))
        val rg = mean(times(r, g))
        val rb = mean(times(r, b))
        val gg = mean(times(g, g))
        val gb = mean(times(g, b))
        val bb = mean(times(b, b))
        val rp = mean(times(r, mask))
        val gp = mean(times(g, mask))
        val bp = mean(times(b, mask))
        val offset = FloatArray(size)
        for (i in 0 until size) {
            // Solve a small symmetric system: how the colours vary together, against how they vary with the outline.
            val a11 = rr[i] - mr[i] * mr[i] + SMOOTHNESS
            val a12 = rg[i] - mr[i] * mg[i]
            val a13 = rb[i] - mr[i] * mb[i]
            val a22 = gg[i] - mg[i] * mg[i] + SMOOTHNESS
            val a23 = gb[i] - mg[i] * mb[i]
            val a33 = bb[i] - mb[i] * mb[i] + SMOOTHNESS
            val c1 = rp[i] - mr[i] * mp[i]
            val c2 = gp[i] - mg[i] * mp[i]
            val c3 = bp[i] - mb[i] * mp[i]
            val i11 = a22 * a33 - a23 * a23
            val i12 = a13 * a23 - a12 * a33
            val i13 = a12 * a23 - a13 * a22
            val i22 = a11 * a33 - a13 * a13
            val i23 = a12 * a13 - a11 * a23
            val i33 = a11 * a22 - a12 * a12
            val scale = 1f / (a11 * i11 + a12 * i12 + a13 * i13)
            val x = (i11 * c1 + i12 * c2 + i13 * c3) * scale
            val y = (i12 * c1 + i22 * c2 + i23 * c3) * scale
            val z = (i13 * c1 + i23 * c2 + i33 * c3) * scale
            offset[i] = mp[i] - x * mr[i] - y * mg[i] - z * mb[i]
            r[i] = x
            g[i] = y
            b[i] = z
        }
        val parts = arrayOf(mean(r), mean(g), mean(b), mean(offset))
        val weights = FloatArray(size * 4)
        for (i in 0 until size) {
            // Colour is only to be trusted near the outline: a wallpaper can match a shirt, and a shirt
            // can match the wall. Away from it, what is clearly background or clearly person stays so.
            val near = step(0.12f, 0.38f, mp[i])
            val inside = step(0.7f, 0.95f, mp[i])
            for (k in 0..3) weights[i * 4 + k] = parts[k][i] * near * (1 - inside)
            weights[i * 4 + 3] += inside
        }
        return Matte(width, height, weights, hasPerson = mask.count { it > 0.5f } > size * LEAST_PERSON)
    }

    private fun step(from: Float, to: Float, x: Float): Float {
        val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    private fun times(a: FloatArray, b: FloatArray) = FloatArray(size) { a[it] * b[it] }

    /** The average of the window around every point, in the same time whatever its size. */
    private fun mean(of: FloatArray): FloatArray {
        for (y in 0 until height) {
            val row = y * width
            var sum = 0f
            for (x in 0 until minOf(radius, width)) sum += of[row + x]
            for (x in 0 until width) {
                if (x + radius < width) sum += of[row + x + radius]
                if (x - radius - 1 >= 0) sum -= of[row + x - radius - 1]
                scratch[row + x] = sum / (minOf(x + radius, width - 1) - maxOf(x - radius, 0) + 1)
            }
        }
        val out = FloatArray(size)
        columns.fill(0f)
        for (y in 0 until minOf(radius, height)) for (x in 0 until width) columns[x] += scratch[y * width + x]
        for (y in 0 until height) {
            val count = minOf(y + radius, height - 1) - maxOf(y - radius, 0) + 1
            for (x in 0 until width) {
                if (y + radius < height) columns[x] += scratch[(y + radius) * width + x]
                if (y - radius - 1 >= 0) columns[x] -= scratch[(y - radius - 1) * width + x]
                out[y * width + x] = columns[x] / count
            }
        }
        return out
    }

    private companion object {
        const val SMOOTHNESS = 1e-3f
        const val LEAST_PERSON = 0.015f
    }
}
