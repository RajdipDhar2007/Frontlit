package com.rajdipdhar.frontlit.face

import kotlin.math.abs
import kotlin.math.hypot

/**
 * One tracked face.
 *
 * @param points x and y of every landmark, 0..1 across the picture with y up.
 * @param view maps the centimetres of [FaceMesh] to clip space, so props can be placed in 3D.
 * @param light how bright the face is, 0..1, so that props can match it.
 */
class Face(val points: FloatArray, val view: FloatArray, val light: Float) {
    fun x(i: Int) = points[i * 2]
    fun y(i: Int) = points[i * 2 + 1]

    fun distance(a: Int, b: Int, aspect: Float) = hypot((x(a) - x(b)) * aspect, y(a) - y(b))

    /** How far apart the lips are, as a share of the height of the face. */
    fun mouthOpen(aspect: Float): Float = distance(13, 14, aspect) / distance(10, 152, aspect).coerceAtLeast(1e-4f)

    /** This face [amount] of the way to [next]; beyond 1 continues the movement. */
    fun towards(next: Face, amount: Float): Face = Face(
        FloatArray(points.size) { points[it] + (next.points[it] - points[it]) * amount },
        FloatArray(16) { view[it] + (next.view[it] - view[it]) * amount },
        light + (next.light - light) * amount.coerceIn(0f, 1f),
    )

    /** Steadies [measured] against this earlier face: still parts are smoothed, moving ones are not held back. */
    fun steady(measured: Face): Face {
        val size = (abs(measured.y(10) - measured.y(152)) + abs(measured.x(10) - measured.x(152))).coerceAtLeast(1e-3f)
        var movement = 0f
        val steadied = FloatArray(points.size) { i ->
            val change = measured.points[i] - points[i]
            movement += abs(change)
            points[i] + change * trust(abs(change) / size)
        }
        val overall = trust(movement / points.size / size * 1.5f)
        return Face(
            steadied,
            FloatArray(16) { view[it] + (measured.view[it] - view[it]) * overall },
            light + (measured.light - light) * 0.15f,
        )
    }

    private fun trust(speed: Float) = 0.34f + 0.66f * (speed / 0.018f).coerceAtMost(1f)

    companion object {
        const val POINTS = 478
        const val NOSE = 1
    }
}

/** The faces found in the picture taken at [timeNs]. */
class FaceSighting(val timeNs: Long, val faces: List<Face>)

/** Matches faces between pictures, steadies them, and works out where they are in between. */
class FaceTrack {
    private var earlier: FaceSighting? = null
    private var latest: FaceSighting? = null
    private var lastSeenNs = 0L

    @Synchronized fun add(sighting: FaceSighting) {
        val before = latest?.takeIf { sighting.timeNs - it.timeNs in 1..MEMORY_NS }
        if (sighting.faces.isEmpty()) {
            // A single missed picture is not worth making the filter blink for.
            if (before != null && sighting.timeNs - lastSeenNs < GRACE_NS) return
            clear()
            return
        }
        lastSeenNs = sighting.timeNs
        val left = before?.faces.orEmpty().toMutableList()
        val matched = sighting.faces.map { face ->
            val same = left.minByOrNull { hypot(it.x(Face.NOSE) - face.x(Face.NOSE), it.y(Face.NOSE) - face.y(Face.NOSE)) }
                ?.takeIf { hypot(it.x(Face.NOSE) - face.x(Face.NOSE), it.y(Face.NOSE) - face.y(Face.NOSE)) < SAME_FACE }
            if (same == null) face to null else {
                left.remove(same)
                same.steady(face) to same
            }
        }
        earlier = before?.let { b -> FaceSighting(b.timeNs, matched.map { (now, then) -> then ?: now }) }
        latest = FaceSighting(sighting.timeNs, matched.map { it.first })
    }

    @Synchronized fun at(timeNs: Long): List<Face> {
        val b = latest ?: return emptyList()
        if (timeNs - b.timeNs !in -MEMORY_NS..MEMORY_NS) return emptyList()
        val a = earlier ?: return b.faces
        val amount = (timeNs - a.timeNs).toFloat() / (b.timeNs - a.timeNs)
        if (abs(amount - 1f) < 0.02f) return b.faces
        return a.faces.zip(b.faces) { from, to -> from.towards(to, amount.coerceIn(0f, 1.8f)) }
    }

    @Synchronized fun clear() {
        earlier = null
        latest = null
    }

    private companion object {
        const val MEMORY_NS = 500_000_000L
        const val GRACE_NS = 220_000_000L
        const val SAME_FACE = 0.22f
    }
}
