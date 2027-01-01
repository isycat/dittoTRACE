package dittotrace.app

import dittotrace.painting.FlatEye
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.hypot
import kotlin.math.min

/** The tracks and vias that a board's file has under a net. */
internal class NetCopper(content: FileContent) {
    private val lines = (content as? FileContent.Items)?.items.orEmpty().map { it.words("line") ?: it.first }
    private val vias = lines.filter { it.startsWith(VIA) }
    private val tracks = lines - vias.toSet()
    private val read = tracks.map(FileLine::of)

    /** How long its tracks are together, in units of the board. */
    val length: Double = tracks.sumOf(::lengthOf) * FlatEye.BOARD_UNITS

    val lengthInWords: String? get() = if (tracks.isEmpty()) null else tracksInWords(length)
    val widths: String get() = read.mapNotNull { it.words.values.firstOrNull()?.firstOrNull() }.distinct().sortedBy { it.toDouble() }
        .joinToString(", ") { "$it mm" }
    val layers: String get() = read.mapNotNull {
        it.words.keys.firstOrNull()
    }.distinct().sorted().joinToString(", ") { layerWords(it) ?: it }

    val viaCount: String? get() = if (vias.isEmpty()) null else "${vias.size}"
    val viaSizes: String get() = vias.map(FileLine::of).map { via ->
        listOfNotNull(via.words[VIA.trim()]?.firstOrNull(), via.words["hole"]?.firstOrNull()).joinToString(" / ") { "$it mm" }
    }.distinct().sorted().joinToString(", ")

    /** Where the first track or via goes that is not in [other]. */
    fun wayBeside(other: NetCopper): String? = (lines - other.lines.toSet()).firstOrNull()?.let { FileLine.of(it).where }

    private companion object {
        const val VIA = "via "

        /** How long a run of tracks is, in millimetres. */
        fun lengthOf(track: String): Double {
            var sum = 0.0
            var (at, way) = (null as Place?) to (null as Place?)
            for (token in track.split(' ')) {
                val place = placeOf(token.removePrefix("~")) ?: continue
                if (token.startsWith('~')) {
                    way = place
                    continue
                }
                at?.let { from -> sum += way?.let { arc(from, it, place) } ?: (place - from) }
                at = place
                way = null
            }
            return sum
        }

        private fun placeOf(token: String): Place? {
            val x = token.substringBefore(',', "").toDoubleOrNull() ?: return null
            return token.substringAfter(',').toDoubleOrNull()?.let { Place(x, it) }
        }

        /** How long the arc from [a] to [b] is that has [middle] halfway. */
        fun arc(a: Place, middle: Place, b: Place): Double {
            val twice = abs((middle.x - a.x) * (b.y - a.y) - (middle.y - a.y) * (b.x - a.x))
            val (first, second) = (middle - a) to (b - middle)
            if (twice < STRAIGHT) return first + second
            val across = first * second * (b - a) / twice
            return across * (asin(min(1.0, first / across)) + asin(min(1.0, second / across)))
        }

        const val STRAIGHT = 1e-9
    }

    private class Place(val x: Double, val y: Double) {
        operator fun minus(other: Place) = hypot(x - other.x, y - other.y)
    }
}
