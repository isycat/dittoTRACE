package dittotrace.app

import com.isycat.compose.ditto.BarFill
import com.isycat.compose.ditto.MenuItem
import dittotrace.board.Footprint
import dittotrace.geometry.Point
import dittotrace.schematic.Line
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CopyingTest {
    private val press = Pressing(adds = false, next = false)

    @AfterTest
    fun takeButtonsAway() {
        ActionButtons.fill = BarFill.Slick
    }

    @Test
    fun wiresGoFromOneDesignToAnother() {
        val first = sheet()
        first.sheetTools.run {
            take(SheetKind.WIRE)
            for (x in listOf(0, 4, 4)) press(Point(x * PITCH, 0), press)
            putAway()
        }
        look(first)
        first.sheetTools.copying.run {
            chooseAll()
            cut()
        }
        assertTrue(first.lines().isEmpty())
        val second = sheet()
        second.sheetTools.run {
            hover(Point(10 * PITCH, 10 * PITCH))
            key("Paste")
        }
        val line = second.lines().single()
        assertEquals(setOf(Point(8 * PITCH, 10 * PITCH), Point(12 * PITCH, 10 * PITCH)), setOf(line.start, line.end))
        assertEquals(1, second.sheetTools.choice.items.size)
    }

    @Test
    fun aPartIsPastedUnderANumberOfItsOwnAndHangsOnThePointer() {
        val document = SmallDesign.document()
        document.take(OpenBoard.of(document.project, checkNotNull(document.board)), document.project)
        document.side = DesignDocument.Side.BOARD
        val tools = document.tools
        val before = document.parts()
        val project = document.project
        assertTrue(tools.choice.pointAt(Point(SmallDesign.LEFT, SmallDesign.MIDDLE), REACH))
        tools.keyActions.single { it.title == "Copy" }.run()
        tools.hover(Point(0, 0))
        assertTrue(tools.menu(Point(5_000_000, 3_000_000)).isEmpty())
        ActionButtons.fill = BarFill.Clicky
        val menu = tools.menu(Point(5_000_000, 3_000_000)).filterIsInstance<MenuItem>()
        assertEquals(listOf("Paste", "Choose all"), menu.map { it.text })
        menu.first().onClick()
        assertTrue(tools.choice.isInHand)
        tools.press(Point(0, 0), press)
        val names = document.parts().map { it.reference }
        assertEquals(before.size + 1, names.size)
        assertEquals(1, (names - before.map { it.reference }.toSet()).size)
        assertFalse(tools.choice.isInHand)
        document.undo.undo()
        assertSame(project, document.project)
    }

    @Test
    fun whatIsCutComesBackAsItself() {
        val document = sheet()
        val tools = document.sheetTools
        tools.run {
            take(SheetKind.WIRE)
            for (x in listOf(0, 4, 4)) press(Point(x * PITCH, 0), press)
            putAway()
        }
        look(document)
        val id = document.lines().single().id
        tools.copying.run {
            chooseAll()
            cut()
        }
        look(document)
        tools.key("Paste")
        assertEquals(listOf(id), document.lines().map { it.id })
        look(document)
        tools.hover(Point(20 * PITCH, 20 * PITCH))
        tools.key("Paste")
        assertEquals(2, document.lines().map { it.id }.toSet().size)
    }

    private fun SheetTools.key(title: String) = keyActions.single { it.title == title }.run()

    private fun sheet() = DesignType.untitled().also(::look)

    private fun look(document: DesignDocument) {
        val open = OpenSchematic.of(document.project)!!
        document.sheets.nets = open
        document.sheets.read = open.sheet(open.placeShown(document.sheets)!!.path)
        document.sheets.trial = null
    }

    private fun DesignDocument.lines() = project.loadSchematic()!!.files.values.flatMap { it.items.items }.filterIsInstance<Line>()

    private fun DesignDocument.parts() =
        checkNotNull(openBoard).view.board.run { items.handles.asList().mapNotNull { items[it] as? Footprint } }

    private companion object {
        const val PITCH = 12_700
        const val REACH = 100_000
    }
}
