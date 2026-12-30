package com.rajdipdhar.frontlit.capture

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/** Where a running [ShotPlan] is. Times are on the clock given to [ShotRunner]. */
sealed interface RunState {
    data object Idle : RunState

    /** Counting down to photo [next] (1-based) of [total]. */
    data class Waiting(val next: Int, val total: Int, val startedAt: Long, val firesAt: Long) : RunState

    data class Shooting(val next: Int, val total: Int) : RunState
}

/**
 * Runs a [ShotPlan] on a steady beat.
 *
 * Shots are scheduled from when the previous one was due, not from when it finished, so slow
 * captures do not stretch the series. If a capture overruns the whole gap the next one fires
 * straight away and the beat restarts from there, so shots never bunch up to catch up.
 */
class ShotRunner(
    private val now: () -> Long,
    private val onState: (RunState) -> Unit,
    /** Called at each whole second left in a countdown, for the audible tick. */
    private val onSecond: (secondsLeft: Int, isFirstPhoto: Boolean) -> Unit,
    /** Called [LEAD_MS] before each photo, or at once when there is less time than that. */
    private val onLead: () -> Unit,
    /** Takes one photo; returns false if it failed. */
    private val shoot: suspend (index: Int) -> Boolean,
) {
    /** Returns how many photos were taken. Cancel the coroutine to stop early. */
    suspend fun run(plan: ShotPlan): Int {
        var taken = 0
        try {
            var due = now() + plan.delaySeconds * 1000L
            var waitingSince = now()
            for (index in 1..plan.count) {
                if (due > now()) {
                    onState(RunState.Waiting(index, plan.count, waitingSince, due))
                    countDown(due, index == 1)
                } else {
                    onLead()
                }
                // With back-to-back photos nothing above waits, so a stop has to be looked for.
                currentCoroutineContext().ensureActive()
                onState(RunState.Shooting(index, plan.count))
                val firedAt = now()
                if (shoot(index)) taken++
                waitingSince = now()
                due = maxOf(maxOf(due, firedAt) + plan.gapSeconds * 1000L, now())
            }
        } finally {
            onState(RunState.Idle)
        }
        return taken
    }

    private suspend fun countDown(due: Long, isFirst: Boolean) {
        var second = ((due - now() + 999) / 1000).toInt()
        var led = false
        while (true) {
            val left = due - now()
            if (left <= 0) break
            if (!led && left <= LEAD_MS) {
                led = true
                onLead()
            }
            if (left <= second * 1000L && second > 0) {
                onSecond(second, isFirst)
                second--
            }
            val nextTick = left - second * 1000L
            val nextLead = if (led) Long.MAX_VALUE else left - LEAD_MS
            delay(minOf(nextTick, nextLead, left).coerceAtLeast(1))
        }
        if (!led) onLead()
    }

    companion object {
        const val LEAD_MS = 900L
    }
}
