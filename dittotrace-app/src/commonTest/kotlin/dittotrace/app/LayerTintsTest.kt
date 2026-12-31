package dittotrace.app

import dittotrace.model.Layer
import dittotrace.painting.LayerColours
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LayerTintsTest {
    @Test
    fun colorsAreReadAsTheyWereWritten() {
        val colours = LayerColours().with(Layer.FRONT_COPPER, 0x00AB12).with(EVERY_COPPER[28], 0xE4A4C9)
        assertEquals(colours, LayerTints.read(LayerTints.written(colours)))
    }

    @Test
    fun whatIsNoColorIsLeftOut() {
        assertEquals(LayerColours(), LayerTints.read("F.Cu\nF.Cu red\nIn99.Cu 123456\n"))
    }

    @Test
    fun aBoardIsShownInTheChosenColors() {
        val tints = LayerTints()
        val sight = BoardSight(tints)
        tints.show(Layer.BACK_COPPER, 0x123456)
        sight.show(listOf(Layer.BACK_SILK), true)
        assertEquals(0x123456, sight.showing.colours[Layer.BACK_COPPER])
        tints.reset()
        assertTrue(sight.showing.colours.chosen.isEmpty())
    }
}
