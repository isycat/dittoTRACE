package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.Zone
import dittotrace.board.ZoneFill
import dittotrace.board.edited
import dittotrace.geometry.Angle
import dittotrace.geometry.Point
import dittotrace.geometry.Polygon
import dittotrace.geometry.PolygonSet
import dittotrace.geometry.Polyline
import dittotrace.model.Layer
import dittotrace.model.LayerSet
import dittotrace.model.Uuid
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SeveralEditsTest {
    private val document = SmallDesign.document(SmallDesign.pair())
        .also { it.take(OpenBoard.of(it.project, checkNotNull(it.board)), it.project) }
    private val choice = document.tools.choice
    private val several = document.tools.several
    private val board: Board get() = checkNotNull(document.openBoard).view.board
    private val left = Point(SmallDesign.LEFT, SmallDesign.MIDDLE)
    private val right = Point(SmallDesign.RIGHT, SmallDesign.MIDDLE)
    private val parts get() = several.parts.values

    private fun chooseBoth() {
        choice.press(left, REACH)
        choice.press(right, REACH, adds = true)
        assertEquals(2, parts.size)
    }

    @Test
    fun aChangeGoesToAllThatAreChosenAsOneStep() {
        chooseBoth()
        several.turnTo(Angle.QUARTER)
        assertTrue(parts.all { it.transform.rotation == Angle.QUARTER })
        assertEquals(setOf(left, right), parts.mapTo(HashSet()) { it.at }, "Each turned around its own place")
        several.fit(false)
        assertTrue(parts.all { Footprint.Attribute.NOT_FITTED in it })
        document.tools.edits.flip()
        assertTrue(parts.all { it.isOnBack })
        several.bringTo(isBack = false)
        assertTrue(parts.none { it.isOnBack })
        document.undo.undo()
        document.undo.undo()
        document.undo.undo()
        document.undo.undo()
        assertTrue(!document.dirty)
    }

    @Test
    fun aGroupIsChosenAsOneAndASecondPressGoesIntoIt() {
        chooseBoth()
        assertNull(several.group)
        press("Group")
        assertNotNull(several.group)
        press("Group")
        assertEquals("They are a group already", choice.refusal)
        choice.press(Point(1_000_000, 1_000_000), REACH)
        choice.press(left, REACH)
        assertEquals(2, choice.items.size)
        choice.press(left, REACH)
        assertEquals(1, choice.items.size)
        choice.choose(choice.picker.together(choice.items.single()))
        press("Ungroup")
        assertNull(several.group)
        choice.press(left, REACH)
        assertEquals(1, choice.items.size)
    }

    private fun press(key: String) = document.tools.keyActions.single { it.title == key }.also { assertTrue(it.enabled()) }.run()

    @Test
    fun clicksChooseOnlyTheKindsThatAreOn() {
        val kinds = choice.picker.kinds
        kinds.set(ClickKind.PARTS, false)
        choice.press(left, REACH)
        assertTrue(choice.items.isEmpty())
        assertNotNull(kinds.panel(0))
        kinds.chooseEverything()
        choice.press(left, REACH)
        assertEquals(1, choice.items.size)
        document.tools.edits.lock(true)
        kinds.choosesLocked = false
        choice.press(left, REACH)
        assertTrue(choice.items.isEmpty())
    }

    private fun area(x: Int, priority: Int) = Zone(
        Uuid.random(),
        Polygon(Polyline(listOf(Point(x, 0), Point(x + SIZE, 0), Point(x + SIZE, SIZE), Point(x, SIZE)), closed = true)),
        LayerSet.of(Layer.FRONT_COPPER),
        net = checkNotNull(board.nets.find("/D+")),
        priority = priority,
    )

    @Test
    fun theOrderOfAreasIsWhichWins() {
        val areas = listOf(area(1_000_000, 2), area(30_000_000, 0))
        choice.keep("Areas", board.edited { areas.forEach { add(it) } })
        val handles = areas.map { board.handles.getValue(it.id) }
        choice.choose(setOf(handles[1]))
        val edits = document.tools.areas
        assertEquals(handles, edits.order.map { it.first })
        assertEquals(listOf("D+, by ", "D+, by "), edits.order.map { edits.nameOf(it.second) })
        edits.putInOrder(handles.reversed())
        assertEquals(handles.reversed(), edits.order.map { it.first })
        edits.change("Change layers") { it.copy(layers = LayerSet.of(Layer.BACK_COPPER)) }
        assertEquals(1, edits.order.size)
    }

    @Test
    fun aPressChoosesAnAreaOnlyByItsEdge() {
        val outline = area(30_000_000, 0)
        val corners = listOf(Point(0, 0), Point(SIZE, 0), Point(SIZE, SIZE), Point(0, SIZE)).map { it + Point(30_000_000, 0) }
        val copper = PolygonSet(mutableListOf(Polygon(Polyline(corners, closed = true))))
        val full = outline.copy(fills = mapOf(Layer.FRONT_COPPER to ZoneFill(copper)))
        choice.keep("Area", board.edited { add(full) })
        val handle = board.handles.getValue(full.id)
        val inside = Point(30_000_000 + SIZE / 2, SIZE / 2)
        choice.press(inside, REACH)
        assertTrue(choice.items.isEmpty())
        assertFalse(choice.pointAt(inside, REACH))
        assertEquals(1, choice.under(document, inside, REACH).size)
        choice.press(Point(30_000_000, SIZE / 2), REACH)
        assertEquals(setOf(handle), choice.items)
        assertTrue(choice.pointAt(inside, REACH))
    }

    @Test
    fun partsAreCalledByTheirReferences() {
        val names = listOf("C1", "C2", "R1", "SW4")
        assertEquals("2 capacitors", PartKind.inWords(names.take(2)))
        assertEquals("3 parts", PartKind.inWords(names.take(3)))
        assertEquals("1 switch", PartKind.inWords(names.takeLast(1)))
        assertEquals("2 switches", PartKind.SWITCH.many(2))
    }

    private companion object {
        const val REACH = 100_000
        const val SIZE = 8_000_000
    }
}
