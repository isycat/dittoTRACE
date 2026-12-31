package dittotrace.app

import dittotrace.expressions.Surroundings
import kotlin.random.Random
import kotlin.time.Clock

/** What texts on a board can ask for: the computer's time, which they give in UTC, and chance. */
internal object ComputerClock : Surroundings {
    override fun now(): Long = Clock.System.now().epochSeconds

    override fun clockOffset(time: Long): Int = 0

    override fun random(): Double = Random.nextDouble()
}
