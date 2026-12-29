package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.ItemKey
import dittotrace.board.Nets
import dittotrace.board.Track
import dittotrace.board.TrackArc
import dittotrace.board.Via
import dittotrace.board.editing.piece
import dittotrace.board.files.writeBoard
import dittotrace.board.view.PadItem
import dittotrace.files.DesignBlockInfo
import dittotrace.files.writeDesignBlockInfo
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.geometry.Segment
import dittotrace.geometry.squaredDistanceTo
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.model.UuidPath
import dittotrace.schematic.Schematic
import dittotrace.schematic.SheetFile
import dittotrace.schematic.SheetPlace
import dittotrace.schematic.Symbol
import dittotrace.schematic.TopSheet
import dittotrace.schematic.editing.Fragment
import dittotrace.schematic.editing.PasteItems
import dittotrace.schematic.editing.PastedNumbers
import dittotrace.schematic.editing.copied
import dittotrace.schematic.files.saveSchematic

/**
 * What of a design becomes a block: a piece of a sheet and the piece of the board that belongs to it.
 *
 * @property lack why the block has no schematic, or null where it has one
 */
internal class BlockSource(private val sheet: Fragment?, private val board: Board?, val lack: String? = null) {
    /** The files of the block called [name], by their names. */
    fun files(name: String, about: String): Map<String, ByteArray> = buildMap {
        put("$name.json", writeDesignBlockInfo(DesignBlockInfo(description = about)))
        sheet?.let { putAll(sheetFiles(it, "$name.kicad_sch")) }
        board?.let { put("$name.kicad_pcb", writeBoard(it)) }
    }

    /** A schematic of its own with [piece] on its first sheet, which is the file at [path]. */
    private fun sheetFiles(piece: Fragment, path: String): Map<String, ByteArray> {
        val first = SheetFile(Uuid.random())
        val empty = Schematic(mapOf(path to first), listOf(TopSheet(first.id, path, "Sheet 1", "1")))
        val made = PasteItems(path, piece, Point.ZERO, Uuid.random(), PastedNumbers.KEEP).applyTo(empty)
        return (made as? Outcome.Done)?.design?.let(::saveSchematic).orEmpty()
    }

    companion object {
        /** From what is [chosen] on the board that is [open]. */
        fun ofBoard(open: OpenBoard, chosen: Set<Int>): BlockSource {
            val board = open.view.board
            val schematic = open.project.loadSchematic()
            val keys = chosen.mapNotNull { (board.items.find(it) as? Footprint)?.origin?.path }.mapNotNull { schematic?.keyOf(it) }
            val places = keys.map { it.sheet }.distinct()
            val place = schematic?.hierarchy?.places?.find { it.path == places.singleOrNull() }
            val units = keys.map { schematic?.unitsOf(it).orEmpty() }
            val parts = units.flatMap { it[place?.file].orEmpty() }.toSet()
            val isWhole = place != null && units.all { it.size == 1 }
            return BlockSource(
                if (isWhole) schematic.pieceAt(place, parts) else null,
                open.pieceOf(chosen),
                when {
                    isWhole -> null
                    places.isEmpty() -> "None of the parts is on the schematic, so the block has only the board"
                    else -> "The parts are on several sheets, so the block has only the board"
                },
            )
        }

        /** From what is [chosen] on the sheet at [place], with the parts that [open] has of it. */
        fun ofSheet(schematic: Schematic, place: SheetPlace, chosen: Set<Int>, open: OpenBoard?): BlockSource {
            val file = schematic.fileAt(place) ?: return BlockSource(null, null)
            val paths = chosen.mapNotNullTo(HashSet()) { handle ->
                (file.items.find(handle) as? Symbol)?.let { UuidPath(place.path.steps.drop(1)) + it.id }
            }
            val parts = HashSet<Int>()
            open?.view?.board?.items?.forEach { handle, item -> if (item is Footprint && item.origin.path in paths) parts += handle }
            return BlockSource(schematic.pieceAt(place, chosen), if (parts.isEmpty()) null else open?.pieceOf(parts))
        }

        private fun Schematic.pieceAt(place: SheetPlace, chosen: Set<Int>): Fragment? {
            val file = fileAt(place) ?: return null
            return copied(place, SheetWiring(file).with(chosen))
        }

        /** The board with only what is [chosen], and with the tracks between the parts where those alone are chosen. */
        private fun OpenBoard.pieceOf(chosen: Set<Int>): Board {
            val board = view.board
            val parts = chosen.mapNotNull { board.items.find(it) as? Footprint }
            val hasTracks = chosen.any { board.items.find(it)?.isTrackOrVia == true }
            val all = if (hasTracks || parts.size < 2) chosen else chosen + tracksBetween(chosen)
            return board.piece(all.mapNotNull { board.items.find(it)?.id })
        }

        /** The tracks and vias that lead from one of the [chosen] parts to another, within what is around them. */
        private fun OpenBoard.tracksBetween(chosen: Set<Int>): Set<Int> {
            val pads = chosen.flatMap { copperOf(it) }.filter { it is PadItem && it.net != Nets.NONE }
                .groupBy({ it.net }, { it.box }).filterValues { it.size > 1 }
            val box = chosen.mapNotNull { view[ItemKey(it)]?.box }.fold(Box.EMPTY, Box::merged)
            val kept = HashMap<Int, Track>()
            view.board.items.forEach { handle, item ->
                if (item is Track && item.net in pads && view[ItemKey(handle)]?.box?.let { box.merged(it) } == box) kept[handle] = item
            }
            do {
                val byNet = kept.values.groupBy { it.net }
                val loose = kept.filterValues { track ->
                    listOf(track.start, track.end).any { end ->
                        pads.getValue(track.net).none { it.contains(end) } &&
                            byNet.getValue(track.net).none { it !== track && it.meets(end) }
                    }
                }.keys
                kept -= loose.toSet()
            } while (loose.isNotEmpty())
            val joints = kept.values.flatMap { listOf(it.start, it.end) }.toSet()
            val vias = HashSet<Int>()
            view.board.items.forEach { handle, item -> if (item is Via && item.net in pads && item.at in joints) vias += handle }
            return kept.keys + vias
        }

        /** Whether a track that ends at [end] is joined to this one, also where it only runs into its side. */
        private fun Track.meets(end: Point): Boolean {
            val away = when (this) {
                is TrackArc -> minOf(start.squaredDistanceTo(end), this.end.squaredDistanceTo(end))
                else -> Segment(start, this.end).squaredDistanceTo(end)
            }
            return away <= (width / 2).toLong() * (width / 2)
        }
    }
}
