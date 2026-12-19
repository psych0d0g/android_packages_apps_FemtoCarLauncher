package io.github.seijikohara.femto.ui.home.components

import android.location.Location
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/**
 * How long a fix must wait before it may be pushed to the map: the rest of
 * [minIntervalMs] since the last push, or nothing for the first push or an
 * unpaced map ([minIntervalMs] of zero).
 */
internal fun pacingDelayMs(
    lastPushElapsedMs: Long?,
    nowElapsedMs: Long,
    minIntervalMs: Long,
): Long =
    if (lastPushElapsedMs == null || minIntervalMs <= 0L) {
        0L
    } else {
        (lastPushElapsedMs + minIntervalMs - nowElapsedMs).coerceAtLeast(0L)
    }

/**
 * [location], handed on at most once per [minIntervalMs] (0 passes every fix
 * through untouched). The map renders only while it eases toward a pushed fix,
 * so spacing the pushes is what lowers its render load under a thermal throttle.
 * A fix that arrives early waits out the remainder; a newer fix takes its place
 * and the wait is recomputed from the last push, so a steady stream of fixes
 * cannot starve the map.
 */
@Composable
internal fun rememberPacedLocation(
    location: Location,
    minIntervalMs: Long,
): Location {
    var paced by remember { mutableStateOf(location) }
    val lastPushElapsedMs = remember { arrayOf<Long?>(null) }
    LaunchedEffect(location, minIntervalMs) {
        delay(pacingDelayMs(lastPushElapsedMs[0], SystemClock.elapsedRealtime(), minIntervalMs))
        paced = location
        lastPushElapsedMs[0] = SystemClock.elapsedRealtime()
    }
    return if (minIntervalMs <= 0L) location else paced
}
