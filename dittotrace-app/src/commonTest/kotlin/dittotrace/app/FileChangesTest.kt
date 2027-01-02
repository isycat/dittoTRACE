package dittotrace.app

import dittotrace.project.ProjectHead
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FileChangesTest {
    private val design = Sample.entries.last().open(null).project
    private val board = design.head.boards.single().file
    private val boardText = text(board)
    private val sheet = design.head.sheets.single().file
    private val sheetText = text(sheet)

    private fun text(path: String) = design.toDirectory().getValue(path).decodeToString()

    private fun inBoard(vararg edits: Pair<String, String>) = said(board, boardText, edits)

    private fun inSheet(vararg edits: Pair<String, String>) = said(sheet, sheetText, edits)

    private fun said(path: String, text: String, edits: Array<out Pair<String, String>>): List<String> {
        val changed = edits.fold(text) { now, (old, new) ->
            assertTrue(old in now, old)
            now.replaceFirst(old, new)
        }
        return fileChanges(path, text, changed).map { "${it.name}: ${it.before} > ${it.after}" }
    }

    @Test
    fun aPartOnTheBoardIsToldAsItsPanelTellsIt() {
        assertEquals(
            listOf(
                "C1: Position: 114, 85 mm > 114.5, 85 mm",
                "C1: Rotation: 90° > 0°",
                "C1: Side: Front > Back",
                "C1: Locked: No > Yes",
                "C1: Value: 100n > 220n",
            ),
            inBoard("at: 114,85 turned 90" to "at: 114.5,85 back locked", "Value: 100n" to "Value: 220n"),
        )
        assertEquals(listOf("C1: Texts: null > 1 changed"), inBoard("Datasheet: 0,0" to "Datasheet: 1,0"))
        assertEquals(listOf("C1: Position: 114, 85 mm > 114.000001, 85 mm"), inBoard("at: 114,85" to "at: 114.000001,85"))
        assertEquals(listOf("C7: C1 > C7"), inBoard("part: C1" to "part: C7"))
        assertEquals(listOf("D1: Pin 1: GND > PA1"), inBoard("        net: GND\n        pin: K_1" to "        net: /PA1\n        pin: K_1"))
    }

    @Test
    fun whatAPartIsLeftOutOfIsToldAsItsSwitches() {
        fun part(more: String) = "parts:\n  - part: C1\n    at: 1,2\n$more"
        fun told(before: String, after: String) =
            fileChanges(board, part(before), part(after)).map { "${it.name}: ${it.before} > ${it.after}" }
        assertEquals(listOf("C1: Fitted: On > Off"), told("", "    not fitted: true\n"))
        assertEquals(listOf("C1: In the parts list: On > Off"), told("", "    leaves out: [parts list]\n"))
        assertEquals(
            listOf("C1: In the placement file: Off > On", "C1: On the board: On > Off"),
            told("    leaves out: [parts list, placement]\n", "    leaves out: [parts list, board]\n"),
        )
        assertEquals(listOf("C1: In the parts list: Off > On"), told("    not in parts list: true\n", ""))
    }

    @Test
    fun manyAtOnceAreCountedByWhatHappened() {
        val none = "parts: []\n"
        val many = (1..101).joinToString("", "parts:\n") { "  - part: C$it\n    at: $it,2\n" }
        assertEquals(listOf(ValueChange("Parts", null, "101 added")), fileChanges(board, none, many))
        assertEquals(listOf(ValueChange("Parts", null, "101 deleted")), fileChanges(board, many, none))
        assertEquals(listOf(ValueChange("Parts", null, "101 changed")), fileChanges(board, many, many.replace(",2", ",3")))
    }

    @Test
    fun whatIsNewOrGoneSaysWhatItIs() {
        val (start, end) = boardText.indexOf("  - part: D1") to boardText.indexOf("  - part: J1")
        val without = boardText.removeRange(start, end)
        assertEquals(listOf(ValueChange("D1", "Green", null)), fileChanges(board, boardText, without))
        assertEquals(listOf(ValueChange("D1", null, "Green")), fileChanges(board, without, boardText))
    }

    @Test
    fun tracksAreToldByTheirNet() {
        assertEquals(
            listOf("PA7: Track width: 0.2 mm > 0.3 mm"),
            inBoard("front 0.2 123.27,92.475" to "front 0.3 123.27,92.475"),
        )
        assertEquals(
            listOf("PA7: Tracks: 8.1 mm > 9.5 mm"),
            inBoard("123.27,92.475 123.27,100.57" to "123.27,92.475 123.27,102"),
        )
        assertEquals(
            listOf("PA7: Tracks: 123.27, 92.475 mm to 123.27, 100.57 mm > 124.27, 92.475 mm to 124.27, 100.57 mm"),
            inBoard("123.27,92.475 123.27,100.57" to "124.27,92.475 124.27,100.57"),
        )
        assertEquals(
            listOf("+3V3: Via and drill: 0.6 mm / 0.3 mm > 0.5 mm / 0.3 mm"),
            inBoard("via 105,86.475 0.6" to "via 105,86.475 0.5"),
        )
        assertEquals(listOf("+3V3: Vias: 1 > null"), inBoard("    - via 105,86.475 0.6 hole 0.3\n" to ""))
    }

    @Test
    fun anArcIsAsLongAsItIs() {
        val quarter = FileContent.Items(listOf(FileContent.Words("front 0.2 0,0 ~7.071068,2.928932 10,10")))
        assertEquals("15.7 mm", NetCopper(quarter).lengthInWords)
    }

    @Test
    fun areasAndDrawingsAreTold() {
        assertEquals(
            listOf("GND: Layers: Back copper > Front copper, Back copper", "GND: Outline: null > 1 of 4 corners moved"),
            inBoard("layers: [back]" to "layers: [front, back]", "- 100.5,80.5" to "- 101,80.5"),
        )
        assertEquals(
            listOf("GND: Clearance: null > 0.3 mm", "GND: Pads: null > Solid"),
            inBoard("    layers: [back]\n" to "    layers: [back]\n    fill: clearance 0.3 joins solid\n"),
        )
        assertEquals(
            listOf("Board outline: Rectangle: Position: 100, 80 mm to 140, 104 mm > 100, 80 mm to 150, 104 mm"),
            inBoard("rectangle 100,80 140,104" to "rectangle 100,80 150,104"),
        )
        assertEquals(listOf("Thickness: 1.6 mm > 0.8 mm"), inBoard("thickness: 1.6" to "thickness: 0.8"))
    }

    @Test
    fun theSheetIsToldTheSame() {
        assertEquals(
            listOf("C1: Position: 137.16, 62.23 mm > 139.7, 62.23 mm", "C1: Value: 100n > 1u"),
            inSheet("at: 137.16,62.23" to "at: 139.7,62.23", "Value: 100n" to "Value: 1u"),
        )
        assertEquals(listOf("+3V3: Rotation: 0° > 90°"), inSheet("at: 101.6,53.34" to "at: 101.6,53.34 turned 90"))
    }

    @Test
    fun theProjectTellsItsBoards() {
        val head = text(ProjectHead.FILE)
        assertEquals(
            listOf(ValueChange("Main", "Board", "Main")),
            fileChanges(ProjectHead.FILE, head, head.replace("- name: Board", "- name: Main")),
        )
    }

    @Test
    fun aWholeFileIsOnlySummedUp() {
        val rows = fileChanges(board, null, boardText)
        assertTrue(ValueChange("Parts", null, "7") in rows, "$rows")
        assertTrue(rows.all { it.before == null && it.after != null } && rows.size < 10, "$rows")
        assertTrue(rows.any { it.name == "Tracks" && it.after!!.endsWith("mm") }, "$rows")
    }

    @Test
    fun nothingIsSaidOfWhatIsNotOurs() {
        assertEquals(emptyList(), fileChanges("README.md", "a", "b"))
        assertEquals(emptyList(), fileChanges(board, boardText, boardText))
        assertEquals(emptyList(), fileChanges(board, boardText, "<<<<<<< ours\n$boardText"))
        assertEquals(emptyList(), fileChanges(board, boardText, "a: {b: c}"))
    }

    @Test
    fun noRowNamesAPathOrAnId() {
        for (path in design.toDirectory().keys.filter { it.endsWith(OWN_ENDING) }) {
            for (row in fileChanges(path, null, text(path))) {
                assertTrue('/' !in row.name && row.name.first().let { !it.isLowerCase() }, row.name)
            }
        }
    }

    @Test
    fun filesAreCalledAsTheAppCallsWhatIsInThem() {
        fun item(path: String, within: String = "hw/") = fileItem("hw/$path", within, design, "Controller")
        assertEquals("Controller" to "Project", item(ProjectHead.FILE).let { it.name to it.about })
        assertEquals("Board" to "Board", item(board).let { it.name to it.about })
        assertEquals(FileItem.Shown.Board(board), item(board).shows)
        assertEquals("Sheet 1" to "Sheet", item(sheet).let { it.name to it.about })
        assertEquals(FileItem.Shown.Sheet(sheet), item(sheet).shows)
        assertEquals("0603" to "Footprint", item("parts/footprints/0603_dc62.kicad_mod").let { it.name to it.about })
        assertEquals("Light" to "Symbol", item("parts/symbols/light_b4ae.kicad_sym").let { it.name to it.about })
        // Gone from the design, so its file says what it was.
        assertEquals("soic-14" to "Footprint", item("parts/footprints/soic-14_0000.kicad_mod").let { it.name to it.about })
        assertEquals("pocket" to "Board", item("boards/pocket.dittotrace").let { it.name to it.about })
        assertNull(item("boards/pocket.dittotrace").shows)
        assertEquals("notes.md" to "File", item("notes.md", "other/").let { it.name to it.about })
    }
}
