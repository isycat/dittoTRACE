package dittotrace.app

import dittotrace.geometry.Point
import dittotrace.model.LibraryId
import dittotrace.model.UuidPath
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.NoConnect
import dittotrace.schematic.Symbol
import dittotrace.schematic.checks.Check
import dittotrace.schematic.files.writeSymbolLibrary
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import toolkit.files.systemFiles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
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
        assertEquals("Pin 1 not connected", inPlace(problem, pin.pin))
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
    fun partsAreComparedWithTheLibrariesThatThereAre() = runTest {
        val directory = systemFiles.temporaryDirectory("parts")
        val file = directory.resolve("power.kicad_sym")
        val ground = PowerSymbols.of("GND")
        val part = ground.copy(id = LibraryId("power", "Part"), power = null)
        val other = part.copy(id = LibraryId("power", "Other"))
        suspend fun faultsAgainst(vararg symbols: LibrarySymbol): List<Check> {
            systemFiles.write(file, writeSymbolLibrary(symbols.asList()))
            document.shelf.look()
            document.shelf.take(document.project)
            problems.look(look())
            return problems.found.map { it.check }.filter { it == Check.LIBRARY_SYMBOL_MISSING || it == Check.LIBRARY_SYMBOL_DIFFERS }
        }
        try {
            faultsAgainst(part)
            assertNull(document.shelf.add(file))
            document.shelf.take(document.project)
            place(document.shelf.newest, part.id)
            assertEquals(emptyList(), faultsAgainst(part, other))
            assertEquals(listOf(Check.LIBRARY_SYMBOL_DIFFERS), faultsAgainst(part.copy(keywords = "new"), other))
            assertEquals(listOf(Check.LIBRARY_SYMBOL_MISSING), faultsAgainst(other))
            tools.take(SheetKind.POWER)
            tools.power = "GND"
            tools.press(at(20, 4), press)
            tools.putAway()
            assertEquals(listOf(Check.LIBRARY_SYMBOL_MISSING), faultsAgainst(part, other))
            assertEquals(listOf(Check.LIBRARY_SYMBOL_DIFFERS), faultsAgainst(part, other, ground))
            val known = document.shelf.known
            document.shelf.take(document.project)
            assertSame(known, document.shelf.known)
        } finally {
            systemFiles.delete(file)
            systemFiles.delete(directory)
        }
        document.shelf.look()
        document.shelf.take(document.project)
        problems.look(look())
        assertNull(problems.found.find { it.check == Check.LIBRARY_SYMBOL_DIFFERS || it.check == Check.LIBRARY_SYMBOL_MISSING })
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
        // A next drag can be looked at while the look at the last one still goes on.
        repeat(ROUNDS) {
            coroutineScope { repeat(AT_ONCE) { launch { joins.look(assertNotNull(joins.drag)) } } }
            assertEquals(setOf("GND", "+3V3"), joins.joined?.nets?.toSet())
        }
        joins.takeBack()
        assertNull(joins.joined)
        val symbols = look().schematic.run { fileAt(hierarchy.places.first())!! }.items.items.filterIsInstance<Symbol>()
        assertEquals(1, symbols.count { it.at == at(4, 4) })
    }

    @Test
    fun manyPartsOfAKindAreInARowOfTheirOwn() {
        val sheet = UuidPath(emptyList())
        val parts = listOf("C1", "C2", "C3", "C4", "R1", "U1").map { SheetPart(PartKey(sheet, it.hashCode()), it, "") }
        assertEquals(listOf("R1", "U1", "Capacitors"), partRows(sheet, parts, 1, Folding(emptySet(), isByType = true)).map { it.name })
        assertEquals(7, partRows(sheet, parts, 1, Folding(setOf(PartGroup(sheet, "Capacitors")), isByType = true)).size)
        assertEquals(parts.map { it.reference }, partRows(sheet, parts, 1, Folding(emptySet(), isByType = false)).map { it.name })
    }

    private fun placeAPart() {
        look()
        val lamp = PowerSymbols.of("Lamp").run {
            copy(power = null, fields = fields.map { if (it.text.startsWith("#")) it.withText("H") else it })
        }
        place(PartLibraries(mapOf(lamp.id to lamp), emptyMap()), lamp.id)
    }

    private fun place(libraries: PartLibraries, part: LibraryId) {
        tools.take(SheetKind.PART)
        tools.adder.libraries = libraries
        tools.adder.choose(part)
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

    private companion object {
        const val ROUNDS = 20
        const val AT_ONCE = 8
    }
}
