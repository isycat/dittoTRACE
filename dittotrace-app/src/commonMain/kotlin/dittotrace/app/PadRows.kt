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
import dittotrace.footprints.sizeAsItLies
import dittotrace.footprints.withCounts
import dittotrace.footprints.withPadSize
import dittotrace.footprints.withPitch
import dittotrace.geometry.Point
import dittotrace.model.Uuid
import kotlin.math.roundToInt

/** The even columns and rows of pads that are changed as a whole while all of their pads are chosen. */
internal class PadRows(private val document: PartDocument) {
    private val tools get() = document.footprintTools
    private val footprint: Footprint get() = document.footprint

    /** The pads of the rows that were made last. They stay rows where another pad stands in line with them. */
    private var made = emptySet<Uuid>()

    /** The rows that are chosen, or null where something else is. */
    val chosen: PadGrid?
        get() = tools.chosen.takeIf { it.size > 1 }?.let { ids ->
            footprint.rowsOf(ids)
                ?: footprint.takeIf { ids == made }?.only(ids)?.rowsOf(ids)
        }

    private fun Footprint.rowsOf(ids: Set<Uuid>) = padGrids().find { it.pads.values.toSet() == ids }

    private fun Footprint.only(ids: Set<Uuid>) = copy(pads = pads.filter { it.id in ids })

    /** The rows that a chosen pad is in, or null where all of what is chosen is in none. */
    val around: PadGrid?
        get() = tools.chosen.takeIf { it.isNotEmpty() }?.let { ids ->
            footprint.padGrids().find { it.pads.size > 1 && it.pads.values.containsAll(ids) }
        }

    /** Chooses all pads of the rows [around] what is chosen. */
    fun choose() {
        tools.chosen = around?.pads?.values?.toSet() ?: return
    }

    /** The one pad that is chosen, as rows of one. */
    private val single: PadGrid?
        get() = tools.chosen.singleOrNull()?.let { id -> footprint.pads.find { it.id == id && it.canHaveNumber } }?.let { pad ->
            PadGrid(1, 1, Point.ZERO, pad.at, pad.sizeAsItLies(), mapOf(PadGrid.Place(0, 0) to pad.id))
        }
    val canBegin: Boolean get() = single != null

    /** Puts a second pad right of the one that is chosen, or below it, which stays where it is. */
    fun begin(isAcross: Boolean) {
        val grid = single ?: return
        val pitch = Point(apart(grid.size.x), apart(grid.size.y))
        val way = if (isAcross) Point(pitch.x / 2, 0) else Point(0, pitch.y / 2)
        count(grid.copy(pitch = pitch, center = grid.center + way), if (isAcross) 2 else 1, if (isAcross) 1 else 2)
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
        made = tools.chosen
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
    when {
        grid.rows == 1 -> PropertyRow("Apart") { LengthField(grid.pitch.x, "Apart") { rows.space(grid, Point(it, grid.pitch.y)) } }
        grid.columns == 1 -> PropertyRow("Apart") { LengthField(grid.pitch.y, "Apart") { rows.space(grid, Point(grid.pitch.x, it)) } }
        else -> PlaceRow("Apart", grid.pitch) { if (it.x > 0 && it.y > 0) rows.space(grid, it) }
    }
    LengthsRow(
        "Size",
        WIDE_AND_HIGH,
        length(grid.size.x) { rows.size(grid, Point(it, grid.size.y)) },
        length(grid.size.y) { rows.size(grid, Point(grid.size.x, it)) },
    )
}

@Composable
private fun RowScope.CountField(count: Int, name: String, onSet: (Int) -> Unit) =
    NumberField(count.toDouble(), { onSet(it.roundToInt()) }, name, Modifier.weight(1f), limits = Limits(1.0, MOST_PADS), steppers = true)

private const val MOST_PADS = 100.0
