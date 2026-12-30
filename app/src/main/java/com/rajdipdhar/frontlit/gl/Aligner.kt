package com.rajdipdhar.frontlit.gl

import kotlin.math.abs

/** A small grey picture, 0..255. */
class Grey(val width: Int, val height: Int, val values: FloatArray) {
    fun mean(): Float = values.average().toFloat()

    fun times(gain: Float) = Grey(width, height, FloatArray(values.size) { values[it] * gain })

    fun half(): Grey {
        val w = width / 2
        val h = height / 2
        return Grey(w, h, FloatArray(w * h) {
            val i = (it / w) * 2 * width + (it % w) * 2
            (values[i] + values[i + 1] + values[i + width] + values[i + width + 1]) * 0.25f
        })
    }

    /** Total difference between neighbours in the middle of the picture; larger is sharper. */
    fun sharpness(): Float {
        var sum = 0f
        for (y in height / 5 until height * 4 / 5) for (x in width / 5 until width * 4 / 5) {
            val i = y * width + x
            val across = values[i + 1] - values[i - 1]
            val down = values[i + width] - values[i - width]
            sum += across * across + down * down
        }
        return sum
    }
}

/** How far each part of one picture has moved in another, in pixels of the pictures compared. */
class Shifts(val columns: Int, val rows: Int, val x: FloatArray, val y: FloatArray)

/**
 * Lines up two handheld photos. Hands drift and faces move on their own, so instead of one shift for
 * the whole photo it finds one for every small block, from a rough guess on a tiny copy of the photo
 * down to a fraction of a pixel.
 */
object Aligner {
    const val BLOCK = 16
    private const val SMALLEST = 48

    fun align(base: Grey, other: Grey): Shifts {
        val bases = arrayListOf(base)
        val others = arrayListOf(other)
        while (minOf(bases.last().width, bases.last().height) / 2 >= SMALLEST) {
            bases += bases.last().half()
            others += others.last().half()
        }
        var found = overall(bases.last(), others.last())
        for (level in bases.indices.reversed()) found = refine(bases[level], others[level], found, isTop = level == bases.lastIndex)
        return subpixel(base, other, found)
    }

    /** One shift for the smallest copies as a whole. */
    private fun overall(a: Grey, b: Grey): Shifts {
        var best = Float.MAX_VALUE
        var bx = 0
        var by = 0
        for (dy in -6..6) for (dx in -6..6) {
            var sum = 0f
            for (y in 8 until a.height - 8) for (x in 8 until a.width - 8) {
                sum += abs(a.values[y * a.width + x] - b.values[(y + dy) * b.width + x + dx])
            }
            if (sum < best) {
                best = sum
                bx = dx
                by = dy
            }
        }
        return Shifts(1, 1, floatArrayOf(bx.toFloat()), floatArrayOf(by.toFloat()))
    }

    private fun refine(a: Grey, b: Grey, rough: Shifts, isTop: Boolean): Shifts {
        val columns = (a.width + BLOCK - 1) / BLOCK
        val rows = (a.height + BLOCK - 1) / BLOCK
        val out = Shifts(columns, rows, FloatArray(columns * rows), FloatArray(columns * rows))
        val grow = if (isTop) 1f else 2f
        for (row in 0 until rows) for (column in 0 until columns) {
            val pc = if (rough.columns == 1) 0 else (column / 2).coerceAtMost(rough.columns - 1)
            val pr = if (rough.rows == 1) 0 else (row / 2).coerceAtMost(rough.rows - 1)
            val left = blockStart(column, a.width)
            val top = blockStart(row, a.height)
            var best = Float.MAX_VALUE
            var bx = 0
            var by = 0
            val homeX = (rough.x[pr * rough.columns + pc] * grow).toInt()
            val homeY = (rough.y[pr * rough.columns + pc] * grow).toInt()
            fun consider(dx: Int, dy: Int) {
                // Blocks with nothing in them fit anywhere, so staying with the surroundings has to win.
                val cost = difference(a, b, left, top, dx, dy, best) + (abs(dx - homeX) + abs(dy - homeY)) * BLOCK * BLOCK * 0.12f
                if (cost < best) {
                    best = cost
                    bx = dx
                    by = dy
                }
            }
            consider(homeX, homeY)
            // Neighbours may belong to something that moved differently, such as a hand in front of a wall.
            for ((nc, nr) in arrayOf(pc - 1 to pr, pc + 1 to pr, pc to pr - 1, pc to pr + 1)) {
                if (nc !in 0 until rough.columns || nr !in 0 until rough.rows) continue
                val i = nr * rough.columns + nc
                consider((rough.x[i] * grow).toInt(), (rough.y[i] * grow).toInt())
            }
            val cx = bx
            val cy = by
            for (dy in -1..1) for (dx in -1..1) if (dx != 0 || dy != 0) consider(cx + dx, cy + dy)
            out.x[row * columns + column] = bx.toFloat()
            out.y[row * columns + column] = by.toFloat()
        }
        return out
    }

    private fun blockStart(index: Int, size: Int) = (index * BLOCK).coerceAtMost(size - BLOCK)

    private fun difference(a: Grey, b: Grey, left: Int, top: Int, dx: Int, dy: Int, limit: Float): Float {
        var sum = 0f
        for (y in top until top + BLOCK) {
            val from = (y + dy).coerceIn(0, b.height - 1) * b.width
            for (x in left until left + BLOCK) {
                sum += abs(a.values[y * a.width + x] - b.values[from + (x + dx).coerceIn(0, b.width - 1)])
            }
            if (sum > limit) return sum
        }
        return sum
    }

    /** Fits a curve through the best match and its neighbours to find where between pixels the true one lies. */
    private fun subpixel(a: Grey, b: Grey, whole: Shifts): Shifts {
        val x = FloatArray(whole.x.size)
        val y = FloatArray(whole.y.size)
        fun bend(before: Float, at: Float, after: Float): Float {
            val curve = before - 2 * at + after
            return if (curve <= 1e-3f) 0f else ((before - after) / (2 * curve)).coerceIn(-0.5f, 0.5f)
        }
        for (row in 0 until whole.rows) for (column in 0 until whole.columns) {
            val i = row * whole.columns + column
            val left = blockStart(column, a.width)
            val top = blockStart(row, a.height)
            val dx = whole.x[i].toInt()
            val dy = whole.y[i].toInt()
            fun at(ox: Int, oy: Int) = difference(a, b, left, top, dx + ox, dy + oy, Float.MAX_VALUE)
            val here = at(0, 0)
            x[i] = dx + bend(at(-1, 0), here, at(1, 0))
            y[i] = dy + bend(at(0, -1), here, at(0, 1))
        }
        return Shifts(whole.columns, whole.rows, x, y)
    }
}
