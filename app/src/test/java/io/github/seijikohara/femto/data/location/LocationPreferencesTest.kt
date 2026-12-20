package io.github.seijikohara.femto.data.location

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

// The `preferencesDataStore` delegate is a process-wide singleton bound to the first Application's filesDir, while
// Robolectric hands each test method a fresh Application, so the whole round trip lives in one test method (as in
// RoutePreferencesTest) and starts from a reset.
@RunWith(RobolectricTestRunner::class)
class LocationPreferencesTest {
    @Test
    fun `an empty store reads Default, an interval under the floor reads as the floor, and a reset restores Default`() =
        runTest {
            val store = LocationPreferences(ApplicationProvider.getApplicationContext())
            store.resetToDefaults()
            val empty = store.settings.first()

            store.setQuality(LocationQualitySetting.LOW_POWER)
            store.setIntervalMillis(5_000L)
            store.setMinUpdateDistanceMeters(25)
            store.setBackgroundRangingEnabled(true)
            store.setTripAutoReset(TripAutoResetSetting.OFF)
            store.setTrackRecordingEnabled(false)
            store.setTrackRetention(TrackRetentionSetting.UNLIMITED)
            store.setThermalThrottleEnabled(false)
            val changed = store.settings.first()
            // An interval under the floor (the old 250 ms default) reads as the floor.
            store.setIntervalMillis(250L)
            val floored = store.settings.first().intervalMillis
            store.resetToDefaults()

            assertEquals(LocationSettings.Default, empty)
            assertEquals(
                LocationSettings(
                    quality = LocationQualitySetting.LOW_POWER,
                    intervalMillis = 5_000L,
                    minUpdateDistanceMeters = 25,
                    backgroundRangingEnabled = true,
                    tripAutoReset = TripAutoResetSetting.OFF,
                    trackRecordingEnabled = false,
                    trackRetention = TrackRetentionSetting.UNLIMITED,
                    thermalThrottleEnabled = false,
                ),
                changed,
            )
            assertEquals(MIN_LOCATION_INTERVAL_MS, floored)
            assertEquals(LocationSettings.Default, store.settings.first())
        }
}
