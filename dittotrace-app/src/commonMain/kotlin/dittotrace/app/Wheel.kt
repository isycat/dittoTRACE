package dittotrace.app

import androidx.compose.ui.input.pointer.PointerInputChange
import kotlin.math.pow

/** How far a wheel scrolls by one notch, in what Compose tells here: a browser counts pixels, a desktop counts notches. */
internal expect val WHEEL_NOTCH: Float

/** How many times closer a view goes for the turn of the wheel in this. */
internal val PointerInputChange.closer: Double get() = closerBy(scrollDelta.y / WHEEL_NOTCH)

/** How many times closer a view goes for [notches] of a wheel. One event never goes further than a hard spin. */
internal fun closerBy(notches: Float): Double = CLOSER_PER_NOTCH.pow(-notches.coerceIn(-MOST_NOTCHES, MOST_NOTCHES).toDouble())

private const val CLOSER_PER_NOTCH = 1.2
private const val MOST_NOTCHES = 5f
