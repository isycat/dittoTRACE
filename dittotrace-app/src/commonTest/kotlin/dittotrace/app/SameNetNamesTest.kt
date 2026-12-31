package dittotrace.app

import dittotrace.board.Footprint
import dittotrace.schematic.PlacedSymbols
import dittotrace.schematic.editing.withReference
import kotlin.test.Test
import kotlin.test.assertEquals

class SameNetNamesTest {
    @Test
    fun netsFollowTheNamesOnTheSchematicAndPartsDoNot() {
        val design = Sample.entries.map { it.open(null) }.first { "Net-(D1-A)" in namesIn(OpenBoard.of(it.project, it.board!!)) }
        val before = OpenBoard.of(design.project, design.board!!)
        val old = design.project.loadSchematic()!!
        val light = PlacedSymbols(old).run { all.first { reference(it) == "D1" } }
        val schematic = old.withReference(light, "D7").schematic
        val after = SameNetNames(before, design.inStep.libraries()).on(before.beside(schematic))
        assertEquals(namesIn(before).map { it.replace("D1", "D7") }.toSet(), namesIn(after))
        assertEquals(partsOn(before), partsOn(after))
        assertEquals(0, after.missing.size)
    }

    private fun partsOn(open: OpenBoard) = open.view.board.items.items.filterIsInstance<Footprint>().map { it.reference }

    private fun namesIn(open: OpenBoard): Set<String> =
        open.view.board.run { items.items.filterIsInstance<Footprint>().flatMap { it.pads }.mapTo(HashSet()) { nets.name(it.net) } }
}
