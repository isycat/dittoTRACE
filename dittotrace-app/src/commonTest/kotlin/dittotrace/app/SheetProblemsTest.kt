package dittotrace.app

import dittotrace.geometry.Point
import dittotrace.model.UuidPath
import dittotrace.schematic.NoConnect
import dittotrace.schematic.Symbol
import dittotrace.schematic.checks.Check
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SheetProblemsTest {
    private val document = DesignType.untitled()
    private val tools = document.sheetTools
    private val problems = document.sheetProblems
    private val press = Pressing(adds = false, next = false)

    @Test
    fun aFreePinIsFoundAndCanBeMarkedAsUnused() = runTest {
        placeAPart()
        val problem = assertNotNull(find(Check.PIN_NOT_CONNECTED))
        val pin = look().schematic.involvedIn(problem).single()
        assertEquals("H1 pin 1, Lamp", pin.words)
        assertEquals("Pin 1 goes nowhere", inPlace(problem, pin.pin))
        problems.choose(problem)
        problems.markUnused()
        assertTrue(look().schematic.run { fileAt(hierarchy.places.first())!!.items.items.any { it is NoConnect } })
        assertNull(find(Check.PIN_NOT_CONNECTED))
    }

    @Test
    fun anAllowedProblemIsNotToldAgainUntilNoneIsAllowed() = runTest {
        placeAPart()
        problems.choose(find(Check.PIN_NOT_CONNECTED))
        problems.allow()
        assertNull(find(Check.PIN_NOT_CONNECTED))
        problems.allowNone()
        assertNotNull(find(Check.PIN_NOT_CONNECTED))
    }

    @Test
    fun aDragThatJoinsNetsAsksAndCanBePutBack() = runTest {
        look()
        for ((net, x) in listOf("GND" to 4, "+3V3" to 20)) {
            tools.take(SheetKind.POWER)
            tools.power = net
            for (y in listOf(4, 20)) tools.press(at(x, y), press)
        }
        tools.putAway()
        look()
        val shown = document.sheets.shown!!
        var handle = -1
        shown.view.file.items.forEach { one, item -> if (item is Symbol && item.at == at(4, 4)) handle = one }
        tools.choice.choose(setOf(handle))
        assertTrue(tools.lift(at(4, 4)))
        tools.carry(at(20, 4))
        tools.letGo(press)
        val joins = document.sheetJoins
        joins.look(assertNotNull(joins.drag))
        assertEquals(setOf("GND", "+3V3"), joins.joined?.nets?.toSet())
        joins.putBack()
        assertNull(joins.joined)
        val symbols = look().schematic.run { fileAt(hierarchy.places.first())!! }.items.items.filterIsInstance<Symbol>()
        assertEquals(1, symbols.count { it.at == at(4, 4) })
    }

    @Test
    fun manyPartsOfAKindAreInARowOfTheirOwn() {
        val sheet = UuidPath(emptyList())
        val parts = listOf("C1", "C2", "C3", "C4", "R1", "U1").map { SheetPart(PartKey(sheet, it.hashCode()), it, "") }
        assertEquals(listOf("R1", "U1", "Capacitors"), partRows(sheet, parts, 1, emptySet()).map { it.name })
        assertEquals(7, partRows(sheet, parts, 1, setOf(PartGroup(sheet, "Capacitors"))).size)
    }

    private fun placeAPart() {
        look()
        val lamp = PowerSymbols.of("Lamp").run {
            copy(power = null, fields = fields.map { if (it.text.startsWith("#")) it.withText("H") else it })
        }
        tools.take(SheetKind.PART)
        tools.adder.libraries = PartLibraries(mapOf(lamp.id to lamp), emptyMap())
        tools.adder.choose(lamp.id)
        tools.adder.start()
        tools.press(at(4, 4), press)
        tools.putAway()
    }

    private suspend fun find(check: Check) = problems.run {
        look(look())
        found.find { it.check == check }
    }

    private fun look(): OpenSchematic {
        val open = OpenSchematic.of(document.project)!!
        document.sheets.nets = open
        document.sheets.read = open.sheet(open.placeShown(document.sheets)!!.path)
        document.sheets.trial = null
        return open
    }

    private fun at(x: Int, y: Int) = Point(x * PITCH, y * PITCH)
}
