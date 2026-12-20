@file:OptIn(ExperimentalCoroutinesApi::class)

package io.github.seijikohara.femto.data.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import io.github.seijikohara.femto.data.common.WhileUiSubscribed
import io.github.seijikohara.femto.data.system.SystemPermissionSignals
import io.github.seijikohara.femto.data.system.SystemStatus
import io.github.seijikohara.femto.data.thermal.ThrottleLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch

private const val TAG = "LocationRepository"

private const val NANOS_PER_MS = 1_000_000L

// Every provider the launcher reads a position from, each on its own (rawLocationFlow says why both): the one list
// for the location flow's registrations and for a request for the current position ([PlatformCurrentFixSource]).
internal val LocationProviders: List<String> = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)

internal class LocationRepository(
    private val context: Context,
    // User-tunable request parameters (see [LocationSettings]); a change while
    // collectors are live tears down and re-registers the platform listener.
    private val settings: Flow<LocationSettings>,
    // Owns the single shared GPS subscription. LocationGraph passes its own process-lifetime
    // scope, so the whole location pipeline runs in one scope; tests inject theirs to drive
    // shareIn deterministically.
    private val scope: CoroutineScope,
    // Boot clock the recency baseline is judged against, injected for the same reason as the
    // scope: Robolectric's SystemClock starts at zero, so tests would otherwise be unable to
    // place a fix's stamp on either side of "now".
    private val nowElapsedRealtimeNanos: () -> Long = SystemClock::elapsedRealtimeNanos,
    // The thermal throttle (see ThermalThrottle); a change while collectors are live
    // re-registers the listener with the throttled request, like a settings change.
    throttle: Flow<ThrottleLevel>,
) {
    private val locationManager: LocationManager = checkNotNull(context.getSystemService())

    // Cold per-collector flow: each terminal collection registers updates and seeds
    // getLastKnownLocation. Never expose this directly; it is the upstream for the shared flow.
    //
    // Seeding intent: the cached last-known fix is forwarded on subscribe even when it is
    // stale. A head unit may sit cold for hours, and the first live fix can lag the host's
    // ~30 s boot delay; emitting the stale fix first lets the map/weather/address panels show
    // the last position immediately rather than an empty screen, and the next live update
    // overwrites it. A stale fix is strictly better than no fix for an at-a-glance dashboard.
    //
    // GPS_PROVIDER is always registered; NETWORK_PROVIDER only while [NetworkProviderDemand]
    // wants it: until the first live GPS fix, again once the GPS provider's last-known fix is
    // older than [GPS_SILENCE_MS] (polled every [GPS_POLL_MS]; see
    // [NetworkProviderDemand.onGpsAge] for why listener deliveries cannot be the signal), and
    // for good when GPS cannot be registered. A registered network provider makes the
    // platform's network location service run a Wi-Fi scan every ~20 s, which on a head unit
    // with its own antenna only pays off for the first fix. The fallback keeps the
    // ACCESS_COARSE_LOCATION manifest contract: a coarse-only ("Approximate") grant makes
    // GPS_PROVIDER throw SecurityException while NETWORK_PROVIDER still delivers fixes at
    // degraded precision, and a device without a GPS provider gets network fixes only. Each
    // provider has its own listener (removeUpdates drops every registration of a listener) and
    // its own runCatching, so a failure on one never disturbs the other. Both caches are
    // seeded whether or not their provider ends up registered, and a seed never counts as a
    // live GPS fix. A per-provider failure is dropped (no null emission) so a
    // working provider is never blanked by the other's absence — and so is an empty cache
    // once ANYTHING seeded: getLastKnownLocation returns null for a provider that has never
    // fixed, and forwarding that null would blank the fix the other provider just delivered
    // (the "never emits null once seeded" contract [LocationFreshness] states). When NOTHING
    // seeded, though, one null is emitted deliberately: it is the cold-start "no fix yet"
    // signal. HomeViewModel combines nine sources and emits only once every one has spoken,
    // so a location source that stays silent until the first live fix starves the whole
    // dashboard into its Initial state — no cards, a bare music card and a blank map that
    // never learn their real state (reproduced on-device against 6cc0bf71).
    private fun rawLocationFlow(settings: LocationSettings): Flow<Location?> =
        callbackFlow {
            // Callers subscribe without a grant check, so the flow holds its own. The check
            // stays inline (not hasLocationPermission()) because Android Lint's
            // MissingPermission only sees a checkSelfPermission in the same function. With no
            // grant the flow sends the no-fix signal and idles; a grant landing later fires
            // SystemPermissionSignals.refreshes, which re-runs this flow.
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) !=
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                Log.w(TAG, "location updates skipped: neither fine nor coarse location granted")
                trySend(null)
                awaitClose { }
                return@callbackFlow
            }
            // Everything below runs on the main looper (the flow's context and the listeners'
            // looper), so the demand state needs no synchronisation.
            val request = settings.toLocationRequest()
            var seeded = false
            var demand = NetworkProviderDemand()
            var networkRegistered = false

            fun register(
                provider: String,
                listener: LocationListenerCompat,
            ): Boolean =
                runCatching {
                    LocationManagerCompat.requestLocationUpdates(
                        locationManager,
                        provider,
                        request,
                        listener,
                        Looper.getMainLooper(),
                    )
                }.onFailure { logProviderFailure("register", provider, it) }.isSuccess

            // Each fix is forwarded verbatim.
            val networkListener = LocationListenerCompat { location -> trySend(location) }

            fun syncNetwork() {
                when {
                    demand.networkWanted && !networkRegistered -> {
                        networkRegistered = register(LocationManager.NETWORK_PROVIDER, networkListener)
                        Log.d(TAG, "NETWORK_PROVIDER registered=$networkRegistered")
                    }

                    !demand.networkWanted && networkRegistered -> {
                        locationManager.removeUpdates(networkListener)
                        networkRegistered = false
                        Log.d(TAG, "NETWORK_PROVIDER released after a live GPS fix")
                    }
                }
            }

            val gpsListener =
                LocationListenerCompat { location ->
                    trySend(location)
                    demand = demand.onGpsFix()
                    syncNetwork()
                }

            // Age of the GPS provider's newest fix, or null when it never fixed or the read
            // fails. Not the listener's own deliveries: the request's minimum update distance
            // withholds those while parked, although the chip keeps fixing.
            fun gpsFixAgeMs(): Long? =
                runCatching { locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER) }
                    .onFailure { logProviderFailure("getLastKnownLocation", LocationManager.GPS_PROVIDER, it) }
                    .getOrNull()
                    ?.let { (nowElapsedRealtimeNanos() - it.elapsedRealtimeNanos) / NANOS_PER_MS }

            LocationProviders.forEach { provider ->
                runCatching {
                    locationManager.getLastKnownLocation(provider)
                }.onSuccess { cached ->
                    cached?.let {
                        seeded = true
                        trySend(it)
                    }
                }.onFailure { logProviderFailure("getLastKnownLocation", provider, it) }
            }

            demand = demand.copy(gpsRegistered = register(LocationManager.GPS_PROVIDER, gpsListener))
            if (demand.gpsRegistered) {
                launch {
                    while (true) {
                        demand = demand.onGpsAge(gpsFixAgeMs())
                        syncNetwork()
                        delay(GPS_POLL_MS)
                    }
                }
            } else {
                syncNetwork()
            }

            if (!seeded) trySend(null)

            awaitClose {
                locationManager.removeUpdates(gpsListener)
                locationManager.removeUpdates(networkListener)
            }
        }.flowOn(Dispatchers.Main.immediate)

    // Newest boot-clock timestamp forwarded to consumers. Repository-scoped rather than
    // per-collection on purpose: the shared flow is torn down ~5 s after the last collector
    // leaves and re-seeds getLastKnownLocation when it comes back, so a per-collection basis
    // would wave that replayed cached fix straight through — the case issue #351 reports.
    // Written and read only from the single upstream collector shareIn maintains; @Volatile
    // covers the hand-off when a restart resumes on another thread.
    @Volatile
    private var lastAcceptedElapsedNanos: Long? = null

    // Sanity gate for every consumer (speed numeral, map camera, geocoding, weather). It sits
    // upstream of shareIn so the policy is applied once, not per collector. TripRepository
    // keeps its own accrual filters; this only ever removes fixes those would have rejected
    // too. See [isUsableFix] for the rules and for why accuracy is not one of them.
    //
    // Advancing the baseline is a narrower decision than forwarding the fix: it outlives every
    // collector and only ratchets forward, so [canAnchorRecency] keeps a stamp the boot clock
    // cannot vouch for from pinning it out of reach for the life of the process.
    private fun Flow<Location?>.dropUnusableFixes(): Flow<Location?> =
        filter { fix ->
            // The null no-fix signal is not a fix; it passes untested and never
            // touches the recency baseline.
            if (fix == null) return@filter true
            val usable = isUsableFix(fix, lastAcceptedElapsedNanos)
            if (usable && canAnchorRecency(fix, nowElapsedRealtimeNanos())) {
                lastAcceptedElapsedNanos = fix.elapsedRealtimeNanos
            }
            usable
        }

    // Single hot fan-out of the cold raw flow. On an always-on head unit the consumers
    // (ViewModel combine, ReverseGeocoder, Weather, Trip, SystemStatus) collect the same
    // instance, so they share one platform GPS registration + one getLastKnownLocation
    // instead of one each. [WhileUiSubscribed] gates that single registration: it starts
    // on the first collector, and stops ~5s after the last collector leaves (the grace
    // window avoids tearing down and re-registering GPS across brief recomposition /
    // config-change gaps). replay = 1 hands a late subscriber the most recent fix
    // immediately rather than waiting for the next update.
    //
    // flatMapLatest re-runs the raw flow when the user changes a location setting: the
    // cancelled inner flow's awaitClose removes the old listener, the new one re-registers
    // with the new request and re-seeds getLastKnownLocation, and replay = 1 bridges
    // subscribers across the swap so nobody observes a gap.
    //
    // combine adds [SystemPermissionSignals.refreshes] as a second trigger: a location
    // grant landing while the launcher stays foreground fires it (MainActivity's
    // permission-launcher callback feeds it), re-running rawLocationFlow so a flow that
    // started without a grant registers now. With no grant, rawLocationFlow checks first,
    // logs one warn line and emits the no-fix signal; the per-provider runCatching stays
    // for a provider that throws, such as GPS under a coarse-only grant. onStart(Unit)
    // seeds the first registration; the pair is deliberately
    // not distinctUntilChanged'd so a same-settings refresh still re-registers.
    private val shared: SharedFlow<Location?> =
        combine(
            settings.distinctUntilChanged(),
            throttle.map { it.throttlesLocation }.distinctUntilChanged(),
            SystemPermissionSignals.refreshes.onStart { emit(Unit) },
        ) { locationSettings, throttled, _ -> locationSettings.throttledBy(throttled) }
            .flatMapLatest { rawLocationFlow(it) }
            .dropUnusableFixes()
            .shareIn(scope, WhileUiSubscribed, replay = 1)

    // The repository factory already builds one LocationRepository and passes the single flow
    // instance to all consumers, so returning the shared flow makes that sharing real.
    fun locationFlow(): Flow<Location?> = shared
}

// Top-level for [PlatformCurrentFixSource], whose per-provider requests fail the same two ways.
internal fun logProviderFailure(
    stage: String,
    provider: String,
    error: Throwable,
) = when (error) {
    // A coarse-only grant makes GPS_PROVIDER throw SecurityException by design.
    is SecurityException -> Log.d(TAG, "$stage $provider denied", error)

    else -> Log.w(TAG, "$stage $provider failed", error)
}

private fun LocationSettings.toLocationRequest(): LocationRequestCompat =
    LocationRequestCompat
        .Builder(intervalMillis)
        .setQuality(quality.toCompatQuality())
        // Throttle delivery to the requested interval: a GNSS chip emitting at
        // 5-10 Hz would otherwise push every fix through Compose and the map
        // bridge, which is the CPU/GPU load the interval exists to bound. The
        // interval is the user-facing rate knob (floored at
        // MIN_LOCATION_INTERVAL_MS), so the min interval simply follows it.
        .setMinUpdateIntervalMillis(intervalMillis.coerceAtLeast(MIN_LOCATION_INTERVAL_MS))
        .setMinUpdateDistanceMeters(minUpdateDistanceMeters.toFloat())
        .build()

private fun LocationQualitySetting.toCompatQuality(): Int =
    when (this) {
        LocationQualitySetting.HIGH_ACCURACY -> LocationRequestCompat.QUALITY_HIGH_ACCURACY
        LocationQualitySetting.BALANCED -> LocationRequestCompat.QUALITY_BALANCED_POWER_ACCURACY
        LocationQualitySetting.LOW_POWER -> LocationRequestCompat.QUALITY_LOW_POWER
    }
