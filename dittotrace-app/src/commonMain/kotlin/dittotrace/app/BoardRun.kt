package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.Nets
import dittotrace.board.Via
import dittotrace.board.Zone
import dittotrace.board.checks.BoardReport
import dittotrace.board.checks.BoardSurroundings
import dittotrace.board.edited
import dittotrace.board.files.readBoard
import dittotrace.board.files.writeBoard
import dittotrace.board.withCopperOf
import dittotrace.project.Project
import dittotrace.project.withBoard
import dittotrace.work.Progress
import dittotrace.work.StopSign

/**
 * Fills the copper areas of [open] without holding up the window, or gives null where that is done already. A page has one thread, so
 * there it is done beside it.
 */
internal expect suspend fun fillBeside(open: OpenBoard, stop: StopSign, progress: Progress): OpenBoard?

/** Checks [open] against [around] without holding up the window, going on from the report [before] where there is one. */
internal expect suspend fun checkBeside(
    open: OpenBoard,
    around: BoardSurroundings,
    before: BoardReport?,
    stop: StopSign,
    progress: Progress,
): BoardReport

/** Checks [open] against [around] in the thread that asks. */
internal fun checkHere(open: OpenBoard, around: BoardSurroundings, before: BoardReport?, stop: StopSign, progress: Progress): BoardReport =
    before?.after(open.rules, stop, progress, around) ?: BoardReport.of(open.rules, around, stop, progress)

/**
 * What goes to and fro between a page and the worker that fills and checks boards for it. The board goes as a file of KiCad beside the
 * design, as that keeps the ids of all things, by which the two know what is meant.
 */
internal object BoardWire {
    /** [open] as the bytes that a worker is given: how many the design has, the design, and the board. */
    fun order(open: OpenBoard): ByteArray {
        val design = open.project.toFile()
        val size = ByteArray(Int.SIZE_BYTES) { (design.size shr Byte.SIZE_BITS * it).toByte() }
        return size + design + writeBoard(open.view.board)
    }

    /** The board that lies in the design under [file], as [order] has it. */
    fun readOrder(file: String, order: ByteArray): OpenBoard {
        val size = (0 until Int.SIZE_BYTES).sumOf { order[it].toUByte().toInt() shl Byte.SIZE_BITS * it }
        val end = Int.SIZE_BYTES + size
        val project = Project.read(order.copyOfRange(Int.SIZE_BYTES, end))
        val board = checkNotNull(project.head.board(file))
        // Copper that is not right yet is needed as well, as teardrops are of it.
        return OpenBoard.of(project.withBoard(board, readBoard(order.copyOfRange(end, order.size)).value), board)
    }

    /** What filling has changed on [board]. */
    fun copper(board: Board): ByteArray = writeBoard(
        board.edited {
            board.items.forEach { handle, item ->
                val hasCopper = item is Zone || item is Via || (item is Footprint && item.pads.any { it.zoneLayers != null })
                if (!hasCopper) remove(handle)
            }
        },
    )

    /** [open] with the [copper] that a worker gave. */
    fun readCopper(open: OpenBoard, copper: ByteArray): OpenBoard {
        val board = open.view.board
        val poured = readBoard(copper).value
        val teardrops = poured.all<Zone>().filter { it.teardrop != null && it.id !in board.handles }.toList()
        val filled = board.withCopperOf(poured).edited {
            for (teardrop in teardrops) add(teardrop.copy(net = board.nets.find(poured.nets.name(teardrop.net)) ?: Nets.NONE))
        }
        return open.filledAs(filled)
    }
}
