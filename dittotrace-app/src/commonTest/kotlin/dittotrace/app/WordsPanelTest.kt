package dittotrace.app

import dittotrace.board.BoardText
import dittotrace.drawing.StyledText
import dittotrace.drawing.TextFormat
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.Uuid
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WordsPanelTest {
    private val text = BoardText(
        Uuid.random(),
        StyledText("ditto", TextFormat(Point(800_000, 1_000_000), thickness = 150_000)),
        Point.ZERO,
        Layer.FRONT_SILK,
    )

    @Test
    fun higherLettersStayAsWideAndAsBoldForTheirHeight() {
        val format = text.asHighAs(2_000_000).content.format
        assertEquals(Point(1_600_000, 2_000_000), format.size)
        assertEquals(300_000, format.thickness)
    }

    @Test
    fun aTextReadsFromTheSideItIsOn() {
        val back = text.movedTo(Layer.BACK_SILK) as BoardText
        assertEquals(Layer.BACK_SILK, back.layer)
        assertTrue(back.content.format.isMirrored)
        assertFalse((back.movedTo(Layer.FRONT_COPPER) as BoardText).content.format.isMirrored)
    }
}
