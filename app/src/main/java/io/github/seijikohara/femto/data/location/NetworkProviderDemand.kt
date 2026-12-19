package io.github.seijikohara.femto.data.location

/**
 * Whether [LocationRepository] needs NETWORK_PROVIDER registered right now.
 *
 * On a head unit with its own GNSS antenna the network provider only helps with
 * the first fix after a cold start, yet registering it makes the platform's
 * network location service run a Wi-Fi scan every ~20 s. So it is wanted until
 * the first live GPS fix, again whenever GPS has been silent for too long
 * ([GPS_SILENCE_MS], judged by the caller's watchdog), and always when GPS
 * cannot be registered at all (a coarse-only grant makes GPS_PROVIDER throw a
 * SecurityException; a device may lack the provider), where NETWORK is the only
 * source there is. Pure and immutable so the policy is testable without a
 * [android.location.LocationManager].
 */
internal data class NetworkProviderDemand(
    val gpsRegistered: Boolean = true,
    val gpsFixed: Boolean = false,
    val gpsSilent: Boolean = false,
) {
    val networkWanted: Boolean get() = !gpsRegistered || !gpsFixed || gpsSilent

    /** A live GPS fix arrived: it ends the first-fix wait and any silence. */
    fun onGpsFix(): NetworkProviderDemand = copy(gpsFixed = true, gpsSilent = false)

    /** The watchdog saw [GPS_SILENCE_MS] pass without a live GPS fix. */
    fun onGpsSilence(): NetworkProviderDemand = copy(gpsSilent = true)
}

/** How long GPS may stay without a live fix before NETWORK_PROVIDER is registered again. */
internal const val GPS_SILENCE_MS = 60_000L
