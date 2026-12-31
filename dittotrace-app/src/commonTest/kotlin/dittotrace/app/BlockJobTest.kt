package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.Group
import dittotrace.board.TrackSegment
import dittotrace.board.edited
import dittotrace.board.editing.TurnItems
import dittotrace.board.files.writeBoard
import dittotrace.geometry.Angle
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.geometry.normalized
import dittotrace.model.Layer
import dittotrace.model.LibraryId
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye
import dittotrace.project.Project
import dittotrace.project.toKicad
import dittotrace.project.withSchematic
import dittotrace.schematic.Line
import dittotrace.schematic.Symbol
import dittotrace.schematic.SymbolOrientation
import dittotrace.schematic.connectionPoints
import dittotrace.schematic.editing.AddItems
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

    /** Its board with all of its parts. */
    private fun DesignDocument.withAllPlaced(): OpenBoard {
        runTest {
            shelf.take(project)
            toPlace.look(checkNotNull(openBoard))
        }
        toPlace.take(toPlace.waiting)
        tools.press(Point.ZERO, Pressing(adds = false, next = false))
        return checkNotNull(openBoard)
    }

    /** The files of a block with so many [parts], each [apart] from the one before it, and a track between the first two. */
    private fun files(parts: Int = 2, apart: Int = TEN): Map<String, ByteArray> {
        val source = design(parts)
        val board = source.withAllPlaced().view.board
        val laid = board.edited {
            var x = 0
            for (handle in board.items.handles.filter { board.items[it] is Footprint }) {
                val part = get(handle) as Footprint
                set(handle, part.copy(transform = part.transform.copy(offset = Point(x, 0))))
                x += apart
            }
            add(TrackSegment(Uuid.random(), Point.ZERO, Point(apart, 0), 200_000, Layer.FRONT_COPPER, 0))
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

    /** Two parts that are joined on the sheet and on the board, the first of them also with a third. */
    private fun joined(): DesignDocument {
        val document = design(3)
        val before = checkNotNull(document.project.loadSchematic())
        val (path, file) = before.files.entries.first()
        val ends = file.items.handles.map { file.items[it] }.filterIsInstance<Symbol>().map { file.connectionPoints(it) }
        val wires = (0..1).map { Line(Uuid.random(), Line.Kind.WIRE, ends[it][0], ends[it + 1][0]) }
        val after = (AddItems(path, wires, Uuid.random()).applyTo(before) as Outcome.Done).design
        document.change("Join", document.project.withSchematic(after))
        return document
    }

    @Test
    fun whatIsChosenOnASheetIsSavedAndPlacedAgain() = runTest {
        val document = joined()
        val schematic = checkNotNull(document.project.loadSchematic())
        val place = schematic.hierarchy.places.first()
        val file = checkNotNull(schematic.fileAt(place))
        val parts = file.items.handles.filter { file.items[it] is Symbol }
        val source = BlockSource.ofSheet(schematic, place, parts.take(2).toSet(), document.openBoard)
        val saver = BlockSaver(document)
        val saved = assertNotNull(saver.idOf(" Pair ", document.home))
        assertNull(saver.idOf("a/b", document.home))
        assertNull(saver.save(saved, source.files(saved.name, "Two in a row"), document.home))
        document.shelf.take(document.project)
        val block = document.shelf.all.blocks.getValue(saved)
        val made = checkNotNull(block.schematic).files.values.single()
        assertEquals(2, made.items.handles.count { made.items[it] is Symbol })
        // The wires are broken at the four pins they come by. The last piece, to the third part, stays behind.
        assertEquals(4, file.items.handles.count { file.items[it] is Line })
        assertEquals(3, made.items.handles.count { made.items[it] is Line })
        assertEquals(listOf(block), PartBlock.search(document.shelf.all.blocks.values, "row"))
    }

    @Test
    fun aBlockIsLaidOutThoughItsBoardNamesOtherLibraries() {
        val board = checkNotNull(block.board)
        val renamed = board.edited {
            for (handle in board.items.handles) {
                (get(handle) as? Footprint)?.let { set(handle, it.copy(source = it.source.copy(library = "older"))) }
            }
        }
        val files = files() + ("supplies.kicad_blocks/Divider.kicad_block/Divider.kicad_pcb" to writeBoard(renamed))
        val older = PartLibraries.read(files) { it.nameInPath }.blocks.getValue(id)
        val placed = assertNotNull(BlockPlacer(checkNotNull(document.openBoard), null, emptyMap()).with(older, middle, true, true))
        assertNull(placed.lack)
        assertEquals(setOf("older"), placed.open.view.board.all<Footprint>().map { it.source.library }.toSet())
    }

    @Test
    fun aBlockLiesAsItWasSaved() {
        val board = checkNotNull(block.board)
        val turned = (TurnItems(board.items.handles.toSet(), Point.ZERO, Angle(90.0)).applyTo(board) as Outcome.Done).design
        val files = files() + ("supplies.kicad_blocks/Divider.kicad_block/Divider.kicad_pcb" to writeBoard(turned))
        val upright = PartLibraries.read(files) { it.nameInPath }.blocks.getValue(id)
        val placed = assertNotNull(BlockPlacer(checkNotNull(document.openBoard), null, emptyMap()).with(upright, middle, true, true))
        val parts = placed.open.view.board.all<Footprint>().toList()
        assertEquals(1, parts.map { it.at.x }.distinct().size)
        assertEquals(setOf(Angle(90.0)), parts.map { it.transform.rotation.normalized() }.toSet())
    }

    @Test
    fun whatIsChosenOnABoardComesWithItsTracksAndItsSheet() {
        document.change("Add", placed().open)
        document.read()
        val open = checkNotNull(document.openBoard)
        val parts = open.view.board.items.handles.filter { open.view.board.items[it] is Footprint }.toSet()
        val source = BlockSource.ofBoard(open, parts)
        assertNull(source.lack)
        val block = PartBlock(id, source.files(id.name, ""))
        assertEquals(2, checkNotNull(block.board).all<Footprint>().count())
        assertEquals(2, checkNotNull(block.schematic).files.values.single().let { it.items.handles.count { at -> it.items[at] is Symbol } })
        assertNull(assertNotNull(BlockPlacer(open, null, emptyMap()).with(block, middle, keepsTracks = true, follows = true)).lack)
    }

    private fun newer(open: OpenBoard, block: PartBlock) =
        NewerPart.of(open.project, PartLibraries(emptyMap(), emptyMap(), mapOf(id to block))).filter { it.isBlock }

    private fun Project.parts() = readBoard(head.boards.first()).all<Footprint>().toList()

    @Test
    fun aBlockThatIsAsItsLibraryHasItIsNotNewerThere() {
        assertEquals(emptyList(), newer(placed().open, block).map { it.about })
        assertEquals(emptyList(), newer(placed(keepsTracks = false).open, block).map { it.about })
    }

    @Test
    fun aBlockIsLaidOutAsItsLibraryHasItNow() {
        val wide = PartLibraries.read(files(apart = 2 * TEN)) { it.nameInPath }.blocks.getValue(id)
        assertEquals(emptyList(), newer(placed(follows = false).open, wide).map { it.about })
        val open = placed().open
        val found = newer(open, wide)
        assertEquals(listOf("Block changed, board"), found.map { it.about })
        val after = NewerPart.update(open.project, found)
        assertEquals(2 * TEN, after.parts().run { maxOf { it.at.x } - minOf { it.at.x } })
        assertEquals(setOf("R3", "R4"), after.parts().map { it.reference }.toSet())
        assertEquals(1, after.readBoard(after.head.boards.first()).all<TrackSegment>().count())
        assertEquals(emptyList(), newer(OpenBoard.of(after, after.head.boards.first()), wide).map { it.about })
    }

    @Test
    fun aPartThatIsWiredToTheBlockIsLaidOutToo() {
        val source = joined()
        source.read()
        val from = source.withAllPlaced()
        val parts = from.view.board.run { items.handles.toList().filter { items[it] is Footprint } }

        fun block(count: Int) = PartBlock(id, BlockSource.ofBoard(from, parts.take(count).toSet()).files(id.name, ""))
        val open = checkNotNull(BlockPlacer(checkNotNull(document.openBoard), null, emptyMap()).with(block(2), middle, true, true)).open
        val after = NewerPart.update(open.project, newer(open, block(3)))

        fun List<Footprint>.size() = maxOf { it.at.x } - minOf { it.at.x } to maxOf { it.at.y } - minOf { it.at.y }
        assertEquals(3, after.parts().size)
        assertEquals(from.project.parts().size(), after.parts().size())
    }

    /** The block with so many [parts], whose board knows its footprints by another library than its sheet. */
    private fun older(parts: Int): PartBlock {
        val files = files(parts)
        val path = files.keys.first { it.endsWith(".kicad_pcb") }
        val board = checkNotNull(PartLibraries.read(files) { it.nameInPath }.blocks.getValue(id).board)
        val renamed = board.edited {
            for (handle in board.items.handles) {
                (get(handle) as? Footprint)?.let { set(handle, it.copy(source = it.source.copy(library = "older"))) }
            }
        }
        return PartLibraries.read(files + (path to writeBoard(renamed))) { it.nameInPath }.blocks.getValue(id)
    }

    @Test
    fun aBlockGetsAPartWhoseFootprintItsBoardNamesOtherwise() {
        val open = checkNotNull(BlockPlacer(checkNotNull(document.openBoard), null, emptyMap()).with(older(2), middle, true, true)).open
        val more = older(3)
        val after = NewerPart.update(open.project, newer(open, more))
        assertEquals(3, after.parts().size)
        assertEquals(2 * TEN, after.parts().run { maxOf { it.at.x } - minOf { it.at.x } })
        assertEquals(emptyList(), newer(OpenBoard.of(after, after.head.boards.first()), more).map { it.about })
    }

    @Test
    fun aBlockGetsThePartThatItsLibraryHasMoreAndLosesItAgain() {
        val more = PartLibraries.read(files(parts = 3)) { it.nameInPath }.blocks.getValue(id)
        val open = placed().open
        val found = newer(open, more)
        assertEquals(listOf("Block changed, schematic"), found.map { it.about })
        val after = NewerPart.update(open.project, found)
        assertEquals(3, after.parts().size)
        assertEquals(2 * TEN, after.parts().run { maxOf { it.at.x } - minOf { it.at.x } })
        val again = OpenBoard.of(after, after.head.boards.first())
        assertEquals(emptyList(), newer(again, more).map { it.about })
        assertEquals(2, NewerPart.update(after, newer(again, block)).parts().size)
    }

    private companion object {
        const val SIDE = 60_000_000
        const val TEN = 10_000_000
        const val APART = 254_000
    }
}
