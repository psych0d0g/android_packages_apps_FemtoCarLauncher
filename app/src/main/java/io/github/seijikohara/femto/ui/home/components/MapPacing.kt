package io.github.seijikohara.femto.ui.home.components

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/**
 * How long a value must wait before it may be handed on: the rest of
 * [minIntervalMs] since the last hand-on, or nothing for the first one or an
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
 * [value], handed on at most once per [minIntervalMs] (0 passes every value
 * through untouched). The map renders only while it moves toward a pushed fix,
 * so spacing the camera pushes is what lowers its render load under a thermal
 * throttle. A value that arrives early waits out the remainder; a newer value
 * takes its place and the wait is recomputed from the last hand-on, so a steady
 * stream cannot starve the map.
 */
@Composable
internal fun <T> rememberPaced(
    value: T,
    minIntervalMs: Long,
): T {
    var paced by remember { mutableStateOf(value) }
    val lastPushElapsedMs = remember { arrayOf<Long?>(null) }
    LaunchedEffect(value, minIntervalMs) {
        delay(pacingDelayMs(lastPushElapsedMs[0], SystemClock.elapsedRealtime(), minIntervalMs))
        paced = value
        lastPushElapsedMs[0] = SystemClock.elapsedRealtime()
    }
    return if (minIntervalMs <= 0L) value else paced
}
