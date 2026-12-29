package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.BoardDrawing
import dittotrace.board.BoardItem
import dittotrace.board.BoardText
import dittotrace.board.Footprint
import dittotrace.board.Pad
import dittotrace.board.view.BoardTexts
import dittotrace.board.view.BoardView
import dittotrace.board.view.FootprintItem
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.geometry.Transform
import dittotrace.model.Table
import dittotrace.model.Uuid
import dittotrace.painting.BoardPainting
import dittotrace.painting.FlatMesh
import dittotrace.painting.Showing

/**
 * A footprint, ready to be looked at. Each pad, text and drawn thing of it is on the board as a footprint of its own, so that it can be
 * lit and chosen alone.
 */
internal class FootprintDrawing private constructor(val painting: BoardPainting, private val view: BoardView, private val ids: List<Uuid>) {
    val box: Box get() = view.box

    /** The triangles without the things [gone], with those that have the ids [chosen] lit. */
    fun triangles(chosen: Set<Uuid>, showing: Showing, gone: Set<Uuid> = emptySet()): FlatMesh = painting.triangles(
        showing,
        ids.indices.filterTo(HashSet()) {
            ids[it] in chosen
        },
        ids.indices.filterTo(HashSet()) { ids[it] in gone },
    )

    /** What is at [at] or up to [reach] away from it, the smallest first. */
    fun at(at: Point, reach: Int, showing: Showing): List<Uuid> =
        view.at(at, reach).filter { it !is FootprintItem && painting.draws(it, showing) }
            .sortedBy { it.box.area }.mapNotNull { ids.getOrNull(it.key.handle) }.distinct()

    companion object {
        fun of(footprint: Footprint): FootprintDrawing {
            val quiet = footprint.fields.map { it.copy(isVisible = false) }
            val bare = footprint.copy(
                transform = Transform(),
                fields = quiet,
                pads = emptyList(),
                drawings = emptyList(),
                zones = emptyList(),
                points = emptyList(),
                groups = emptyList(),
                constraints = emptyList(),
                models = emptyList(),
            )

            fun alone(part: Footprint) = part.copy(id = Uuid.random())
            val items = footprint.pads.map { it.id to alone(bare.copy(pads = listOf(it))) } +
                footprint.drawings.map { it.id to alone(bare.copy(drawings = listOf(it))) } +
                footprint.fields.withIndex().filter { it.value.isVisible }.map { (index, field) ->
                    field.text.id to alone(bare.copy(fields = quiet.mapIndexed { i, each -> if (i == index) field else each }))
                }
            val rest = alone(bare.copy(zones = footprint.zones, points = footprint.points))
            val view = BoardView(BoardTexts(Board(Table.of(items.map { it.second } + rest)), ComputerClock))
            return FootprintDrawing(BoardPainting(view), view, items.map { it.first })
        }
    }
}

/** All that can be chosen in a footprint: its pads, what is drawn, and the texts that are seen. */
internal val Footprint.things: List<BoardItem> get() = pads + drawings + fields.filter { it.isVisible }.map { it.text }

/** This with what [change] makes of the things that have the ids [chosen]. One that it makes nothing of stays. */
internal fun Footprint.mapped(chosen: Set<Uuid>, change: (BoardItem) -> BoardItem?): Footprint {
    fun <T : BoardItem> T.changed(): BoardItem = if (id in chosen) change(this) ?: this else this
    return copy(
        pads = pads.map { it.changed() as Pad },
        drawings = drawings.map { it.changed() as BoardDrawing },
        fields = fields.map { it.copy(text = it.text.changed() as BoardText) },
    )
}

/** This without the things that have the ids [chosen]. Its reference and value are only hidden, as every footprint has them. */
internal fun Footprint.without(chosen: Set<Uuid>): Footprint = copy(
    pads = pads.filter { it.id !in chosen },
    drawings = drawings.filter { it.id !in chosen },
    fields = fields.map { if (it.text.id in chosen) it.copy(isVisible = false) else it },
)

/** The box around the things that have the ids [chosen]. */
internal fun Footprint.boxOf(chosen: Set<Uuid>): Box {
    val part = copy(
        transform = Transform(),
        pads = pads.filter { it.id in chosen },
        drawings = drawings.filter { it.id in chosen },
        // Texts that are not seen would count too.
        fields = fields.filter { it.isVisible && it.text.id in chosen },
        zones = emptyList(),
        points = emptyList(),
    )
    return FootprintDrawing.of(part).box
}
