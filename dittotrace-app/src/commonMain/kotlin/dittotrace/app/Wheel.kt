package dittotrace.app

import androidx.compose.ui.input.pointer.PointerEvent
import toolkit.ui.wheelNotches
import kotlin.math.exp

/** How many times closer a view goes for the turn of the wheel in this. */
internal val PointerEvent.closer: Double get() = closerBy(wheelNotches().y)

/** How many times closer a view goes for [notches] of a wheel. One event never goes further than a hard spin. */
internal fun closerBy(notches: Float): Double = exp(-RATE * notches.coerceIn(-MOST_NOTCHES, MOST_NOTCHES))

/** A notch takes a view e to this times farther, as in dittoCAD. */
private const val RATE = 0.12
private const val MOST_NOTCHES = 5f
