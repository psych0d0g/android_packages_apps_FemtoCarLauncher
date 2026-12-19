package io.github.seijikohara.femto.ui.home.components

import org.junit.Test
import kotlin.test.assertEquals

class MapPacingTest {
    @Test
    fun `the first push never waits`() {
        assertEquals(0L, pacingDelayMs(lastPushElapsedMs = null, nowElapsedMs = 5_000L, minIntervalMs = 10_000L))
    }

    @Test
    fun `an unpaced map never waits`() {
        assertEquals(0L, pacingDelayMs(lastPushElapsedMs = 4_999L, nowElapsedMs = 5_000L, minIntervalMs = 0L))
    }

    @Test
    fun `waits out the rest of the interval since the last push`() {
        assertEquals(7_000L, pacingDelayMs(lastPushElapsedMs = 2_000L, nowElapsedMs = 5_000L, minIntervalMs = 10_000L))
    }

    @Test
    fun `does not wait once the interval has passed`() {
        assertEquals(0L, pacingDelayMs(lastPushElapsedMs = 2_000L, nowElapsedMs = 12_000L, minIntervalMs = 10_000L))
    }
}
