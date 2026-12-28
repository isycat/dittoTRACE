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

    fun board(): Board = checkNotNull(
        openBoard("a.kicad_pcb", ComputerClock) { path ->
            text.encodeToByteArray().takeIf {
                path ==
                    "a.kicad_pcb"
            }
        },
    ).board

    fun document(): DesignDocument {
        val project = Project.empty("Small").withNewBoard("Board")
        return DesignDocument(FilePath.of("/small.dittotrace"), project.withBoard(project.head.boards.single(), board()), untitled = false)
    }
}
