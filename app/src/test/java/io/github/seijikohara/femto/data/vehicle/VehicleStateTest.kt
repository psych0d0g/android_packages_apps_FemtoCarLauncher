// AVIN Avant 4 fork: reading the vehicle app's provider values.
package io.github.seijikohara.femto.data.vehicle

import android.content.ContentResolver
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import io.github.seijikohara.femto.testfixtures.FakeVehicleProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class VehicleStateTest {
    private val resolver: ContentResolver =
        ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver

    private fun provide(
        vararg ints: Pair<String, Int>,
        modem: String? = null,
    ) = FakeVehicleProvider.install(ints.toMap(), modem)

    private fun putWarn(value: Int) = Settings.System.putString(resolver, VehicleKeys.SUPPLY_WARN, value.toString())

    @Test
    fun returns_null_without_vehicle_app() = assertNull(resolver.readVehicleState())

    @Test
    fun returns_null_when_provider_has_no_vehicle_values() {
        provide()
        assertNull(resolver.readVehicleState())
    }

    @Test
    fun values_and_flags_read_from_provider() {
        provide(
            VehicleKeys.SUPPLY to 12_400,
            VehicleKeys.OUTSIDE to -2_500,
            VehicleKeys.LIGHTS to 1,
            VehicleKeys.REVERSE to 0,
        )
        val state = resolver.readVehicleState()!!
        assertEquals(12_400, state.supplyMv)
        assertEquals(-2_500, state.outsideMilliC)
        assertEquals(true, state.lights)
        assertEquals(false, state.reverse)
        assertNull(state.modem)
    }

    @Test
    fun missing_values_stay_null() {
        provide(VehicleKeys.OUTSIDE to 7_500)
        val state = resolver.readVehicleState()!!
        assertNull(state.supplyMv)
        assertNull(state.lights)
        assertNull(state.reverse)
    }

    @Test
    fun modem_string_parsed() {
        provide(VehicleKeys.SUPPLY to 12_400, modem = "LTE|Telekom|4|R")
        assertEquals(ModemState("LTE", "Telekom", 4, true), resolver.readVehicleState()!!.modem)
    }

    @Test
    fun empty_modem_string_is_no_modem() {
        provide(VehicleKeys.SUPPLY to 12_400, modem = "")
        assertNull(resolver.readVehicleState()!!.modem)
    }

    @Test
    fun doors_and_threshold_absent_on_older_vehicle_app() {
        provide(VehicleKeys.SUPPLY to 12_400)
        val state = resolver.readVehicleState()!!
        assertNull(state.doors)
        assertEquals(DEFAULT_SUPPLY_WARN_MV, state.supplyWarnMv)
    }

    @Test
    fun doors_mask_read_from_provider() {
        provide(VehicleKeys.SUPPLY to 12_400, VehicleKeys.DOORS to (Doors.DRIVER or Doors.TAILGATE))
        assertEquals(Doors.DRIVER or Doors.TAILGATE, resolver.readVehicleState()!!.doors)
    }

    @Test
    fun doors_null_when_box_reports_none() {
        provide(VehicleKeys.SUPPLY to 12_400, VehicleKeys.DOORS to Int.MIN_VALUE)
        assertNull(resolver.readVehicleState()!!.doors)
    }

    @Test
    fun doors_parse_rejects_negative_and_masks_unknown_bits() {
        assertNull(Doors.parse(-1))
        assertNull(Doors.parse(null))
        assertEquals(Doors.PASSENGER, Doors.parse(Doors.PASSENGER or 0x40))
    }

    @Test
    fun warn_threshold_read_from_settings() {
        provide(VehicleKeys.SUPPLY to 12_100)
        putWarn(12_200)
        val state = resolver.readVehicleState()!!
        assertEquals(12_200, state.supplyWarnMv)
        assertTrue(state.supplyLow)
    }

    @Test
    fun supply_low_uses_default_threshold() {
        assertFalse(VehicleState(supplyMv = 11_800, outsideMilliC = null, lights = null, reverse = null).supplyLow)
        assertTrue(VehicleState(supplyMv = 11_799, outsideMilliC = null, lights = null, reverse = null).supplyLow)
        assertEquals(DEFAULT_SUPPLY_WARN_MV, parseSupplyWarnMv(0))
    }
}
