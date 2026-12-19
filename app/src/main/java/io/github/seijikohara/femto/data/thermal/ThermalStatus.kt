package io.github.seijikohara.femto.data.thermal

import android.content.Context
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

private const val TAG = "ThermalStatus"

/**
 * How a thermal level reads across the app. Mirrors [PowerManager]'s
 * `THERMAL_STATUS_*` ladder; [UNKNOWN] covers a missing service. [isThrottling]
 * marks the levels where the platform is already slowing the device — the
 * first suspect when "everything got sluggish". The declaration order is the
 * severity order, so levels compare with `<` / `>`.
 */
internal enum class ThermalLevel(
    val isThrottling: Boolean,
) {
    NONE(false),
    LIGHT(false),
    MODERATE(true),
    SEVERE(true),
    CRITICAL(true),
    EMERGENCY(true),
    SHUTDOWN(true),
    UNKNOWN(false),
}

internal fun Int?.toThermalLevel(): ThermalLevel =
    when (this) {
        PowerManager.THERMAL_STATUS_NONE -> ThermalLevel.NONE
        PowerManager.THERMAL_STATUS_LIGHT -> ThermalLevel.LIGHT
        PowerManager.THERMAL_STATUS_MODERATE -> ThermalLevel.MODERATE
        PowerManager.THERMAL_STATUS_SEVERE -> ThermalLevel.SEVERE
        PowerManager.THERMAL_STATUS_CRITICAL -> ThermalLevel.CRITICAL
        PowerManager.THERMAL_STATUS_EMERGENCY -> ThermalLevel.EMERGENCY
        PowerManager.THERMAL_STATUS_SHUTDOWN -> ThermalLevel.SHUTDOWN
        else -> ThermalLevel.UNKNOWN
    }

/**
 * The platform's thermal status as a flow: the current status on collection,
 * then every change ([PowerManager.addThermalStatusListener]). A device without
 * a [PowerManager] reads [ThermalLevel.UNKNOWN] once and never changes.
 */
internal fun thermalLevelFlow(context: Context): Flow<ThermalLevel> =
    callbackFlow {
        val power = context.getSystemService<PowerManager>()
        val listener = PowerManager.OnThermalStatusChangedListener { status -> trySend(status.toThermalLevel()) }
        trySend(power?.currentThermalStatus.toThermalLevel())
        // A device without a thermal service HAL throws "Listener failed to set"; the
        // level then stays at the one read above and the launcher simply never throttles.
        val listening =
            runCatching { power?.addThermalStatusListener(ContextCompat.getMainExecutor(context), listener) }
                .onFailure { Log.w(TAG, "thermal status listener unavailable", it) }
                .isSuccess
        awaitClose { if (listening) power?.removeThermalStatusListener(listener) }
    }.distinctUntilChanged()
