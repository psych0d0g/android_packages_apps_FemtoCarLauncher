// AVIN Avant 4 fork: reading the head unit vehicle app's values for the dock.
package io.github.seijikohara.femto.data.vehicle

import android.content.ContentResolver
import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import io.github.seijikohara.femto.testfixtures.FakeVehicleProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class VehicleStateTest {
    private val resolver: ContentResolver = ApplicationProvider.getApplicationContext<Context>().contentResolver

    @Test
    fun `reads nothing without the vehicle app`() = assertNull(resolver.readVehicleState())

    @Test
    fun `reads nothing when the provider has no dock values`() {
        FakeVehicleProvider.install()
        assertNull(resolver.readVehicleState())
    }

    @Test
    fun `reads the supply voltage with the default threshold and no stick`() {
        FakeVehicleProvider.install(supplyMv = 12_400)
        assertEquals(
            VehicleState(supplyMv = 12_400, supplyWarnMv = DEFAULT_SUPPLY_WARN_MV, modem = null),
            resolver.readVehicleState(),
        )
    }

    @Test
    fun `parses the stick's type, operator, level and roaming flag`() {
        FakeVehicleProvider.install(supplyMv = 12_400, modem = "LTE|Telekom|4|R")
        assertEquals(ModemState("LTE", "Telekom", 4, roaming = true), resolver.readVehicleState()?.modem)
    }

    @Test
    fun `an empty stick string is no stick`() {
        FakeVehicleProvider.install(supplyMv = 12_400, modem = "")
        assertNull(resolver.readVehicleState()?.modem)
    }

    @Test
    fun `a stick alone is a vehicle reading without a supply voltage`() {
        FakeVehicleProvider.install(modem = "3G|Op|9")
        val state = resolver.readVehicleState()
        assertNull(state?.supplyMv)
        // A level past the vehicle app's scale is clamped to it.
        assertEquals(MODEM_MAX_LEVEL, state?.modem?.level)
    }

    @Test
    fun `reads the warning threshold from the vehicle app's setting`() {
        FakeVehicleProvider.install(supplyMv = 12_100)
        Settings.System.putString(resolver, VehicleKeys.SUPPLY_WARN, "12200")
        val state = resolver.readVehicleState()
        assertEquals(12_200, state?.supplyWarnMv)
        assertEquals(true, state?.supplyLow)
    }

    @Test
    fun `warns only below the threshold`() {
        assertFalse(VehicleState(supplyMv = 11_800, supplyWarnMv = DEFAULT_SUPPLY_WARN_MV, modem = null).supplyLow)
        assertTrue(VehicleState(supplyMv = 11_799, supplyWarnMv = DEFAULT_SUPPLY_WARN_MV, modem = null).supplyLow)
        assertFalse(VehicleState(supplyMv = null, supplyWarnMv = DEFAULT_SUPPLY_WARN_MV, modem = null).supplyLow)
    }

    @Test
    fun `an implausible threshold falls back to the default`() {
        assertEquals(DEFAULT_SUPPLY_WARN_MV, parseSupplyWarnMv(0))
        assertEquals(DEFAULT_SUPPLY_WARN_MV, parseSupplyWarnMv(null))
    }

    @Test
    fun `a stick string with too few parts is no stick`() = assertNull(parseModem("LTE|Telekom"))
}
