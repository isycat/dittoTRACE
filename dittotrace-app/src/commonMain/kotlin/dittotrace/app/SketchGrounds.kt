package dittotrace.app

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import dittotrace.board.Board
import dittotrace.board.BoardItem
import dittotrace.board.BoardShape
import dittotrace.board.LayerItem
import dittotrace.board.constraints.asBoard
import dittotrace.board.constraints.madeOf
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye
import dittotrace.snapping.EvenGrid

/** The board of [document], to sketch on. */
internal class BoardGround(private val document: DesignDocument) : SketchGround {
    override val board: Board? get() = document.openBoard?.view?.board
    override val pixel: Double get() = document.sight.eye?.run { scale * units } ?: 0.0

    override val chosen: Set<Uuid>
        get() = document.tools.choice.items.mapNotNullTo(LinkedHashSet()) { board?.items?.find(it)?.id }

    override fun isSeen(item: BoardItem): Boolean = item !is LayerItem || item.layer !in document.sight.showing.hidden

    override fun free(at: Point): Point =
        document.openBoard?.view?.placeNear(at, pixel, document.sight.snaps, document.sight.snaps.evenGrid) ?: at

    override fun shapeOf(figure: Figure): BoardShape = NewThings(checkNotNull(document.openBoard), document.sight.layer, null).drawn(figure)

    override fun keep(name: String, board: Board, chosen: Set<Uuid>) {
        if (chosen.isEmpty()) return document.tools.choice.keep(name, board)
        document.keepNew(name, board)
        document.tools.choice.choose(chosen.mapNotNullTo(HashSet()) { document.openBoard?.view?.board?.handles?.get(it) })
    }

    override fun take(corners: List<Point>) = document.tools.putArea(corners)

    override val isFromBack: Boolean get() = document.sight.eye?.isFromBack == true

    override fun choose(ids: Set<Uuid>) = document.tools.choice.choose(ids.mapNotNullTo(LinkedHashSet()) { board?.handles?.get(it) })

    override fun refuse(why: String) {
        document.tools.choice.refusal = why
    }

    override fun forgive(why: String) {
        if (document.tools.choice.refusal == why) document.tools.choice.refusal = null
    }

    override fun putAway() = document.tools.putAway()
}

/** The footprint that [tools] change, to sketch on as if it were a board. */
internal class FootprintGround(private val tools: FootprintTools) : SketchGround {
    override val board: Board by derivedStateOf { tools.document.footprint.asBoard() }
    override val pixel: Double get() = (tools.sight.eye?.scale ?: 0.0) * FlatEye.BOARD_UNITS

    override val chosen: Set<Uuid> get() = tools.chosen

    override fun isSeen(item: BoardItem): Boolean = item !is LayerItem || item.layer !in tools.showing.hidden

    override fun free(at: Point): Point = EvenGrid(Point(tools.step, tools.step)).nearest(at)

    override fun shapeOf(figure: Figure): BoardShape = NewInFootprint.shape(figure)

    override fun keep(name: String, board: Board, chosen: Set<Uuid>) {
        tools.document.change(name, tools.document.footprint.madeOf(board))
        if (chosen.isNotEmpty()) tools.chosen = chosen
    }

    override fun take(corners: List<Point>) = Unit

    override fun choose(ids: Set<Uuid>) {
        tools.chosen = ids
    }

    override fun refuse(why: String) = Unit

    override fun putAway() = tools.putAway()
}
