package io.github.seijikohara.femto.data.thermal

import android.util.Log
import io.github.seijikohara.femto.data.common.WhileUiSubscribed
import io.github.seijikohara.femto.data.location.LOCATION_STALE_THRESHOLD_MS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn

private const val TAG = "ThermalThrottle"

/**
 * How long a lower thermal status must hold before the throttle relaxes to it.
 * Stepping up is immediate; the hold only keeps a status that hovers around a
 * boundary from flapping the location registration and the map.
 */
internal const val THROTTLE_DOWNGRADE_HOLD_MS = 60_000L

/**
 * How much of its own load the launcher sheds at a thermal status. The
 * declaration order is the severity order. Each consumer reads only the facet
 * it owns: the location repository [throttlesLocation], the map host
 * [mapCameraIntervalMs] and [freezesMap].
 *
 * - [NONE]: everything as configured.
 * - [LIGHT]: location requests are slowed and capped in quality.
 * - [MODERATE]: additionally the live map's camera follows the vehicle only
 *   every [mapCameraIntervalMs], which is what makes it render.
 * - [SEVERE]: the live map is frozen on its last frame.
 */
internal enum class ThrottleLevel(
    val throttlesLocation: Boolean,
    val mapCameraIntervalMs: Long,
    val freezesMap: Boolean,
) {
    NONE(throttlesLocation = false, mapCameraIntervalMs = 0L, freezesMap = false),
    LIGHT(throttlesLocation = true, mapCameraIntervalMs = 0L, freezesMap = false),
    MODERATE(throttlesLocation = true, mapCameraIntervalMs = MODERATE_MAP_CAMERA_INTERVAL_MS, freezesMap = false),
    SEVERE(throttlesLocation = true, mapCameraIntervalMs = 0L, freezesMap = true),
}

/**
 * Minimum spacing of camera pushes to the map at MODERATE. MapLibre renders on
 * demand, so frames come only from the moves a push starts: pacing the pushes
 * cuts the repaint work while the map still catches up to the vehicle. It must
 * stay below [LOCATION_STALE_THRESHOLD_MS]: the page dates every push as a
 * fix, and a gap of that length greys the chevron as if the signal were lost
 * and snaps the camera instead of moving it.
 */
internal const val MODERATE_MAP_CAMERA_INTERVAL_MS = 5_000L

/**
 * The throttle a platform thermal level asks for. SEVERE and everything above
 * share one step: past SEVERE the platform is already acting, and the launcher
 * has nothing further to shed. [ThermalLevel.UNKNOWN] (no service) never throttles.
 */
internal fun ThermalLevel.toThrottleLevel(): ThrottleLevel =
    when (this) {
        ThermalLevel.NONE, ThermalLevel.UNKNOWN -> ThrottleLevel.NONE

        ThermalLevel.LIGHT -> ThrottleLevel.LIGHT

        ThermalLevel.MODERATE -> ThrottleLevel.MODERATE

        ThermalLevel.SEVERE,
        ThermalLevel.CRITICAL,
        ThermalLevel.EMERGENCY,
        ThermalLevel.SHUTDOWN,
        -> ThrottleLevel.SEVERE
    }

/**
 * Hysteresis over the requested levels: a higher level applies at once, a
 * lower one only after it has been requested for [holdMs] without interruption.
 * A request that comes back up (or changes again) restarts the wait.
 */
internal fun Flow<ThrottleLevel>.withDowngradeHold(holdMs: Long): Flow<ThrottleLevel> =
    channelFlow {
        var applied = ThrottleLevel.NONE
        collectLatest { requested ->
            if (requested < applied) delay(holdMs)
            applied = requested
            send(requested)
        }
    }.distinctUntilChanged()

/**
 * Turns the platform thermal status into the [ThrottleLevel] the launcher
 * applies to itself: the mapping, the downgrade hysteresis, the
 * user's on/off switch, and the log line for every change. One instance
 * ([io.github.seijikohara.femto.data.location.LocationGraph]) feeds both the
 * location request and the map host, so they never disagree.
 */
internal class ThermalThrottle(
    thermalLevels: Flow<ThermalLevel>,
    enabled: Flow<Boolean>,
    scope: CoroutineScope,
    holdMs: Long = THROTTLE_DOWNGRADE_HOLD_MS,
) {
    // Written by the single upstream collector shareIn maintains, read only by
    // its log line; @Volatile covers a restart resuming on another thread.
    @Volatile
    private var latestStatus = ThermalLevel.UNKNOWN

    /**
     * The level to apply now. Switching the user setting off drops to
     * [ThrottleLevel.NONE] at once (the hold only delays automatic relaxing).
     */
    val level: SharedFlow<ThrottleLevel> =
        combine(
            thermalLevels
                .onEach { latestStatus = it }
                .map { it.toThrottleLevel() }
                .withDowngradeHold(holdMs),
            enabled.distinctUntilChanged(),
        ) { requested, on -> if (on) requested else ThrottleLevel.NONE }
            .distinctUntilChanged()
            .onEach { Log.i(TAG, "thermal status=$latestStatus throttle=$it") }
            .shareIn(scope, WhileUiSubscribed, replay = 1)
}
