package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.Group
import dittotrace.board.TrackSegment
import dittotrace.board.edited
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.LibraryId
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye
import dittotrace.project.toKicad
import dittotrace.project.withSchematic
import dittotrace.schematic.SymbolOrientation
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import dittotrace.schematic.Group as SheetGroup

class BlockJobTest {
    private val document = design(2)
    private val board: Board get() = checkNotNull(document.openBoard).view.board
    private val id = LibraryId("supplies", "Divider")
    private val middle = Point(SIDE / 2, SIDE / 2)

    private fun DesignDocument.read() = take(OpenBoard.of(project, checkNotNull(board)), project)

    /** A design with so many [parts] on its sheet, and none of them on its board. */
    private fun design(parts: Int): DesignDocument {
        val document = DesignType.untitled()
        val libraries = DittoParts.libraries
        val footprint = libraries.footprints.keys.first { it.name == "0402" }
        repeat(parts) { count ->
            val schematic = checkNotNull(document.project.loadSchematic())
            val symbol = libraries.symbols.values.first { it.id.name == "Resistor" }
            val new = NewOnSheet(schematic, schematic.files.keys.first())
            val made = new.symbol(symbol, Point(0, count * APART), SymbolOrientation.TURN_0, "$footprint")
            document.change("Add", document.project.withSchematic(checkNotNull(made.schematic)))
        }
        document.startBoard()
        document.tools.putAway()
        document.sight.eye = FlatEye.around(Box(0, 0, SIDE, SIDE), 100, 100, false)
        document.sight.snaps = Snaps(grid = false, pads = false, tracks = false, lines = false)
        document.read()
        return document
    }

    /** The files of a block with two parts, 10 mm apart, and a track between them. */
    private fun files(): Map<String, ByteArray> {
        val source = design(2)
        runTest {
            source.shelf.take(source.project)
            source.toPlace.look(checkNotNull(source.openBoard))
        }
        source.toPlace.take(source.toPlace.waiting)
        source.tools.press(Point.ZERO, Pressing(adds = false, next = false))
        val board = checkNotNull(source.openBoard).view.board
        val laid = board.edited {
            var x = 0
            for (handle in board.items.handles.filter { board.items[it] is Footprint }) {
                val part = get(handle) as Footprint
                set(handle, part.copy(transform = part.transform.copy(offset = Point(x, 0))))
                x += TEN
            }
            add(TrackSegment(Uuid.random(), Point.ZERO, Point(TEN, 0), 200_000, Layer.FRONT_COPPER, 0))
        }
        source.tools.choice.keep("Lay out", laid)
        val files = source.project.toKicad().files
        fun one(end: String) = files.entries.first { it.key.endsWith(end) }.value
        return mapOf(
            "supplies.kicad_blocks/Divider.kicad_block/Divider.json" to
                """{"description": "Halves it", "keywords": "volts"}""".encodeToByteArray(),
            "supplies.kicad_blocks/Divider.kicad_block/Divider.kicad_sch" to one(".kicad_sch"),
            "supplies.kicad_blocks/Divider.kicad_block/Divider.kicad_pcb" to one(".kicad_pcb"),
        )
    }

    private val block = PartLibraries.read(files()) { it.nameInPath }.blocks.getValue(id)

    private fun placed(keepsTracks: Boolean = true, follows: Boolean = true): PlacedBlock =
        assertNotNull(BlockPlacer(checkNotNull(document.openBoard), null, emptyMap()).with(block, middle, keepsTracks, follows))

    @Test
    fun aBlockIsFoundByWhatItIs() {
        assertTrue(block.inWords.startsWith("2 parts, 1"), block.inWords)
        assertEquals(listOf(block), PartBlock.search(listOf(block), "volts div"))
        assertEquals(emptyList(), PartBlock.search(listOf(block), "amps"))
    }

    @Test
    fun aBlockComesWithItsPartsItsTracksAndItsSchematic() {
        val placed = placed()
        assertNull(placed.lack)
        val after = placed.open.view.board
        val parts = after.all<Footprint>().toList()
        assertEquals(listOf("R3", "R4"), parts.map { it.reference }.sorted())
        assertEquals(TEN, parts.maxOf { it.at.x } - parts.minOf { it.at.x })
        assertEquals(SIDE / 2, (parts.maxOf { it.at.x } + parts.minOf { it.at.x }) / 2)
        assertEquals(1, after.all<TrackSegment>().count())
        assertEquals(id, after.all<Group>().single().source)
        val sheet = checkNotNull(placed.open.project.loadSchematic()).files.values.first()
        assertEquals(id, sheet.items.handles.map { sheet.items[it] }.filterIsInstance<SheetGroup>().single().source)
    }

    @Test
    fun aBlockCanComeWithoutItsTracksAndItsLibrary() {
        val after = placed(keepsTracks = false, follows = false).open.view.board
        assertEquals(2, after.all<Footprint>().count())
        assertEquals(0, after.all<TrackSegment>().count())
        assertNull(after.all<Group>().single().source)
    }

    @Test
    fun placingABlockIsOneStep() {
        val placed = placed()
        val before = document.project
        document.change("Add Divider", placed.open)
        document.tools.choice.choose(placed.items)
        document.tools.choice.takeNew("Add Divider", middle)
        assertTrue(document.tools.choice.isInHand)
        val target = Point(SIDE / 4, SIDE / 4)
        document.tools.hover(target)
        document.tools.press(target, Pressing(adds = false, next = false))
        assertEquals(2, board.all<Footprint>().count())
        assertEquals(target.y, board.all<Footprint>().first().at.y)
        assertEquals(
            1,
            checkNotNull(document.project.loadSchematic()).files.values.first().let {
                it.items.handles.count { at -> it.items[at] is SheetGroup }
            },
        )
        document.undo.undo()
        assertTrue(document.project === before)
    }

    private companion object {
        const val SIDE = 60_000_000
        const val TEN = 10_000_000
        const val APART = 254_000
    }
}
