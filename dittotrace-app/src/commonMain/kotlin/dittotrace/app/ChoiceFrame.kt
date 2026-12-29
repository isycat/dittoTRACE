package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.geometry.Box
import dittotrace.geometry.Point

/** The frame that is drawn around things in a part editor to choose them. */
internal class ChoiceFrame {
    /** From where it began to where the pointer is, or null while none is drawn. */
    var ends: Pair<Point, Point>? by mutableStateOf(null)
        private set

    fun begin(at: Point) {
        ends = at to at
    }

    fun drag(to: Point) {
        ends = ends?.copy(second = to)
    }

    /** Ends the frame. Whether there was one. */
    fun drop(): Boolean = (ends != null).also { ends = null }

    /** Ends the frame and gives those of [all] that it means: drawn to the right all inside, to the left all that it touches. */
    fun <T> take(all: List<T>, boxOf: (T) -> Box): Set<T>? {
        val (from, to) = ends ?: return null
        ends = null
        val frame = Box.ofCorners(from, to)
        return all.filterTo(LinkedHashSet()) {
            val box = boxOf(it)
            if (to.x >= from.x) box in frame else frame.intersects(box)
        }
    }
}
