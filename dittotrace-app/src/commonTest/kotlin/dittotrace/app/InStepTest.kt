package dittotrace.app

import androidx.compose.runtime.snapshots.Snapshot
import com.isycat.compose.ditto.MenuItem
import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.FootprintField
import dittotrace.geometry.Point
import dittotrace.project.withCopy
import dittotrace.project.withSchematic
import dittotrace.project.withoutBoard
import dittotrace.schematic.SymbolOrientation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InStepTest {
    private val document = DesignType.untitled()
    private val board: Board get() = document.project.readBoard(checkNotNull(document.board))
    private val parts: List<Footprint> get() = board.all<Footprint>().toList()

    init {
        repeat(2, ::addPart)
        document.startBoard()
        document.tools.putAway()
        read()
    }

    private fun read() = document.take(OpenBoard.of(document.project, checkNotNull(document.board)), document.project)

    private fun addPart(count: Int) {
        val libraries = DittoParts.libraries
        val schematic = checkNotNull(document.project.loadSchematic())
        val footprint = libraries.footprints.keys.first { it.name == "0402" }
        val symbol = libraries.symbols.values.first { it.id.name == "Resistor" }
        val made = NewOnSheet(schematic, schematic.files.keys.first())
            .symbol(symbol, Point(0, count * APART), SymbolOrientation.TURN_0, "$footprint")
        document.change("Add", document.project.withSchematic(checkNotNull(made.schematic)))
    }

    /** Has a panel for the matching do [what] once it is ready. */
    private fun matching(what: suspend StepJob.() -> Unit) = runTest {
        document.shelf.take(document.project)
        document.inStep.open()
        val job = document.tools.job as StepJob
        val work = launch { job.work() }
        job.settled { canApply || (isReady && rows.isEmpty()) }
        job.what()
        work.cancel()
    }

    private suspend fun StepJob.settled(isDone: StepJob.() -> Boolean) = withContext(Dispatchers.Default) {
        repeat(TRIES) {
            Snapshot.sendApplyNotifications()
            if (isDone()) return@withContext
            delay(SHORT)
        }
        error("It takes too long")
    }

    /** Changes the board by hand, as someone does who works on it alone. */
    private fun change(edit: (Footprint) -> Footprint) {
        read()
        document.tools.choice.keep(
            "By hand",
            board.edited {
                board.items.forEach { at, item -> if (item is Footprint) set(at, edit(item)) }
            },
        )
    }

    private fun Footprint.worth(value: String) = copy(
        fields = fields.map {
            if (it.name ==
                FootprintField.VALUE
            ) {
                it.copy(text = it.text.copy(content = it.text.content.copy(text = value)))
            } else {
                it
            }
        },
    )

    @Test
    fun newPartsComeBesideTheBoard() = matching {
        assertEquals(listOf("Add R1 and R2"), rows.map { it.title })
        assertEquals("New on the schematic", rows.single().about)
        assertEquals("Make 1 change", main)
        assertEquals(listOf("The schematic has 1 change for the board"), status)
        assertEquals("R1 and R2, to place", labels().single().second)
        apply()
        assertEquals(listOf("R1", "R2"), parts.map { it.reference }.sorted())
        assertEquals(2, parts.map { it.at }.distinct().size)
        assertNull(document.tools.job)
        document.undo.undo()
        assertTrue(parts.isEmpty())
    }

    @Test
    fun aChangeGoesTheWayThatIsAsked() {
        matching { apply() }
        val value = parts.first().value
        change { it.worth("47k") }
        matching {
            assertEquals(listOf("R1 becomes $value", "R2 becomes $value"), rows.map { it.title }.sorted())
            assertEquals("Was 47k", rows.first().about)
            turn(isToBoards = false)
            settled { !isToBoards && rows.isNotEmpty() && canApply }
            assertEquals(listOf("R1 becomes 47k", "R2 becomes 47k"), rows.map { it.title }.sorted())
            assertEquals("Change the schematic", main)
            apply()
        }
        matching { assertTrue(rows.isEmpty()) }
        assertEquals("47k", parts.first().value)
    }

    @Test
    fun nobodyIsAskedAboutSimulationOnABoard() {
        matching { apply() }
        change { it.copy(attributes = it.attributes + Footprint.Attribute.NOT_IN_SIMULATION) }
        matching { assertTrue(rows.isEmpty(), "A board has no use for it") }
    }

    @Test
    fun numberingOnTheBoardNumbersTheSchematicToo() {
        matching { apply() }
        change { if (it.reference == "R2") it.copy(transform = it.transform.copy(offset = Point(-FAR, -FAR))) else it }
        val first = parts.single { it.reference == "R2" }.origin.path
        document.numberParts()
        assertEquals("R1", parts.single { it.origin.path == first }.reference)
        matching { assertTrue(rows.isEmpty(), "The schematic has the same numbers") }
    }

    @Test
    fun nothingIsTakenOffUnasked() {
        matching { apply() }
        document.undo.undo()
        val without = document.project.loadSchematic()
        document.undo.redo()
        // One that is the same in all would be linked to its part again.
        change { if (it.reference == "R2") it.worth("47k").copy(origin = it.origin.copy(path = dittotrace.model.UuidPath())) else it }
        assertNotNull(without)
        matching {
            val gone = rows.single { it.takesOff }
            assertEquals("Take off R2", gone.title)
            assertTrue(!isOn(gone))
            assertEquals("Make 1 change", main)
        }
    }

    @Test
    fun oneOfSeveralBoardsCanBeLeftAsItIs() {
        matching { apply() }
        document.tools.jobs.now = BoardAddJob(document).also {
            assertEquals("A second board for the same schematic", it.status.single())
            it.name = "Slim"
            it.copyRules(false)
            it.copyParts(true)
            it.apply()
        }
        assertEquals("Slim", document.board?.name)
        assertEquals(2, parts.size)
        addPart(2)
        matching {
            assertEquals(listOf("Add R3"), rows.map { it.title })
            assertEquals("Change 2 boards", main)
            tick(boards.first(), on = false)
            settled { canApply && main == "Change 1 board" }
            apply()
        }
        assertEquals(listOf(2, 3), document.project.head.boards.map { document.project.readBoard(it).all<Footprint>().count() })
    }

    @Test
    fun aNewBoardIsSeenBeforeItIsAdded() = runTest {
        val before = document.project
        val job = BoardAddJob(document)
        val work = launch { job.work() }
        suspend fun seen(isDone: (OpenBoard?) -> Boolean) = withContext(Dispatchers.Default) {
            repeat(TRIES) {
                Snapshot.sendApplyNotifications()
                if (isDone(job.shown)) return@withContext assertNotNull(job.shown).view.board
                delay(SHORT)
            }
            error("It takes too long")
        }
        val whole = document.project.readBoard(assertNotNull(document.board))
        assertEquals(whole.layers.copperCount, seen { it != null }.layers.copperCount)
        job.isCopy = false
        assertTrue(seen { shown -> shown != null && shown.view.board.items.handles.none() }.all<Footprint>().none())
        assertEquals(before, document.project)
        work.cancel()
    }

    @Test
    fun aBoardCanHaveAnotherName() {
        val first = assertNotNull(document.board)
        document.rename(first, " Rev B ")
        assertEquals("Rev B", document.board?.name)
        assertEquals(first.file, document.board?.file)
        assertNull(document.nameProblem("rev b", document.board))
        assertEquals("There is a board rev b", document.nameProblem("rev b"))
        document.undo.undo()
        assertEquals(first.name, document.board?.name)
    }

    @Test
    fun aBoardThatIsNotInTheViewCanBeLockedAndRemoved() {
        val first = assertNotNull(document.board)
        document.change("Add", document.project.withCopy(first, "Lite"))
        fun lite() = document.project.head.boards.last()
        fun entry(at: Int): MenuItem {
            val entries = document.menuOf(lite(), {}) { document.change("Remove", document.project.withoutBoard(assertNotNull(it))) }
            return entries[at] as MenuItem
        }
        assertEquals(listOf("Rename", "Lock as made", "Remove"), (0..2).map { entry(it).text })
        entry(1).onClick()
        assertTrue(lite().isLocked)
        assertTrue(document.board?.isLocked == false)
        assertEquals("Unlock", entry(1).text)
        entry(1).onClick()
        assertTrue(!lite().isLocked)
        entry(2).onClick()
        assertEquals(first.file, document.project.head.boards.single().file)
        assertEquals(first.file, document.board?.file)
    }

    @Test
    fun aVariantIsTheSameOnBothSides() {
        matching { apply() }
        val variants = document.variants
        assertTrue(!variants.isShown)
        read()
        variants.add("Low power")
        assertEquals("Low power", variants.chosen)
        variants.fit(variants.parts().first(), isFitted = false)
        variants.setValue(variants.parts().last(), "4.7 k")
        assertEquals(listOf("not fitted", "4.7 k"), variants.parts().map { it.inWords })
        assertEquals(listOf("", ""), variants.parts("").map { it.inWords }, "The full board stays as it is")
        matching { assertTrue(rows.isEmpty(), "Both know of it: ${rows.map { it.title to it.about }}") }
        document.tools.jobs.drop()
        variants.rename("Low power", "Quiet")
        assertEquals("Quiet", variants.chosen)
        variants.copy("Quiet")
        assertEquals(listOf("not fitted", "4.7 k"), variants.parts("Quiet 2").map { it.inWords })
        assertEquals(setOf("Quiet", "Quiet 2"), document.project.loadSchematic()?.settings?.variants?.keys)
        variants.remove("Quiet 2")
        variants.chosen = "Quiet"
        variants.fit(variants.parts().first(), isFitted = true)
        variants.setValue(variants.parts().last(), variants.parts("").last().value)
        assertTrue(variants.parts().none { it.differs })
        matching { assertTrue(rows.isEmpty()) }
    }

    @Test
    fun aBoardSaysHowLargeItIs() {
        assertEquals("40 \u00d7 20 mm, 2 layers", SmallDesign.board().sizeInWords)
        assertEquals("No outline yet, 2 layers", board.sizeInWords)
    }

    private companion object {
        const val FAR = 100_000_000
        const val APART = 200_000
        const val TRIES = 400
        const val SHORT = 25L
    }
}
