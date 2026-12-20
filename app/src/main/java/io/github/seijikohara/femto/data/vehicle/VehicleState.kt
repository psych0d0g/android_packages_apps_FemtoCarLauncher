// AVIN Avant 4 fork: the head unit values the dock shows in place of the phone ones (the supply voltage for the
// battery, the HiLink stick for the cellular radio), published by the head unit's vehicle app (com.avin.avant4.car).
// Live values come from its in-memory VehicleProvider (call "get" on content://com.avin.avant4.car.vehicle, change
// notifications on .../live, at most one per second); the warning threshold is a real setting of that app and lives in
// Settings.System. No provider means the device is not an Avant 4, and the dock keeps the upstream indicators.
package io.github.seijikohara.femto.data.vehicle

import android.content.ContentResolver
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

private const val TAG = "VehicleState"

internal data class VehicleState(
    /** Supply voltage in mV, null while the vehicle app has no reading. */
    val supplyMv: Int?,
    /** Supply voltage below which the dock warns, in mV (vehicle app setting). */
    val supplyWarnMv: Int,
    /** The HiLink cellular stick, null without one. */
    val modem: ModemState?,
) {
    val supplyLow: Boolean get() = supplyMv?.let { it < supplyWarnMv } ?: false
}

/** Resting voltage of a 12 V system worth a glance (a weak battery, or no charging). */
internal const val DEFAULT_SUPPLY_WARN_MV = 11_800

/** Warning threshold from the raw setting; the default when it is missing or implausible. */
internal fun parseSupplyWarnMv(raw: Int?): Int = raw?.takeIf { it > 0 } ?: DEFAULT_SUPPLY_WARN_MV

/** The cellular stick as the vehicle app reports it: "type|operator|level 0..5|R" (R: roaming). */
internal data class ModemState(
    val type: String,
    val operator: String,
    val level: Int,
    val roaming: Boolean,
)

/** Highest signal level the vehicle app reports; the dock maps 0..5 onto its 0..4 bars. */
internal const val MODEM_MAX_LEVEL = 5

internal fun parseModem(value: String?): ModemState? =
    value
        ?.split('|')
        ?.takeIf { it.size >= MODEM_REQUIRED_PARTS }
        ?.let { parts ->
            ModemState(
                type = parts[0],
                operator = parts[1],
                level = parts[2].toIntOrNull()?.coerceIn(0, MODEM_MAX_LEVEL) ?: 0,
                roaming = parts.getOrNull(MODEM_REQUIRED_PARTS) == "R",
            )
        }

private const val MODEM_REQUIRED_PARTS = 3

internal object VehicleKeys {
    /** In-memory provider of the vehicle app (permission com.avin.avant4.car.permission.VEHICLE_READ). */
    val PROVIDER: Uri = "content://com.avin.avant4.car.vehicle".toUri()
    val LIVE: Uri = "content://com.avin.avant4.car.vehicle/live".toUri()
    const val GET = "get"
    const val SUPPLY = "supply_mv"
    const val MODEM = "modem"

    /** Real setting of the vehicle app, in Settings.System. */
    const val SUPPLY_WARN = "avant4_supply_warn_mv"
}

private fun Bundle.intOrNull(key: String): Int? = if (containsKey(key)) getInt(key) else null

/** The values the dock shows, or null when no vehicle app answers (not an Avant 4). */
internal fun ContentResolver.readVehicleState(): VehicleState? =
    runCatching { call(VehicleKeys.PROVIDER, VehicleKeys.GET, null, null) }
        .getOrNull()
        ?.takeIf { it.containsKey(VehicleKeys.SUPPLY) || it.containsKey(VehicleKeys.MODEM) }
        ?.let { values ->
            VehicleState(
                supplyMv = values.intOrNull(VehicleKeys.SUPPLY),
                supplyWarnMv =
                    parseSupplyWarnMv(Settings.System.getString(this, VehicleKeys.SUPPLY_WARN)?.toIntOrNull()),
                modem = parseModem(values.getString(VehicleKeys.MODEM)?.takeIf { it.isNotEmpty() }),
            )
        }

/**
 * The vehicle values on collection and after every change the vehicle app or the threshold setting reports. The
 * provider call is IPC, so it runs on the IO dispatcher; the observer has no handler and fires on a binder thread.
 */
internal fun vehicleStateFlow(resolver: ContentResolver): Flow<VehicleState?> =
    callbackFlow {
        val observer =
            object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean) {
                    trySend(Unit)
                }
            }
        // No vehicle app: registering on its authority fails, and the flow keeps the first (null) reading.
        runCatching { resolver.registerContentObserver(VehicleKeys.LIVE, false, observer) }
            .onFailure { Log.d(TAG, "no vehicle provider to observe", it) }
        resolver.registerContentObserver(Settings.System.getUriFor(VehicleKeys.SUPPLY_WARN), false, observer)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.onStart { emit(Unit) }
        .conflate()
        .map { resolver.readVehicleState() }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)
