package com.rajdipdhar.frontlit

import com.rajdipdhar.frontlit.film.FilmLook
import com.rajdipdhar.frontlit.film.FilmLooks
import com.rajdipdhar.frontlit.film.LutBaker
import kotlin.math.abs
import kotlin.math.atan2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LooksTest {
    private fun develop(look: FilmLook, r: Float, g: Float, b: Float) = floatArrayOf(r, g, b).also { LutBaker.develop(look, it) }
    private fun luma(c: FloatArray) = 0.2126f * c[0] + 0.7152f * c[1] + 0.0722f * c[2]

    @Test fun `ids are unique and unknown ids fall back to original`() {
        assertEquals(FilmLooks.all.size, FilmLooks.all.map { it.id }.toSet().size)
        assertEquals(FilmLooks.original, FilmLooks.byId("gone"))
        assertEquals(FilmLooks.original, FilmLooks.byId(null))
    }

    @Test fun `original table changes nothing`() {
        val n = 9
        val table = LutBaker.bake(FilmLooks.original, n)
        var i = 0
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            assertEquals(r / 8f, table[i++], 1e-6f)
            assertEquals(g / 8f, table[i++], 1e-6f)
            assertEquals(b / 8f, table[i++], 1e-6f)
        }
    }

    @Test fun `a look with no settings leaves colours alone`() {
        val neutral = FilmLook("neutral", 0)
        for (c in listOf(floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 1f, 1f), floatArrayOf(0.8f, 0.6f, 0.5f), floatArrayOf(0.1f, 0.4f, 0.9f), floatArrayOf(1f, 0f, 0f))) {
            val out = develop(neutral, c[0], c[1], c[2])
            for (i in 0..2) assertEquals("${c.toList()}", c[i], out[i], 0.006f)
        }
    }

    @Test fun `every value is a real colour`() {
        for (look in FilmLooks.all) assertTrue(look.id, LutBaker.bake(look, 17).all { it in 0f..1f })
    }

    @Test fun `greys never get darker as light increases`() {
        for (look in FilmLooks.all) {
            var last = -1f
            for (i in 0..200) {
                val l = luma(develop(look, i / 200f, i / 200f, i / 200f))
                assertTrue("${look.id} at $i: $last then $l", l >= last - 0.0015f)
                last = l
            }
        }
    }

    @Test fun `grey ramps have no sudden steps`() {
        for (look in FilmLooks.all) {
            var last = develop(look, 0f, 0f, 0f)
            for (i in 1..255) {
                val now = develop(look, i / 255f, i / 255f, i / 255f)
                for (c in 0..2) assertTrue("${look.id} jumps at $i", abs(now[c] - last[c]) < 0.028f)
                last = now
            }
        }
    }

    @Test fun `black and white looks have no stray colour`() {
        for (id in listOf("silver", "noir")) {
            val look = FilmLooks.byId(id)
            for (c in listOf(floatArrayOf(0.9f, 0.2f, 0.1f), floatArrayOf(0.1f, 0.7f, 0.3f), floatArrayOf(0.2f, 0.3f, 0.9f))) {
                val out = develop(look, c[0], c[1], c[2])
                assertTrue("$id ${out.toList()}", out.max() - out.min() < 0.01f)
            }
        }
    }

    @Test fun `skin stays skin in every colour look`() {
        val skins = listOf(floatArrayOf(0.96f, 0.82f, 0.73f), floatArrayOf(0.82f, 0.62f, 0.49f), floatArrayOf(0.60f, 0.42f, 0.31f), floatArrayOf(0.34f, 0.22f, 0.16f))
        for (look in FilmLooks.all.filter { it.mono == null }) for (skin in skins) {
            val out = develop(look, skin[0], skin[1], skin[2])
            assertTrue("${look.id} ${out.toList()}", out[0] > out[1] && out[1] > out[2])
            val hue = Math.toDegrees(atan2(1.7320508 * (out[1] - out[2]), (2 * out[0] - out[1] - out[2]).toDouble()))
            assertTrue("${look.id} turns skin to hue $hue", hue in 6.0..46.0)
        }
    }

    @Test fun `looks are visibly different from each other`() {
        val tables = FilmLooks.all.associate { it.id to LutBaker.bake(it, 9) }
        for ((a, ta) in tables) for ((b, tb) in tables) if (a < b) {
            val mean = ta.indices.sumOf { abs(ta[it] - tb[it]).toDouble() } / ta.size
            assertTrue("$a and $b differ by only $mean", mean > 0.018)
        }
    }
}
