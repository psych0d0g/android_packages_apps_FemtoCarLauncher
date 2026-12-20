package io.github.seijikohara.femto.data.thermal

import app.cash.turbine.test
import io.github.seijikohara.femto.data.location.LOCATION_STALE_THRESHOLD_MS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ThrottleMappingTest {
    @Test
    fun `maps every platform level to its throttle step`() {
        val expected =
            mapOf(
                ThermalLevel.NONE to ThrottleLevel.NONE,
                ThermalLevel.UNKNOWN to ThrottleLevel.NONE,
                ThermalLevel.LIGHT to ThrottleLevel.LIGHT,
                ThermalLevel.MODERATE to ThrottleLevel.MODERATE,
                ThermalLevel.SEVERE to ThrottleLevel.SEVERE,
                ThermalLevel.CRITICAL to ThrottleLevel.SEVERE,
                ThermalLevel.EMERGENCY to ThrottleLevel.SEVERE,
                ThermalLevel.SHUTDOWN to ThrottleLevel.SEVERE,
            )

        assertEquals(expected, ThermalLevel.entries.associateWith { it.toThrottleLevel() })
    }

    // The page dates every camera push as a fix: a paced gap as long as the stale threshold greys the chevron and
    // snaps the camera as if the signal were lost.
    @Test
    fun `every paced camera interval stays below the stale threshold`() {
        ThrottleLevel.entries.forEach { level ->
            assertTrue(
                level.mapCameraIntervalMs < LOCATION_STALE_THRESHOLD_MS,
                "$level paces the map every ${level.mapCameraIntervalMs} ms",
            )
        }
        assertTrue(MODERATE_MAP_CAMERA_INTERVAL_MS < LOCATION_STALE_THRESHOLD_MS)
    }

    @Test
    fun `only the map throttle steps reach the map`() {
        assertEquals(listOf(false, false, true, false), ThrottleLevel.entries.map { it.mapCameraIntervalMs > 0L })
        assertEquals(listOf(false, false, false, true), ThrottleLevel.entries.map { it.freezesMap })
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class DowngradeHoldTest {
    private val hold = 60_000L

    @Test
    fun `steps up at once`() =
        runTest {
            assertEquals(
                listOf(ThrottleLevel.LIGHT, ThrottleLevel.SEVERE),
                flowOf(ThrottleLevel.LIGHT, ThrottleLevel.SEVERE).withDowngradeHold(hold).toList(),
            )
        }

    @Test
    fun `steps down only after the lower level held for the whole window`() =
        runTest {
            val requested = MutableStateFlow(ThrottleLevel.SEVERE)
            requested.withDowngradeHold(hold).test {
                assertEquals(ThrottleLevel.SEVERE, awaitItem())
                requested.value = ThrottleLevel.LIGHT

                advanceTimeBy(hold - 1)
                expectNoEvents()
                advanceTimeBy(1)
                assertEquals(ThrottleLevel.LIGHT, awaitItem())
            }
        }

    @Test
    fun `a request that comes back up cancels the pending step down`() =
        runTest {
            val requested = MutableStateFlow(ThrottleLevel.MODERATE)
            requested.withDowngradeHold(hold).test {
                assertEquals(ThrottleLevel.MODERATE, awaitItem())
                requested.value = ThrottleLevel.NONE
                advanceTimeBy(hold - 1)
                requested.value = ThrottleLevel.MODERATE

                advanceTimeBy(hold * 2)
                expectNoEvents()
            }
        }

    @Test
    fun `a further change restarts the wait`() =
        runTest {
            val requested = MutableStateFlow(ThrottleLevel.SEVERE)
            requested.withDowngradeHold(hold).test {
                assertEquals(ThrottleLevel.SEVERE, awaitItem())
                requested.value = ThrottleLevel.MODERATE
                advanceTimeBy(hold - 1)
                requested.value = ThrottleLevel.LIGHT

                advanceTimeBy(hold - 1)
                expectNoEvents()
                advanceTimeBy(1)
                assertEquals(ThrottleLevel.LIGHT, awaitItem())
            }
        }
}

// ThermalThrottle logs every change through android.util.Log, which needs Robolectric.
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ThermalThrottleTest {
    @Test
    fun `applies the throttle and drops to none at once when switched off`() =
        runTest {
            val status = MutableStateFlow(ThermalLevel.MODERATE)
            val enabled = MutableStateFlow(true)
            val throttle = ThermalThrottle(status, enabled, backgroundScope)

            throttle.level.test {
                assertEquals(ThrottleLevel.MODERATE, awaitItem())
                enabled.value = false
                assertEquals(ThrottleLevel.NONE, awaitItem())
                enabled.value = true
                assertEquals(ThrottleLevel.MODERATE, awaitItem())
            }
        }

    @Test
    fun `holds a step down for the hysteresis window`() =
        runTest {
            val status = MutableStateFlow(ThermalLevel.SEVERE)
            val throttle = ThermalThrottle(status, MutableStateFlow(true), backgroundScope, holdMs = 1_000L)

            throttle.level.test {
                assertEquals(ThrottleLevel.SEVERE, awaitItem())
                status.value = ThermalLevel.NONE
                advanceTimeBy(999)
                expectNoEvents()
                advanceTimeBy(1)
                assertEquals(ThrottleLevel.NONE, awaitItem())
            }
        }
}
