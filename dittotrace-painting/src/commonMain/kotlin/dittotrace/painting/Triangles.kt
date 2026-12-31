package dittotrace.painting

import dittotrace.geometry.PolygonSet
import dittotrace.geometry.TriangleMesh
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sign

/** Something flat as triangles, whose corners are in millimetres from ([fromX], [fromY]): small numbers keep them exact. */
interface FlatPainting {
    val fromX: Double
    val fromY: Double
}

/**
 * The triangles of something flat, the ones that lie lower first. They are kept with how wide each thing is, so that what is thinner
 * than a pixel can be drawn as wide as one: it would be missing between the pixels otherwise.
 */
class FlatMesh internal constructor(private val pieces: List<Pair<List<Cut>, Coat>>) {
    private val thinnest = pieces.minOfOrNull { (cuts, _) -> cuts.minOfOrNull { it.thinnest } ?: Float.MAX_VALUE } ?: Float.MAX_VALUE

    /** The least width to draw with where a pixel shows [pixel] millimetres, in steps, and 0 where nothing is thinner than that. */
    fun leastWidth(pixel: Double): Float {
        val least = 2.0.pow(ceil(log2(pixel) * STEPS) / STEPS).toFloat()
        return if (least > thinnest) least else 0f
    }

    /** Seven numbers a corner, for its place and its colour, where nothing is thinner than [least] millimetres. */
    fun corners(least: Float = 0f): FloatArray {
        val all = FloatArray(pieces.sumOf { (cuts, _) -> cuts.sumOf { it.numbers.size / IN_CORNER } } * NUMBERS)
        var at = 0
        for ((cuts, coat) in pieces) {
            val colour = coat.colour
            val red = (colour shr 16 and 0xFF) / 255f
            val green = (colour shr 8 and 0xFF) / 255f
            val blue = (colour and 0xFF) / 255f
            for (cut in cuts) {
                val from = cut.numbers
                for (corner in from.indices step IN_CORNER) {
                    val out = ((least - from[corner + WIDTH]) / 2).coerceAtLeast(0f)
                    all[at++] = from[corner] + from[corner + OUT_X] * out
                    all[at++] = from[corner + 1] + from[corner + OUT_Y] * out
                    all[at++] = 0f
                    all[at++] = red
                    all[at++] = green
                    all[at++] = blue
                    all[at++] = coat.opacity
                }
            }
        }
        return all
    }

    private companion object {
        const val NUMBERS = 7

        /** In how many steps the least width doubles: the triangles are made anew for each while one zooms. */
        const val STEPS = 4
    }
}

/** The [colour] of something flat, and how much it covers of what lies under it, from 0 to 1. */
data class Coat(val colour: Rgb, val opacity: Float = 1f)

/** Triangles, [IN_CORNER] [numbers] a corner: its place, the way out of its shape, and the width of that. [thinnest] is the least width. */
internal class Cut(val numbers: FloatArray, val thinnest: Float)

private const val IN_CORNER = 5
private const val OUT_X = 2
private const val OUT_Y = 3
private const val WIDTH = 4

/** Collects the triangles of shapes for [painting]. There are [units] of the shapes in a millimetre. */
internal class Corners(private val painting: FlatPainting, private val units: Double) {
    private var numbers = FloatArray(ROOM)
    private var count = 0
    private var thinnest = Float.MAX_VALUE

    /** Adds [shape]. If only its [rim] is seen, as something lies on it, that is what doesn't get too thin; [KEPT] keeps all as it is. */
    fun add(shape: PolygonSet, rim: Float? = null) {
        for (mesh in shape.triangles) {
            val width = rim ?: mesh.widthIn(shape)
            val ways = if (rim == KEPT) null else mesh.waysOut(if (rim == null) 1f else 2f)
            thinnest = minOf(thinnest, width)
            for (number in 0 until mesh.size * IN_ONE) {
                val corner = mesh.corner(number / IN_ONE, number % IN_ONE)
                val point = mesh.points[corner]
                if (count + IN_CORNER > numbers.size) numbers = numbers.copyOf(numbers.size * 2)
                numbers[count++] = (point.x / units - painting.fromX).toFloat()
                numbers[count++] = (point.y / units - painting.fromY).toFloat()
                numbers[count++] = ways?.get(2 * corner) ?: 0f
                numbers[count++] = ways?.get(2 * corner + 1) ?: 0f
                numbers[count++] = width
            }
        }
    }

    /** How wide the line is that these triangles are of: a long one has twice its area for each length of its edge. */
    private fun TriangleMesh.widthIn(shape: PolygonSet): Float {
        val polygons = if (sourceOutline >= 0) listOf(shape.polygons[sourceOutline]) else shape.polygons
        val edge = polygons.sumOf { polygon ->
            polygon.contours.sumOf { line ->
                line.indices.sumOf { i ->
                    val next = line[if (i == line.indices.last) 0 else i + 1]
                    hypot((next.x - line[i].x).toDouble(), (next.y - line[i].y).toDouble())
                }
            }
        }
        return if (edge > 0) (2 * area / edge / units).toFloat() else Float.MAX_VALUE
    }

    /** For each point which way is out, two numbers that are [reach] long together. The sides between two triangles point both ways and so don't count. */
    private fun TriangleMesh.waysOut(reach: Float): FloatArray {
        val ways = DoubleArray(points.size * 2)
        for (triangle in indices) {
            val a = points[corner(triangle, 0)]
            val b = points[corner(triangle, 1)]
            val c = points[corner(triangle, 2)]
            val turn = (b.x - a.x).toDouble() * (c.y - a.y) - (b.y - a.y).toDouble() * (c.x - a.x)
            for (side in 0 until IN_ONE) {
                val from = corner(triangle, side)
                val to = corner(triangle, (side + 1) % IN_ONE)
                val x = (points[to].y - points[from].y) * sign(turn)
                val y = (points[from].x - points[to].x) * sign(turn)
                for (end in intArrayOf(from, to)) {
                    ways[2 * end] += x
                    ways[2 * end + 1] += y
                }
            }
        }
        return FloatArray(ways.size) { i ->
            val long = hypot(ways[i and 1.inv()], ways[i or 1])
            if (long > 0) (ways[i] / long).toFloat() * reach else 0f
        }
    }

    fun toCut() = Cut(numbers.copyOf(count), thinnest)

    companion object {
        /** The rim of what is always drawn at its own width. */
        const val KEPT = Float.MAX_VALUE

        /** The corners of a triangle. */
        private const val IN_ONE = 3

        /** How many numbers have room at first, enough for a pad. */
        private const val ROOM = 320
    }
}
