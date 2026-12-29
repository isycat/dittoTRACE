package dittotrace.app

import com.isycat.compose.ditto.MenuItem
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.nets.NetPattern
import dittotrace.project.withSchematic
import dittotrace.schematic.Drawing
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Label
import dittotrace.schematic.Line
import dittotrace.schematic.SchematicItem
import dittotrace.schematic.Sheet
import dittotrace.schematic.Symbol
import dittotrace.schematic.connectionPoints
import dittotrace.schematic.editing.TextKind
import dittotrace.schematic.view.Drawn
import dittotrace.schematic.view.Layer
import dittotrace.schematic.view.drawn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SheetToolsTest {
    private val document = DesignType.untitled()
    private val tools = document.sheetTools
    private val press = Pressing(adds = false, next = false)

    init {
        look()
    }

    @Test
    fun aWireTurnsOnceAndEndsWhereItCanJoin() {
        draw(SheetKind.WIRE, listOf(at(0, 0), at(10, 0), at(10, 0)))
        draw(SheetKind.WIRE, listOf(at(0, 4), at(6, 0)))
        val lines = items().filterIsInstance<Line>()
        assertTrue(lines.all { it.start.x == it.end.x || it.start.y == it.end.y })
        assertTrue(lines.any { at(6, 0) in listOf(it.start, it.end) })
        assertNotNull(tools.pen).let { assertTrue(it.points.isEmpty()) }
    }

    @Test
    fun aWireEndsAtThePinOfAPart() {
        val parts = DittoParts.libraries
        tools.take(SheetKind.PART)
        tools.adder.libraries = parts
        tools.adder.choose(parts.search("resistor").first().id)
        tools.adder.start()
        tools.press(at(20, 20), press)
        tools.putAway()
        look()
        val view = document.sheets.shown!!.view
        val pin = view.file.connectionPoints(items().filterIsInstance<Symbol>().single()).first()
        draw(SheetKind.WIRE, listOf(at(0, 0), pin))
        assertTrue(assertNotNull(tools.pen).points.isEmpty())
        assertTrue(items().filterIsInstance<Line>().any { pin in listOf(it.start, it.end) })
    }

    @Test
    fun aRightPressNeverStopsATool() {
        tools.take(SheetKind.WIRE)
        assertEquals(listOf("Stop"), tools.menu(at(0, 0)).filterIsInstance<MenuItem>().map { it.text })
        tools.press(at(0, 0), press)
        tools.press(at(4, 0), press)
        val menu = tools.menu(at(4, 0)).filterIsInstance<MenuItem>()
        assertEquals(listOf("Finish", "Stop"), menu.map { it.text })
        menu.first().onClick()
        assertEquals(1, saved().filterIsInstance<Line>().size)
        assertNotNull(tools.pen)
    }

    @Test
    fun rectanglesAndCirclesAreDrawnFromTwoPlaces() {
        draw(SheetKind.RECTANGLE, listOf(at(0, 0), at(4, 2)))
        draw(SheetKind.CIRCLE, listOf(at(9, 0), at(12, 0)))
        val figures = saved().filterIsInstance<Drawing>().map { it.graphic.figure }
        assertEquals(setOf(Figure.Rectangle(at(0, 0), at(4, 2)), Figure.Circle(at(9, 0), at(12, 0))), figures.toSet())
        assertEquals("Circle", tools.bar().flatten().single { it.name == "Draw" }.family.last { it.on }.name)
    }

    @Test
    fun netsAreChosenByTheirNames() {
        draw(SheetKind.WIRE, listOf(at(0, 0), at(4, 0), at(4, 0)))
        draw(SheetKind.NAME, listOf(at(0, 0)))
        draw(SheetKind.WIRE, listOf(at(0, 9), at(4, 9), at(4, 9)))
        look()
        val open = document.sheets.nets!!
        document.sheets.chooseNets(open, setOf(open.netNames.single { it.endsWith("NET1") }))
        assertEquals(setOf(Line::class, Label::class), tools.choice.chosen.map { it::class }.toSet())
        assertEquals(2, tools.choice.items.size)
    }

    @Test
    fun sheetsAreRenamedInTheirList() {
        draw(SheetKind.SHEET, listOf(at(0, 0), at(20, 20)))
        look()
        val place = document.sheets.nets!!.schematic.hierarchy.places.last()
        tools.rows.name(place.path, "Power")
        assertEquals("Power", saved().filterIsInstance<Sheet>().single().name)
        document.undo.undo()
        assertEquals(place.name, saved().filterIsInstance<Sheet>().single().name)
    }

    @Test
    fun netGroupsGoAlongWithTheNameOfASheet() {
        draw(SheetKind.SHEET, listOf(at(0, 0), at(20, 20)))
        look()
        val path = document.sheets.nets!!.schematic.hierarchy.places.last().path
        tools.rows.name(path, "Power")
        val names = listOf("/Power/VIN", "/Power/*", "/Powerful", "VIN")
        val schematic = document.project.loadSchematic()!!
        val classes = schematic.settings.netClasses.copy(patterns = names.map { NetPattern(it, "Wide") })
        val before = document.project.withSchematic(schematic.withSettings(schematic.settings.copy(netClasses = classes)))
        document.change("Groups", before)
        look()
        tools.rows.name(path, "In/Out")
        assertEquals(listOf("/In{slash}Out/VIN", "/In{slash}Out/*", "/Powerful", "VIN"), groupedNets())
        document.undo.undo()
        assertEquals(names, groupedNets())
        look()
        tools.choice.choose(setOf(handle<Sheet>()))
        tools.names.write("Input")
        assertEquals(listOf("/Input/VIN", "/Input/*", "/Powerful", "VIN"), groupedNets())
    }

    private fun groupedNets() = document.project.loadSchematic()!!.settings.netClasses.patterns.map { it.pattern }

    @Test
    fun wiresFollowASymbolThatIsCarried() {
        draw(SheetKind.POWER, listOf(at(4, 4)))
        draw(SheetKind.WIRE, listOf(at(4, 4), at(4, 10), at(4, 10)))
        tools.putAway()
        tools.choice.choose(setOf(handle<Symbol>()))
        assertTrue(tools.lift(at(4, 4)))
        tools.carry(at(8, 5))
        assertEquals(at(8, 5), items().filterIsInstance<Symbol>().single().at)
        tools.letGo(press)
        assertEquals(at(8, 5), saved().filterIsInstance<Symbol>().single().at)
        assertTrue(saved().filterIsInstance<Line>().any { at(8, 5) in listOf(it.start, it.end) })
        document.undo.undo()
        assertEquals(at(4, 4), saved().filterIsInstance<Symbol>().single().at)
    }

    @Test
    fun aNewNameIsChosenAndCanBeWrittenAndReachFurther() {
        draw(SheetKind.NAME, listOf(at(3, 3)))
        assertEquals("NET1", tools.names.words)
        tools.names.write("CLK")
        tools.names.change(TextKind.GLOBAL)
        val label = saved().filterIsInstance<Label>().single()
        assertEquals("CLK", label.text)
        assertEquals(Label.Kind.GLOBAL, label.kind)
    }

    @Test
    fun aSheetHasAFileOfItsOwnAndPinsForItsNames() {
        draw(SheetKind.SHEET, listOf(at(0, 0), at(20, 16)))
        assertEquals("Sheet 2", tools.names.words)
        tools.edits.enter()
        look()
        draw(SheetKind.NAME_ABOVE, listOf(at(3, 3)))
        document.sheets.path = null
        look()
        draw(SheetKind.SHEET_PIN, listOf(at(20, 5)))
        assertEquals("NET1", saved().filterIsInstance<Sheet>().single().pins.single().name)
        assertEquals(listOf("1", "2"), document.project.loadSchematic()!!.hierarchy.places.map { it.page })
        tools.putAway()
        tools.choice.choose(setOf(handle<Sheet>()))
        tools.names.namePin(tools.names.sheetPins.single(), "CLK")
        assertEquals(listOf("CLK"), saved().filterIsInstance<Sheet>().single().pins.map { it.name })
        tools.names.removePin(tools.names.sheetPins.single())
        assertTrue(saved().filterIsInstance<Sheet>().single().pins.isEmpty())
    }

    @Test
    fun whatIsInAGroupIsChosenWithIt() {
        draw(SheetKind.NAME, listOf(at(0, 0)))
        draw(SheetKind.TEXT, listOf(at(0, 10)))
        draw(SheetKind.NOT_CONNECTED, listOf(at(0, 20)))
        val all = HashSet<Int>()
        document.sheets.shown!!.view.file.items.forEach { handle, _ -> all += handle }
        tools.choice.choose(all)
        tools.order.group()
        tools.choice.choose(setOf(all.first()))
        assertEquals(all.size + 1, tools.choice.items.size)
        assertEquals(1, tools.order.groups.size)
    }

    @Test
    fun powerSymbolsJoinTheirNet() {
        draw(SheetKind.POWER, listOf(at(4, 4)))
        assertIs<Symbol>(saved().single())
        look()
        assertEquals(setOf("GND"), document.sheets.netsOf(handle<Symbol>()))
        assertEquals("GND", tools.names.nameFor(at(4, 4)))
    }

    @Test
    fun aPartHangsOnThePointerUntilItIsPlacedAndThenTheNext() {
        val lamp = PowerSymbols.of("Lamp").run {
            copy(power = null, fields = fields.map { if (it.kind == FieldKind.REFERENCE) it.withText("H") else it })
        }
        tools.take(SheetKind.PART)
        tools.adder.libraries = PartLibraries(mapOf(lamp.id to lamp), emptyMap())
        assertEquals(listOf(lamp.id), tools.adder.libraries!!.search("lam").map { it.id })
        tools.adder.choose(lamp.id)
        assertEquals("H1", tools.adder.shownName)
        tools.adder.start()
        tools.hover(at(4, 4))
        assertEquals(1, items().size)
        assertTrue(saved().isEmpty())
        tools.press(at(5, 5), press)
        assertEquals("H2", tools.adder.shownName)
        tools.hover(at(9, 9))
        assertEquals(2, items().size)
        tools.putAway()
        assertEquals(1, items().size)
        assertEquals(at(5, 5), saved().filterIsInstance<Symbol>().single().at)
    }

    @Test
    fun newNumbersShowOnTheSheetAtOnceAndAfterItIsReadAgain() {
        val lamp = PowerSymbols.of("Lamp").run {
            copy(power = null, fields = fields.map { if (it.kind == FieldKind.REFERENCE) it.withText("H").copy(isVisible = true) else it })
        }
        tools.take(SheetKind.PART)
        tools.adder.libraries = PartLibraries(mapOf(lamp.id to lamp), emptyMap())
        tools.adder.choose(lamp.id)
        tools.adder.start()
        for (place in listOf(at(40, 4), at(20, 4), at(4, 4))) {
            tools.hover(place)
            tools.press(place, press)
        }
        tools.putAway()
        assertEquals(mapOf(40 to "H1", 20 to "H2", 4 to "H3"), drawnNames())
        document.sheets.shown!!.painting.triangles()
        tools.names.number(again = true)
        val new = mapOf(4 to "H1", 20 to "H2", 40 to "H3")
        assertEquals(new, drawnNames())
        val atOnce = document.sheets.shown!!.painting.triangles().corners()
        look()
        assertEquals(new, drawnNames())
        assertEquals(document.sheets.shown!!.painting.triangles().corners().size, atOnce.size)
    }

    /** What the sheet in the view draws as the name of the part at each place, by how far right it is. */
    private fun drawnNames(): Map<Int, String> {
        val view = document.sheets.shown!!.view
        val names = HashMap<Int, String>()
        view.file.items.forEach { handle, item ->
            val name = view.drawn(handle).filterIsInstance<Drawn.Text>().find { it.layer == Layer.REFERENCE }
            if (item is Symbol && name != null) names[item.at.x / PITCH] = name.text
        }
        return names
    }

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

    private fun items(): List<SchematicItem> = document.sheets.shown!!.view.file.items.items

    private fun saved(): List<SchematicItem> =
        document.project.loadSchematic()!!.run { fileAt(hierarchy[document.sheets.shown!!.view.path]!!)!!.items.items }

    private inline fun <reified T> handle(): Int {
        var found = -1
        document.sheets.shown!!.view.file.items.forEach { handle, item -> if (item is T) found = handle }
        return found
    }

    private fun at(x: Int, y: Int) = Point(x * PITCH, y * PITCH)
}
