package io.github.seijikohara.femto.data.location

import org.junit.Test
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
}
