package dittotrace.app

import dittotrace.geometry.Point
import dittotrace.model.Uuid
import dittotrace.schematic.Label
import dittotrace.schematic.Line
import dittotrace.schematic.SchematicItem
import dittotrace.schematic.Spin
import dittotrace.schematic.editing.ChangeItems
import dittotrace.schematic.editing.TextKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NameSwapTest {
    private val document = DesignType.untitled()
    private val tools = document.sheetTools
    private val choice = tools.choice
    private val press = Pressing(adds = false, next = false)

    init {
        look()
        for ((y, name) in listOf(0 to "SD0", 10 to "SD3")) {
            draw(SheetKind.WIRE, listOf(at(0, y), at(20, y), at(20, y)))
            draw(SheetKind.NAME, listOf(at(4, y)))
            look()
            tools.names.write(name)
            look()
        }
        tools.putAway()
        choice.choose(emptySet())
    }

    @Test
    fun aNameCarriedOverAnotherTakesItsPlace() {
        val before = labels()
        val wires = lines()
        carry("SD0", over = "SD3")
        assertEquals("Swap with SD3", choice.swap?.says)
        assertEquals(setOf("SD0" to at(4, 10), "SD3" to at(4, 0)), places(), "shown before it is let go")
        tools.letGo(press)
        assertNull(choice.swap)
        look()
        assertEquals(setOf("SD0" to at(4, 10), "SD3" to at(4, 0)), places())
        assertEquals(wires, lines())
        assertEquals("SD0", (choice.chosen.single() as Label).text)
        assertEquals("Swap SD0 and SD3", document.undo.nextUndo?.name)
        document.undo.undo()
        look()
        assertEquals(before, labels())
    }

    @Test
    fun kindAndFieldsGoAlongAndTheSideStays() {
        change("SD0") { copy(content = content.copy(format = Spin.UP.applyTo(content.format))) }
        choice.choose(setOf(handle("SD3")))
        tools.names.change(TextKind.GLOBAL)
        look()
        val (side, fields) = label("SD3").run { spin to fields.size }
        carry("SD0", over = "SD3")
        tools.letGo(press)
        look()
        val (carried, other) = label("SD0") to label("SD3")
        assertEquals(Label.Kind.LOCAL to side, carried.kind to carried.spin)
        assertEquals(Label.Kind.GLOBAL to Spin.UP, other.kind to other.spin)
        assertEquals(at(4, 0), other.at)
        assertEquals(fields, other.fields.size)
    }

    @Test
    fun offTheNameItIsAMoveAgainAndEscapePutsAllBack() {
        val before = places()
        carry("SD0", over = "SD3")
        tools.carry(at(4, 20))
        assertNull(choice.swap)
        assertTrue("SD3" to at(4, 10) in places())
        assertTrue(places().none { it == "SD0" to at(4, 0) })
        tools.carry(middle("SD3"))
        assertNotNull(choice.swap)
        choice.putBack()
        look()
        assertEquals(before, places())
    }

    @Test
    fun aLockedNameStaysAndSaysSo() {
        change("SD3") { copy(isLocked = true) }
        val before = labels()
        carry("SD0", over = "SD3")
        val swap = assertNotNull(choice.swap)
        assertEquals("SD3 is locked", swap.says)
        assertNull(swap.places)
        assertEquals(before, labels())
        tools.letGo(press)
        look()
        assertEquals(before, labels())
    }

    @Test
    fun theSameNameOrMoreThanOneThingIsOnlyMoved() {
        choice.choose(setOf(handle("SD0"), handle("SD3")))
        tools.lift(middle("SD0"))
        tools.carry(middle("SD3"))
        assertNull(choice.swap)
        choice.putBack()
        change("SD3") { copy(content = content.copy(text = "SD0")) }
        val (first, second) = document.sheets.shown!!.view.run {
            file.items.handles.asList().filter { file.items[it] is Label }.map { box(it).center }
        }
        choice.choose(emptySet())
        tools.lift(first)
        tools.carry(second)
        assertNull(choice.swap)
    }

    @Test
    fun aPressOnANameTakesItAndOneOnTheWireTheWire() {
        val name = middle("SD0")
        val reach = 2 * (at(4, 0).y - name.y)
        assertEquals(handle("SD0"), choice.found(name, reach).first())
        assertTrue(choice.found(name, reach).size > 1, "the wire is near")
        val wire = choice.found(at(4, 0), reach).first()
        assertTrue(document.sheets.shown!!.view.file.items[wire] is Line)
    }

    private fun carry(name: String, over: String) {
        val to = middle(over)
        choice.choose(emptySet())
        assertTrue(tools.lift(middle(name)))
        tools.carry(to)
    }

    private fun change(name: String, how: Label.() -> Label) {
        choice.edit("Change") { ChangeItems(it, mapOf(handle(name) to label(name).how()), Uuid.random()) }
        look()
    }

    private fun items(): List<SchematicItem> = document.sheets.shown!!.view.file.items.items

    private fun labels() = items().filterIsInstance<Label>()

    private fun lines() = items().filterIsInstance<Line>()

    private fun places() = labels().map { it.text to it.at }.toSet()

    private fun label(name: String) = labels().single { it.text == name }

    private fun handle(name: String) = document.sheets.shown!!.view.file.items.run {
        handles.asList().first {
            (get(it) as? Label)?.text ==
                name
        }
    }

    private fun middle(name: String) = document.sheets.shown!!.view.box(handle(name)).center

    private fun draw(kind: SheetKind, points: List<Point>) {
        tools.take(kind)
        for (point in points) {
            tools.hover(point)
            tools.press(point, press)
        }
    }

    private fun look() {
        val open = OpenSchematic.of(document.project)!!
        document.sheets.nets = open
        document.sheets.read = open.sheet(open.placeShown(document.sheets)!!.path)
        document.sheets.trial = null
    }

    private fun at(x: Int, y: Int) = Point(x * PITCH, y * PITCH)
}
