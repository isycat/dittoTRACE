package dittotrace.app

import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuSetting
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.painting.BoardType
import kotlin.test.Test
import kotlin.test.assertEquals

class BoardSightTest {
    private val document = SmallDesign.document()
    private val sight = document.sight

    @Test
    fun theCopperThatIsWorkedOnIsNeverFainter() {
        assertEquals(40, sight.showing.strengthOf(Layer.BACK_COPPER))
        sight.layer = Layer.BACK_COPPER
        assertEquals(100, sight.showing.strengthOf(Layer.BACK_COPPER))
        // A change of something else keeps what was set.
        sight.change(sight.showing.with(BoardType.COURTYARDS, isShown = true))
        sight.layer = Layer.FRONT_COPPER
        assertEquals(40, sight.showing.strengthOf(Layer.BACK_COPPER))
    }

    @Test
    fun theMenuSetsHowStronglyThingsAreDrawn() {
        val menu = viewMenu(document)
        val dim = menu.indexOfFirst { (it as? MenuItem)?.text == "Dim what isn\u2019t selected" }
        assertEquals("Other side\u2019s copper", (menu[dim + 1] as MenuSetting).text)
        val lines = checkNotNull((menu.first() as MenuItem).submenu)()
        assertEquals(listOf("Signals", "Ground and power"), lines.filterIsInstance<MenuSetting>().map { it.text })
        val switches = lines.filterIsInstance<MenuItem>()
        assertEquals(listOf("All nets" to false, "Net groups\u2019 colours" to true), switches.map { it.text to it.checked })
    }

    @Test
    fun theMenuShowsAndHidesTypes() {
        fun types() = checkNotNull((viewMenu(document)[1] as MenuItem).submenu)().map { it as MenuItem }
        assertEquals("Objects", (viewMenu(document)[1] as MenuItem).text)
        val names = listOf("Tracks", "Vias", "Pads", "Copper areas", "Part outlines", "Part names", "Courtyards", "Drawings")
        assertEquals(names, types().map { it.text })
        assertEquals(listOf("Courtyards"), types().filter { it.checked != true }.map { it.text })
        types()[1].onClick()
        assertEquals(false, sight.showing.shows(BoardType.VIAS))
        assertEquals(listOf("Vias", "Courtyards"), types().filter { it.checked != true }.map { it.text })
    }

    @Test
    fun linesAreThoseOfWhatIsChosenOrRouted() {
        fun link(net: Int, a: Int, b: Int) = MissingLink(net, Point.ZERO, Point(1, 1), a, b)
        val links = listOf(link(1, 10, 11), link(2, 11, 12), link(3, 12, 13))
        assertEquals(listOf(1, 2), links.of(setOf(11), emptySet()).map { it.net })
        assertEquals(listOf(3), links.of(emptySet(), setOf(3)).map { it.net })
        assertEquals(emptyList(), links.of(emptySet(), emptySet()))
    }
}
