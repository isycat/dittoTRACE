package dittotrace.app

import dittotrace.geometry.RealPoint
import kotlin.math.abs
import kotlin.math.sqrt

/** What the copy of a curve lies on. */
internal sealed interface OffsetTrack {
    /** Where the place [at] of the curve itself is on its copy. */
    fun beside(at: RealPoint): RealPoint

    fun meetings(other: OffsetTrack): List<RealPoint>

    class Straight(val from: RealPoint, val way: RealPoint) : OffsetTrack {
        override fun beside(at: RealPoint) = from + way * (at - from).dot(way)

        override fun meetings(other: OffsetTrack): List<RealPoint> = when (other) {
            is Straight -> listOfNotNull(crossing(other))
            is Round -> {
                val near = beside(other.centre)
                around(near, way, other.radius * other.radius - (near - other.centre).squaredLength)
            }
        }

        private fun crossing(other: Straight): RealPoint? {
            val across = way.cross(other.way)
            return if (abs(across) < PARALLEL) null else from + way * ((other.from - from).cross(other.way) / across)
        }
    }

    class Round(val centre: RealPoint, val radius: Double) : OffsetTrack {
        override fun beside(at: RealPoint) = (at - centre).let { centre + it * (radius / it.length) }

        override fun meetings(other: OffsetTrack): List<RealPoint> {
            if (other !is Round) return other.meetings(this)
            val between = other.centre - centre
            val apart = between.length
            if (apart == 0.0) return emptyList()
            val along = (apart * apart + radius * radius - other.radius * other.radius) / (2 * apart)
            return around(centre + between * (along / apart), between.left / apart, radius * radius - along * along)
        }
    }

    private companion object {
        /** Lines whose directions have so small a cross product are parallel. */
        const val PARALLEL = 1e-9

        /** The two places along [way] at either side of [middle], whose distance from it squared is [square]; none where that is below zero. */
        fun around(middle: RealPoint, way: RealPoint, square: Double): List<RealPoint> =
            if (square < 0) emptyList() else sqrt(square).let { listOf(middle + way * it, middle - way * it) }
    }
}

/** To the left of this direction, as one sees it from the front of a board. */
internal val RealPoint.left: RealPoint get() = RealPoint(y, -x)
