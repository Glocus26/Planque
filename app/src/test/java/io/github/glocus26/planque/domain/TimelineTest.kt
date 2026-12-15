package io.github.glocus26.planque.domain

import io.github.glocus26.planque.domain.Timeline.Phase
import org.junit.Assert.assertEquals
import org.junit.Test

class TimelineTest {

    private val minute = 60_000L
    private val timeline = Timeline(startedAt = 0, GameSettings(GameMode.CLASSIC, 45, 5, 5))

    @Test
    fun `head start, hunt with reveals, then end`() {
        assertEquals(Phase.HeadStart(5 * minute), timeline.phaseAt(5 * minute - 1))
        assertEquals(Phase.Hunt(50 * minute, 0, 10 * minute), timeline.phaseAt(5 * minute))
        assertEquals(Phase.Hunt(50 * minute, 1, 15 * minute), timeline.phaseAt(10 * minute))
        assertEquals(Phase.Hunt(50 * minute, 8, null), timeline.phaseAt(50 * minute - 1))
        assertEquals(Phase.Over, timeline.phaseAt(50 * minute))
    }

    @Test
    fun `no reveal at or after the end`() {
        for (duration in 15..120) for (interval in 1..20) {
            val timeline = Timeline(0, GameSettings(GameMode.CLASSIC, duration, 5, interval))
            assert(timeline.revealAt(timeline.revealCount) < timeline.endAt)
            assert(timeline.revealAt(timeline.revealCount + 1) >= timeline.endAt)
        }
    }

    @Test
    fun `the clock trusts the least delayed answer`() {
        var elapsed = 100L
        val clock = ServerClock(elapsed = { elapsed }, fallback = { 7 })
        assertEquals(7, clock.now())
        clock.observe(5_100)
        clock.observe(4_300) // reçue avec 800 ms de retard
        elapsed = 200
        assertEquals(5_200, clock.now())
    }
}
