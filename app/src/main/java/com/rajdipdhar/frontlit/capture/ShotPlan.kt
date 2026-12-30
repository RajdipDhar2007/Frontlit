package com.rajdipdhar.frontlit.capture

/**
 * What one press of the shutter does: wait [delaySeconds], then take [count] photos, one every
 * [gapSeconds]. The gap runs from one shutter moment to the next.
 */
data class ShotPlan(val count: Int = 1, val gapSeconds: Int = 3, val delaySeconds: Int = 3) {
    val isSeries: Boolean get() = count > 1

    /** Time from pressing the shutter to the last photo. */
    val totalSeconds: Int get() = delaySeconds + (count - 1) * gapSeconds

    fun sanitized() = ShotPlan(
        count = count.coerceIn(COUNTS.first(), COUNTS.last()),
        gapSeconds = gapSeconds.coerceIn(GAPS.first(), GAPS.last()),
        delaySeconds = delaySeconds.coerceIn(DELAYS.first(), DELAYS.last()),
    )

    companion object {
        val COUNTS: List<Int> = (1..100).toList()
        val GAPS: List<Int> = (1..60).toList() + (75..300 step 15)
        val DELAYS: List<Int> = (0..30).toList() + (35..60 step 5)
    }
}
