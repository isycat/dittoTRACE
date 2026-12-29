package dittotrace.painting

import dittotrace.board.Track
import dittotrace.board.files.readBoard
import dittotrace.board.view.BoardTexts
import dittotrace.board.view.BoardView
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

class BoardPaintingTest {
    private val board = readBoard(
        """(kicad_pcb (version 20240108) (generator "pcbnew") (layers (0 "F.Cu" signal) (31 "B.Cu" signal))
            (segment (start 10 10) (end 20 10) (width 0.25) (layer "F.Cu") (net 0))
            (segment (start 10 20) (end 30 20) (width 0.25) (layer "F.Cu") (net 0))
            (via (at 20 10) (size 0.8) (drill 0.4) (layers "F.Cu" "B.Cu") (net 0)))
        """.encodeToByteArray(),
    ).value
    private val view = BoardView(BoardTexts(board, NoSurroundings))
    private val painting = BoardPainting(view).ready()

    @Test
    fun afterAnEditOnlyWhatChangedDiffers() {
        var gone = -1
        board.items.forEach { handle, item -> if (item is Track) gone = handle }
        val later = view.of(board.edited { remove(gone) })
        val after = BoardPainting(later, painting).triangles(Showing())
        assertContentEquals(painting.triangles(Showing(), gone = setOf(gone)), after)
        assertTrue(after.size < painting.triangles(Showing()).size)
    }
}
