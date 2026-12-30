package com.rajdipdhar.frontlit.gl

import kotlin.math.sqrt

/**
 * How noisy a photo is, in each of [LEVELS] layers from fine to coarse. Values are standard deviations
 * on the 0..255 scale, for brightness and for colour.
 */
class Noise(private val light: FloatArray, private val color: FloatArray, private val doubt: Float = 0f) {
    /** One number for the whole photo: about 1 in daylight, 4 in a lamplit room, over 10 in the dark. */
    val level: Float get() = light[0]

    /** All layers together. */
    val total: Float get() = sqrt(light.sumOf { (it * it).toDouble() }.toFloat())

    /** 0 when the photo should be left alone, rising to 1 for one that needs all the help it can get. */
    val severity: Float get() = ((level - CLEAN) / (NOISY - CLEAN)).coerceIn(0f, 1f) * (1f - doubt)

    /**
     * Takes the camera's sensitivity into account. Fabric, skin and foliage can measure like noise, but
     * a photo taken at a low [iso] has next to none. 0 means the camera did not say.
     */
    fun at(iso: Int): Noise = Noise(
        light, color,
        doubt = if (iso > 0) 1f - ((iso - QUIET_ISO) / (LOUD_ISO - QUIET_ISO)).coerceIn(0f, 1f)
        else 1f - ((level - 3.5f) / 3f).coerceIn(0f, 1f),
    )

    private fun limit(sigma: Float, times: Float): Float = (sigma / 255f * SCALE).let { it * it } * times * severity

    fun lightLimit(layer: Int) = limit(light[layer], LIGHT[layer])
    fun colorLimit(layer: Int) = limit(color[layer], COLOR)

    companion object {
        val none = Noise(FloatArray(5), FloatArray(5))
        const val LEVELS = 5
        const val PATCH = 160

        /** Matches the scale the shaders work in. */
        private const val SCALE = 32f
        private const val CLEAN = 1.6f
        private const val NOISY = 5f
        private const val QUIET_ISO = 200f
        private const val LOUD_ISO = 800f
        private val LIGHT = floatArrayOf(1.7f, 1.5f, 1.2f, 0.9f, 0.7f)
        private const val COLOR = 3f

        // Coarse layers hold real shading too; noise there can only be so strong next to the finest.
        private val LIGHT_CAP = floatArrayOf(1f, 0.62f, 0.4f, 0.24f, 0.14f)
        private val COLOR_CAP = floatArrayOf(0.8f, 0.6f, 0.4f, 0.26f, 0.16f)

        /**
         * Measures the noise from [patches], squares of [PATCH] by [PATCH] pixels (0xRRGGBB) from all
         * over the photo. The flattest parts say what the noise is; anything stronger is the picture.
         */
        fun measure(patches: List<IntArray>): Noise {
            val found = List(3) { List(LEVELS) { ArrayList<Float>() } }
            val n = PATCH
            for (patch in patches) {
                val planes = Array(3) { FloatArray(n * n) }
                for (i in patch.indices) {
                    val r = (patch[i] shr 16 and 255).toFloat()
                    val g = (patch[i] shr 8 and 255).toFloat()
                    val b = (patch[i] and 255).toFloat()
                    val y = r * 0.299f + g * 0.587f + b * 0.114f
                    planes[0][i] = y
                    planes[1][i] = (b - y) * 0.564f
                    planes[2][i] = (r - y) * 0.713f
                }
                for (plane in 0..2) {
                    var fine = planes[plane]
                    for (level in 0 until LEVELS) {
                        val coarse = blur(fine, n, 1 shl level)
                        collect(fine, coarse, n, 1 shl level, found[plane][level])
                        fine = coarse
                    }
                }
            }
            fun quiet(plane: Int, level: Int) = found[plane][level].apply { sort() }.let { sqrt(it[it.size / 4]) }
            val light = FloatArray(LEVELS) { quiet(0, it) }
            for (i in 1 until LEVELS) light[i] = minOf(light[i], light[0] * LIGHT_CAP[i])
            val color = FloatArray(LEVELS) { minOf(maxOf(quiet(1, it), quiet(2, it)), light[0] * COLOR_CAP[it]) }
            return Noise(light, color)
        }

        private fun blur(a: FloatArray, n: Int, step: Int): FloatArray {
            fun inside(i: Int) = if (i < 0) -i else if (i >= n) 2 * n - 2 - i else i
            val across = FloatArray(a.size)
            val out = FloatArray(a.size)
            for (y in 0 until n) for (x in 0 until n) {
                val r = y * n
                across[r + x] = a[r + x] * 0.375f + (a[r + inside(x - step)] + a[r + inside(x + step)]) * 0.25f +
                    (a[r + inside(x - 2 * step)] + a[r + inside(x + 2 * step)]) * 0.0625f
            }
            for (y in 0 until n) {
                val u1 = inside(y - step) * n
                val d1 = inside(y + step) * n
                val u2 = inside(y - 2 * step) * n
                val d2 = inside(y + 2 * step) * n
                for (x in 0 until n) {
                    out[y * n + x] = across[y * n + x] * 0.375f + (across[u1 + x] + across[d1 + x]) * 0.25f +
                        (across[u2 + x] + across[d2 + x]) * 0.0625f
                }
            }
            return out
        }

        /** Adds the mean square of the detail in each block of the patch to [into]. */
        private fun collect(fine: FloatArray, coarse: FloatArray, n: Int, step: Int, into: MutableList<Float>) {
            val block = (8 * step).coerceAtMost(n / 2)
            for (top in 0..n - block step block) for (left in 0..n - block step block) {
                var sum = 0f
                var black = 0
                for (y in top until top + block) for (x in left until left + block) {
                    val d = fine[y * n + x] - coarse[y * n + x]
                    sum += d * d
                    if (d == 0f) black++
                }
                // Pure black and burnt-out white have no noise, and would hide what the rest has.
                if (black < block * block / 2) into += sum / (block * block)
            }
            if (into.isEmpty()) into += 0f
        }
    }
}
