package com.rajdipdhar.frontlit

import com.rajdipdhar.frontlit.capture.RunState
import com.rajdipdhar.frontlit.capture.ShotPlan
import com.rajdipdhar.frontlit.capture.ShotRunner
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ShotRunnerTest {
    private class Log {
        val shots = ArrayList<Long>()
        val ticks = ArrayList<Pair<Long, Int>>()
        val leads = ArrayList<Long>()
        val states = ArrayList<RunState>()
    }

    private fun TestScope.runner(log: Log, takes: (Int) -> Long = { 0 }, succeeds: (Int) -> Boolean = { true }) = ShotRunner(
        now = { currentTime },
        onState = { log.states += it },
        onSecond = { left, _ -> log.ticks += currentTime to left },
        onLead = { log.leads += currentTime },
        shoot = { index ->
            log.shots += currentTime
            delay(takes(index))
            succeeds(index)
        },
    )

    @Test fun `takes the asked number of photos on the beat`() = runTest {
        val log = Log()
        assertEquals(5, runner(log).run(ShotPlan(5, gapSeconds = 3, delaySeconds = 10)))
        assertEquals(listOf(10_000L, 13_000L, 16_000L, 19_000L, 22_000L), log.shots)
        assertEquals(RunState.Idle, log.states.last())
    }

    @Test fun `slow captures do not stretch the beat`() = runTest {
        val log = Log()
        runner(log, takes = { 700 }).run(ShotPlan(4, 2, 1))
        assertEquals(listOf(1_000L, 3_000L, 5_000L, 7_000L), log.shots)
    }

    @Test fun `a capture longer than the gap restarts the beat instead of bunching up`() = runTest {
        val log = Log()
        runner(log, takes = { if (it == 1) 2_500 else 100 }).run(ShotPlan(4, 1, 0))
        assertEquals(listOf(0L, 2_500L, 3_500L, 4_500L), log.shots)
    }

    @Test fun `no delay fires at once`() = runTest {
        val log = Log()
        assertEquals(1, runner(log).run(ShotPlan(1, 3, 0)))
        assertEquals(listOf(0L), log.shots)
        assertTrue(log.ticks.isEmpty())
        assertEquals(listOf(0L), log.leads)
    }

    @Test fun `ticks once for every second left`() = runTest {
        val log = Log()
        runner(log).run(ShotPlan(1, 3, 3))
        assertEquals(listOf(0L to 3, 1_000L to 2, 2_000L to 1), log.ticks)
    }

    @Test fun `light comes on once shortly before each photo`() = runTest {
        val log = Log()
        runner(log).run(ShotPlan(3, 5, 5))
        assertEquals(log.shots.map { it - ShotRunner.LEAD_MS }, log.leads)
    }

    @Test fun `failed photos are not counted and do not end the series`() = runTest {
        val log = Log()
        assertEquals(3, runner(log, succeeds = { it != 2 }).run(ShotPlan(4, 1, 0)))
        assertEquals(4, log.shots.size)
    }

    @Test fun `stopping ends the series and resets the state`() = runTest {
        val log = Log()
        val job = launch { runner(log).run(ShotPlan(10, 2, 0)) }
        advanceTimeBy(5_000)
        job.cancel()
        testScheduler.advanceUntilIdle()
        assertEquals(3, log.shots.size)
        assertEquals(RunState.Idle, log.states.last())
    }

    @Test fun `stopping works even when photos leave no pause between them`() = runTest {
        val log = Log()
        val job = launch {
            ShotRunner(
                now = { currentTime }, onState = { log.states += it }, onSecond = { _, _ -> }, onLead = {},
                shoot = { withContext(NonCancellable) { log.shots += currentTime; delay(1_500); true } },
            ).run(ShotPlan(50, 1, 0))
        }
        advanceTimeBy(4_000)
        job.cancel()
        testScheduler.advanceUntilIdle()
        assertEquals("the photo in progress is finished, then no more", 3, log.shots.size)
        assertEquals(RunState.Idle, log.states.last())
    }

    @Test fun `the longest plan completes`() = runTest {
        val log = Log()
        val plan = ShotPlan(ShotPlan.COUNTS.last(), ShotPlan.GAPS.last(), ShotPlan.DELAYS.last())
        assertEquals(100, runner(log, takes = { 900 }).run(plan))
        assertEquals(plan.totalSeconds * 1000L, log.shots.last())
    }

    @Test fun `out of range plans are pulled back in`() {
        assertEquals(ShotPlan(1, 1, 0), ShotPlan(0, 0, -4).sanitized())
        assertEquals(ShotPlan(100, 300, 60), ShotPlan(9999, 9999, 9999).sanitized())
    }
}
