package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.project.openBoard
import dittotrace.project.Project
import dittotrace.project.withBoard
import dittotrace.project.withNewBoard
import toolkit.files.FilePath

/** A design with one board of 40 by 20 mm: two pads of the net A with 20 mm between them, and one of B halfway. */
internal object SmallDesign {
    const val LEFT = 10_000_000
    const val RIGHT = 30_000_000
    const val MIDDLE = 10_000_000

    private fun pad(name: String, x: Int, net: Int, netName: String) = """(footprint "$name" (layer "F.Cu") (uuid "$ID$net$x")
        (at $x 10) (pad "1" smd rect (at 0 0) (size 1 1) (layers "F.Cu") (net $net "$netName") (uuid "$ID${net + 5}$x")))"""

    private const val ID = "11111111-1111-4111-8111-111111111"
    private val text = """(kicad_pcb (version 20241229) (generator "pcbnew") (general (thickness 1.6)) (paper "A4")
        (layers (0 "F.Cu" signal) (2 "B.Cu" signal) (25 "Edge.Cuts" user)) (setup (pad_to_mask_clearance 0))
        (net 0 "") (net 1 "/A") (net 2 "/B")
        ${pad("J1", 10, 1, "/A")} ${pad("J2", 30, 1, "/A")} ${pad("J3", 20, 2, "/B")}
        (gr_rect (start 0 0) (end 40 20) (stroke (width 0.1) (type default)) (fill none) (layer "Edge.Cuts") (uuid "${ID}999"))
    )"""

    /** Two parts 20 mm apart, whose pads 1 mm from each other are of the pair D+ and D-. */
    private val pairText = """(kicad_pcb (version 20241229) (generator "pcbnew") (general (thickness 1.6)) (paper "A4")
        (layers (0 "F.Cu" signal) (2 "B.Cu" signal) (25 "Edge.Cuts" user)) (setup (pad_to_mask_clearance 0))
        (net 0 "") (net 1 "/D+") (net 2 "/D-") ${twoPads("J1", 10)} ${twoPads("J2", 30)}
        (gr_rect (start 0 0) (end 40 20) (stroke (width 0.1) (type default)) (fill none) (layer "Edge.Cuts") (uuid "${ID}999"))
    )"""

    private fun twoPads(name: String, x: Int) = """(footprint "$name" (layer "F.Cu") (uuid "${ID}0$x") (at $x 10)
        (pad "1" smd rect (at 0 0) (size 0.4 0.4) (layers "F.Cu") (net 1 "/D+") (uuid "${ID}1$x"))
        (pad "2" smd rect (at 0 1) (size 0.4 0.4) (layers "F.Cu") (net 2 "/D-") (uuid "${ID}2$x")))"""

    fun pair(): Board = board(pairText)

    fun board(text: String = this.text): Board = checkNotNull(
        openBoard("a.kicad_pcb", ComputerClock) { path ->
            text.encodeToByteArray().takeIf {
                path ==
                    "a.kicad_pcb"
            }
        },
    ).board

    fun document(board: Board = board()): DesignDocument {
        val project = Project.empty("Small").withNewBoard("Board")
        return DesignDocument(FilePath.of("/small.dittotrace"), project.withBoard(project.head.boards.single(), board), untitled = false)
    }
}
