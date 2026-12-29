package dittotrace.painting

import dittotrace.geometry.PolygonSet

/** Something flat as triangles, whose corners are in millimetres from ([fromX], [fromY]): small numbers keep them exact. */
interface FlatPainting {
    val fromX: Double
    val fromY: Double
}

/** Collects the corners of the triangles of shapes, two numbers each, for [painting]. There are [units] of the shapes in a millimetre. */
internal class Corners(private val painting: FlatPainting, private val units: Double) {
    private var numbers = FloatArray(ROOM)
    private var count = 0

    /** How many numbers there are. */
    val size: Int get() = count

    fun add(shape: PolygonSet) {
        for (mesh in shape.triangles) {
            for (number in 0 until mesh.size * IN_ONE) {
                val point = mesh.points[mesh.corner(number / IN_ONE, number % IN_ONE)]
                add((point.x / units - painting.fromX).toFloat(), (point.y / units - painting.fromY).toFloat())
            }
        }
    }

    private fun add(x: Float, y: Float) {
        if (count + 2 > numbers.size) numbers = numbers.copyOf(numbers.size * 2)
        numbers[count++] = x
        numbers[count++] = y
    }

    fun toArray(): FloatArray = numbers.copyOf(count)

    private companion object {
        /** The corners of a triangle. */
        const val IN_ONE = 3

        /** How many numbers have room at first, enough for a pad. */
        const val ROOM = 128
    }
}

/** Triangles that lie one over the other, each piece in its colour: seven numbers a corner, for its place and its colour. */
internal fun coloured(pieces: List<Pair<FloatArray, Rgb>>): FloatArray {
    val all = FloatArray(pieces.sumOf { it.first.size / 2 } * NUMBERS)
    var at = 0
    for ((corners, colour) in pieces) {
        val red = (colour shr 16 and 0xFF) / 255f
        val green = (colour shr 8 and 0xFF) / 255f
        val blue = (colour and 0xFF) / 255f
        for (corner in corners.indices step 2) {
            all[at++] = corners[corner]
            all[at++] = corners[corner + 1]
            all[at++] = 0f
            all[at++] = red
            all[at++] = green
            all[at++] = blue
            all[at++] = 1f
        }
    }
    return all
}

private const val NUMBERS = 7
