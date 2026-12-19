package io.github.seijikohara.femto.data.location

/**
 * Whether [LocationRepository] needs NETWORK_PROVIDER registered right now.
 *
 * On a head unit with its own GNSS antenna the network provider only helps with
 * the first fix after a cold start, yet registering it makes the platform's
 * network location service run a Wi-Fi scan every ~20 s. So it is wanted until
 * the first live GPS fix, again whenever GPS has been silent for too long
 * ([GPS_SILENCE_MS], judged by the caller from the GPS provider's last-known
 * fix, see [onGpsAge]), and always when GPS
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

    /** GPS has been without a fix for more than [GPS_SILENCE_MS]. */
    fun onGpsSilence(): NetworkProviderDemand = copy(gpsSilent = true)

    /**
     * Judge GPS liveness from the age of the provider's newest fix, [gpsFixAgeMs]
     * (null when it never fixed).
     *
     * Delivery to a listener is not a liveness signal: the platform applies the
     * request's minimum update distance per registration, so a parked car gets no
     * callbacks while the GNSS chip keeps fixing. The provider's last-known
     * location is stored before that per-listener filtering and keeps ageing only
     * when the chip really is silent. A provider that never fixed leaves the
     * first-fix wait alone; one that fixed once and went quiet counts as silent.
     */
    fun onGpsAge(gpsFixAgeMs: Long?): NetworkProviderDemand =
        when {
            gpsFixAgeMs != null && gpsFixAgeMs <= GPS_SILENCE_MS -> onGpsFix()
            gpsFixed -> onGpsSilence()
            else -> this
        }
}

/** How long GPS may stay without a live fix before NETWORK_PROVIDER is registered again. */
internal const val GPS_SILENCE_MS = 60_000L

/** How often the GPS provider's last-known fix is checked against [GPS_SILENCE_MS]. */
internal const val GPS_POLL_MS = 15_000L
