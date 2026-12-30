package dittotrace.app

import dittotrace.drawing.StyledText
import dittotrace.drawing.TextFormat
import dittotrace.geometry.Point
import dittotrace.model.Uuid
import dittotrace.nets.NetClass
import dittotrace.nets.NetClassFinder
import dittotrace.nets.NetPattern
import dittotrace.project.withChanged
import dittotrace.project.withSchematic
import dittotrace.schematic.Field
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Label
import dittotrace.schematic.Schematic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/** Labels that put nets into classes, and the board beside them, whose nets are called A and B with a slash in front. */
class LabelClassesTest {
    private val document = SmallDesign.document()

    init {
        document.change("Draw", document.project.withSchematic(emptySchematic()))
        val rules = RulesEdits(document, null)
        rules.change("Group", rules.classes.with(NetClass("Power", trackWidth = WIDE)).copy(patterns = listOf(NetPattern("/B", "Power"))))
        read()
    }

    private fun read() = document.take(OpenBoard.of(document.project, checkNotNull(document.board)), document.project)

    /** The sheet with a label for the net [name] that gives it [netClass]. */
    private fun sheetWith(name: String, netClass: String): Schematic {
        val before = checkNotNull(document.project.loadSchematic())
        val field = Field(FieldKind.USER, "Netclass", StyledText(netClass, TextFormat(Point(LETTER, LETTER))), Point.ZERO)
        val label =
            Label(Uuid.random(), Label.Kind.LOCAL, StyledText(name, TextFormat(Point(LETTER, LETTER))), Point.ZERO, fields = listOf(field))
        return before.withFiles(before.files.mapValues { (_, file) -> file.copy(items = file.items.edited { add(label) }) })
    }

    private fun classOf(net: String) = NetClassFinder(RulesEdits(document).classes)[net].name.substringBefore(',')

    private fun draw(name: String, netClass: String) = document.change("Label", document.project.withSchematic(sheetWith(name, netClass)))

    @Test
    fun aLabelIsOneStepWithWhatItDoesToTheBoard() {
        assertEquals(Pair("Default", "Power"), classOf("/A") to classOf("/B"))
        draw("A", "Power")
        assertEquals(Pair("Power", "Power"), classOf("/A") to classOf("/B"))
        assertEquals("Label", document.undo.nextUndo?.name)
        document.undo.undo()
        assertEquals(Pair("Default", "Power"), classOf("/A") to classOf("/B"))
        document.undo.redo()
        assertEquals("Power", classOf("/A"))
    }

    @Test
    fun theBoardIsReadAgainWhereItsRulesChange() {
        read()
        val open = checkNotNull(document.openBoard)
        val drawn = open.beside(sheetWith("A", "Power"))
        document.change("Number", drawn)
        assertNotSame(document.project, document.openBoard?.project)
        assertEquals(null, document.boardsBefore.of(document.project, open.board))
        read()
        val plain = checkNotNull(document.openBoard)
        document.change("Same", plain.with(plain.rules))
        assertSame(document.project, document.openBoard?.project)
    }

    @Test
    fun aRenamedGroupKeepsTheNetsThatLabelsPutThere() {
        draw("A", "Power")
        val rules = RulesEdits(document)
        rules.rename(rules.classes.classes.getValue("Power"), "Supply")
        assertEquals(Pair("Supply", "Supply"), classOf("/A") to classOf("/B"))
        draw("C", "")
        assertEquals("Supply", classOf("/A"))
        repeat(2) { document.undo.undo() }
        assertEquals(Pair("Power", "Power"), classOf("/A") to classOf("/B"))
    }

    @Test
    fun aLockedBoardStaysAsItWasMade() {
        document.change("Lock", document.project.withChanged(checkNotNull(document.board).copy(isLocked = true)))
        draw("A", "Power")
        assertEquals("Default", classOf("/A"))
        assertEquals("Power", NetClassFinder(RulesEdits(document, null).classes)["/A"].name.substringBefore(','))
    }

    private companion object {
        const val WIDE = 1_000_000
        const val LETTER = 12_700
    }
}
