package dittotrace.app

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import dittotrace.board.Footprint
import dittotrace.footprints.PadGrid
import dittotrace.footprints.counting
import dittotrace.footprints.padGrids
import dittotrace.footprints.renumbered
import dittotrace.footprints.withCounts
import dittotrace.footprints.withPadSize
import dittotrace.footprints.withPitch
import dittotrace.geometry.Point
import kotlin.math.roundToInt

/** The even columns and rows of pads that are changed as a whole while all of their pads are chosen. */
internal class PadRows(private val document: PartDocument) {
    private val tools get() = document.footprintTools
    private val footprint: Footprint get() = document.footprint

    /** The rows that are chosen, or null where something else is. */
    val chosen: PadGrid?
        get() = tools.chosen.takeIf { it.size > 1 }?.let { ids -> footprint.padGrids().find { it.pads.values.toSet() == ids } }

    /** The rows that a chosen pad is in, or null where all of what is chosen is in none. */
    val around: PadGrid?
        get() = tools.chosen.takeIf { it.isNotEmpty() }?.let { ids ->
            footprint.padGrids().find { it.pads.size > 1 && it.pads.values.containsAll(ids) }
        }

    /** Chooses all pads of the rows [around] what is chosen. */
    fun choose() {
        tools.chosen = around?.pads?.values?.toSet() ?: return
    }

    fun space(grid: PadGrid, pitch: Point) = document.change("Change distance", footprint.withPitch(grid, pitch))

    fun size(grid: PadGrid, size: Point) = document.change("Change size", footprint.withPadSize(grid, size))

    /** Gives the rows other numbers of pads, which are counted as they were before. */
    fun count(grid: PadGrid, columns: Int, rows: Int) {
        if (columns == grid.columns && rows == grid.rows) return
        val old = footprint.pads.mapTo(HashSet()) { it.id }
        // What a pad is away from the next is not known where there was one only.
        val pitch = Point(grid.pitch.x.takeIf { it > 0 } ?: apart(grid.size.x), grid.pitch.y.takeIf { it > 0 } ?: apart(grid.size.y))
        val changed = footprint.withCounts(grid.copy(pitch = pitch), columns, rows)
        val counting = footprint.counting()
        document.change("Change number of pads", if (counting == null) changed.countedOn() else changed.renumbered(counting))
        val new = document.footprint.pads.mapTo(HashSet()) { it.id }
        tools.chosen = grid.pads.values.filterTo(HashSet()) { it in new } + (new - old)
    }

    /** With the next free numbers for the pads that have none yet. */
    private fun Footprint.countedOn(): Footprint {
        var last = pads.mapNotNull { it.number.toIntOrNull() }.maxOrNull() ?: 0
        return copy(pads = pads.map { if (it.canHaveNumber && it.number.isEmpty()) it.copy(number = "${++last}") else it })
    }

    private fun apart(size: Int) = size * 2
}

/** How many pads [grid] has, how far apart they are and how large. */
@Composable
internal fun PadRowsRows(grid: PadGrid, rows: PadRows) = PropertyRows {
    PropertyRow("Across") { CountField(grid.columns, "Pads across") { rows.count(grid, it, grid.rows) } }
    PropertyRow("Down") { CountField(grid.rows, "Pads down") { rows.count(grid, grid.columns, it) } }
    PropertyRow("Apart") {
        if (grid.columns > 1) LengthField(grid.pitch.x, "Apart across") { rows.space(grid, Point(it, grid.pitch.y)) }
        if (grid.rows > 1) LengthField(grid.pitch.y, "Apart down") { rows.space(grid, Point(grid.pitch.x, it)) }
    }
    PropertyRow("Size") {
        LengthField(grid.size.x, "Size across") { rows.size(grid, Point(it, grid.size.y)) }
        LengthField(grid.size.y, "Size down") { rows.size(grid, Point(grid.size.x, it)) }
    }
}

@Composable
private fun RowScope.CountField(count: Int, name: String, onSet: (Int) -> Unit) =
    NumberField(count.toDouble(), { onSet(it.roundToInt()) }, name, Modifier.weight(1f), limits = Limits(1.0, MOST_PADS), steppers = true)

private const val MOST_PADS = 100.0
