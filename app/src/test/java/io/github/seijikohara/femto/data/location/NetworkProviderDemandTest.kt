package io.github.seijikohara.femto.data.location

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NetworkProviderDemandTest {
    @Test
    fun `wants the network provider until the first gps fix`() {
        assertTrue(NetworkProviderDemand().networkWanted)
    }

    @Test
    fun `releases the network provider after the first gps fix`() {
        assertFalse(NetworkProviderDemand().onGpsFix().networkWanted)
    }

    @Test
    fun `wants the network provider again after gps silence`() {
        assertTrue(NetworkProviderDemand().onGpsFix().onGpsSilence().networkWanted)
    }

    @Test
    fun `releases the network provider again at the next gps fix`() {
        assertFalse(
            NetworkProviderDemand()
                .onGpsFix()
                .onGpsSilence()
                .onGpsFix()
                .networkWanted,
        )
    }

    @Test
    fun `keeps the network provider for good when gps cannot be registered`() {
        val demand = NetworkProviderDemand(gpsRegistered = false)

        assertTrue(demand.networkWanted)
        assertTrue(demand.onGpsFix().networkWanted)
    }

    @Test
    fun `a fresh gps fix age counts as a live fix`() {
        assertFalse(NetworkProviderDemand().onGpsAge(GPS_SILENCE_MS).networkWanted)
    }

    @Test
    fun `an old gps fix age after a fix counts as silence`() {
        assertTrue(NetworkProviderDemand().onGpsFix().onGpsAge(GPS_SILENCE_MS + 1).networkWanted)
    }

    @Test
    fun `a gps provider that never fixed leaves the first-fix wait alone`() {
        assertEquals(NetworkProviderDemand(), NetworkProviderDemand().onGpsAge(null))
    }

    @Test
    fun `a stale gps fix age before the first live fix keeps waiting for it`() {
        assertTrue(NetworkProviderDemand().onGpsAge(GPS_SILENCE_MS + 1).networkWanted)
    }

    @Test
    fun `a fresh gps fix age ends the silence`() {
        assertFalse(
            NetworkProviderDemand()
                .onGpsFix()
                .onGpsSilence()
                .onGpsAge(0L)
                .networkWanted,
        )
    }
}
