package dittotrace.painting

import dittotrace.geometry.PolygonSet
import dittotrace.geometry.Polyline
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Triangles in space as ditto3D-renderer reads them: twelve numbers of 32 bits for each corner, in [corners], and three [indices] for
 * each triangle. Lengths are in millimetres. The front of the board looks up, along the second axis.
 */
class SolidMesh(val corners: IntArray, val indices: IntArray) {
    val isEmpty: Boolean get() = indices.isEmpty()

    companion object {
        /** The numbers of a corner. */
        const val NUMBERS: Int = 12
    }
}

/** Collects the triangles of a [SolidMesh], for a board whose corners are taken from ([fromX], [fromY]) in millimetres. */
internal class SolidMaker(private val fromX: Double, private val fromY: Double) {
    private var corners = IntArray(START)
    private var used = 0
    private var indices = IntArray(START)
    private var ends = 0

    /** [shape] flat at the height [at], seen from above where it [looksUp], and else from below. */
    fun cap(shape: PolygonSet, at: Double, looksUp: Boolean, colour: Rgb) {
        val normal = if (looksUp) UP else DOWN
        for (mesh in shape.triangles) {
            val first = used / SolidMesh.NUMBERS
            for (point in 0 until mesh.points.size) corner(across(mesh.points[point].x), at, along(mesh.points[point].y), normal, colour)
            for (triangle in 0 until mesh.size) for (corner in 0 until IN_ONE) index(first + mesh.corner(triangle, corner))
        }
    }

    /** The upright sides of [shape] from the height [bottom] to [top], that look away from it, or into it where it is a hole. */
    fun walls(shape: PolygonSet, bottom: Double, top: Double, colour: Rgb, isHole: Boolean = false) {
        for (line in shape.polygons.flatMap { it.contours.withIndex() }) {
            wall(line.value, bottom, top, colour, looksIn = isHole != (line.index > 0))
        }
    }

    private fun wall(line: Polyline, bottom: Double, top: Double, colour: Rgb, looksIn: Boolean) {
        // With the second axis of the board down, the inside of a line that goes round by its sign is on this side of it.
        val out = if ((line.signedArea > 0) != looksIn) 1 else -1
        for (i in line.indices) {
            val from = line[i]
            val to = line[(i + 1) % line.size]
            val length = hypot((to.x - from.x).toDouble(), (to.y - from.y).toDouble())
            if (length == 0.0) continue
            val normal = packed(out * (to.y - from.y) / length, 0.0, -out * (to.x - from.x) / length)
            val first = used / SolidMesh.NUMBERS
            for (point in listOf(
                from,
                to,
            )) {
                for (height in listOf(bottom, top)) corner(across(point.x), height, along(point.y), normal, colour)
            }
            for (offset in QUAD) index(first + offset)
        }
    }

    fun toMesh(): SolidMesh = SolidMesh(corners.copyOf(used), indices.copyOf(ends))

    private fun across(x: Int) = x / FlatEye.BOARD_UNITS - fromX

    private fun along(y: Int) = y / FlatEye.BOARD_UNITS - fromY

    private fun corner(x: Double, y: Double, z: Double, normal: Int, colour: Rgb) {
        if (used + SolidMesh.NUMBERS > corners.size) corners = corners.copyOf(corners.size * 2)
        corners[used] = x.toFloat().toRawBits()
        corners[used + 1] = y.toFloat().toRawBits()
        corners[used + 2] = z.toFloat().toRawBits()
        corners[used + NORMAL] = normal
        // The bytes are red, green, blue and alpha from the lowest up.
        corners[used + COLOUR] = OPAQUE or (colour and FULL shl HIGH) or (colour and (FULL shl MIDDLE)) or (colour shr HIGH and FULL)
        used += SolidMesh.NUMBERS
    }

    private fun index(corner: Int) {
        if (ends == indices.size) indices = indices.copyOf(ends * 2)
        indices[ends++] = corner
    }

    private companion object {
        const val START = 3 * 1024
        const val IN_ONE = 3

        /** Where in a corner its normal and its colour are. */
        const val NORMAL = 3
        const val COLOUR = 5
        const val OPAQUE = 0xFF shl 24
        const val FULL = 0xFF
        const val MIDDLE = 8
        const val HIGH = 16
        const val HALF = 0xFFFF
        val QUAD = intArrayOf(0, 1, 2, 2, 1, 3)
        val UP = packed(0.0, 1.0, 0.0)
        val DOWN = packed(0.0, -1.0, 0.0)

        /** The way ([x], [y], [z]), which is one long, on an octahedron unfolded around its second axis: two numbers of 16 bits. */
        fun packed(x: Double, y: Double, z: Double): Int {
            val sum = abs(x) + abs(y) + abs(z)
            var right = x / sum
            var ahead = z / sum
            if (y < 0) {
                val folded = (1 - abs(ahead)) * if (right >= 0) 1 else -1
                ahead = (1 - abs(right)) * if (ahead >= 0) 1 else -1
                right = folded
            }
            return (right * Short.MAX_VALUE).roundToInt() and HALF or ((ahead * Short.MAX_VALUE).roundToInt() shl HIGH)
        }
    }
}
