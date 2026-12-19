package io.github.seijikohara.femto.data.location

import org.junit.Test
import kotlin.test.assertEquals

class LocationSettingsThrottleTest {
    private val base = LocationSettings.Default

    @Test
    fun `leaves the settings alone when not throttled`() {
        assertEquals(base, base.throttledBy(throttled = false))
    }

    @Test
    fun `raises the interval and caps the quality when throttled`() {
        val throttled = base.throttledBy(throttled = true)

        assertEquals(THERMAL_MIN_LOCATION_INTERVAL_MS, throttled.intervalMillis)
        assertEquals(LocationQualitySetting.BALANCED, throttled.quality)
    }

    @Test
    fun `keeps a slower interval and a weaker quality the user chose`() {
        val chosen = base.copy(intervalMillis = 8_000L, quality = LocationQualitySetting.LOW_POWER)

        val throttled = chosen.throttledBy(throttled = true)

        assertEquals(8_000L, throttled.intervalMillis)
        assertEquals(LocationQualitySetting.LOW_POWER, throttled.quality)
    }
}
