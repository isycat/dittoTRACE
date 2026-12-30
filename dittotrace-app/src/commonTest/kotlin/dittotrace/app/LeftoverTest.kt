package dittotrace.app

import dittotrace.board.Footprint
import dittotrace.project.withSchematic
import dittotrace.schematic.Label
import dittotrace.schematic.SchematicItem
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What becomes of the board of a finished design when its schematic is edited. */
class LeftoverTest {
    private val design = Sample.SMALL_CONTROLLER.open(null)
    private val board get() = design.project.readBoard(checkNotNull(design.board))
    private val copper get() = board.items.handles.asList().map { board.items[it] }.filter { it !is Footprint }.mapTo(HashSet()) { it.id }
    private val questions get() = askedFirst(design.leftovers.all)

    private fun compared() = runTest {
        design.shelf.take(design.project)
        design.inStep.look()
        design.inStep.follow(design.project)
        design.inStep.look()
    }

    /** Edits the only sheet: a thing becomes what [edit] says, or goes for null. */
    private fun edit(name: String = "Edit", edit: (SchematicItem) -> SchematicItem?) {
        val schematic = checkNotNull(design.project.loadSchematic())
        val (path, file) = schematic.files.entries.single()
        val items = file.items.edited {
            for (handle in file.items.handles.asList()) edit(file.items[handle]).let { if (it == null) remove(handle) else set(handle, it) }
        }
        design.change(name, design.project.withSchematic(schematic.withFile(path, file.copy(items = items))))
        compared()
    }

    private fun answer(text: String) = runTest {
        LeftoverAnswers(design.leftovers).to(questions).single { it.text == text }.onClick()
        design.leftovers.work()
        design.inStep.follow(design.project)
        design.inStep.look()
    }

    private fun labels() = design.project.loadSchematic()!!.files.values.single().items.let { items ->
        items.handles.asList().map { items[it] }.filterIsInstance<Label>()
    }

    private fun swap() {
        val (a, b) = labels().map { it.content.text }.distinct().let { it[0] to it[1] }
        edit("Swap") { item ->
            when ((item as? Label)?.content?.text) {
                a -> item.copy(content = item.content.copy(text = b))
                b -> item.copy(content = item.content.copy(text = a))
                else -> item
            }
        }
    }

    private fun swapOne(first: String, second: String) {
        val all = labels()
        val names = listOf(first, second)
        val (a, b) = names.map { name -> all.first { it.content.text == name } }.let { it[0] to it[1] }
        edit("Swap ${a.content.text} and ${b.content.text}") { item ->
            when (item) {
                a -> a.copy(content = b.content)
                b -> b.copy(content = a.content)
                else -> item
            }
        }
    }

    @Test
    fun aFinishedDesignAsksNothing() {
        compared()
        assertEquals(emptyList(), questions)
        assertTrue(!design.dirty)
    }

    @Test
    fun swappedNamesAskAboutTheOldTracksAndUndoTakesThatAway() {
        compared()
        val before = copper
        swapOne("PA1", "PA2")
        assertTrue(questions.isNotEmpty())
        assertTrue(design.leftovers.all.all { it.case == LeftoverCase.PIN_MOVED })
        design.undo.undo()
        compared()
        assertEquals(emptyList(), questions)
        design.undo.redo()
        compared()
        assertTrue(questions.isNotEmpty())
        assertEquals(before, copper)
        answer("Remove")
        assertEquals(emptyList(), questions)
        assertTrue(copper.size < before.size && before.containsAll(copper))
        design.undo.undo()
        compared()
        assertEquals(before, copper)
        assertTrue(questions.isNotEmpty())
    }

    /** One of the names stands at a wire with more on it, so that one net takes a pin of the other and its name. */
    @Test
    fun aNetWhosePinsPartIsNotSaidToBeGone() {
        compared()
        swapOne("PA1", "LIGHT")
        assertEquals("Remove the track to U1 pin 11?", askedOf(questions).title)
        assertEquals("The pin isn\u2019t on PA1 any more, but the track still joins them", askedOf(questions).about)
        answer("Remove")
        assertEquals(emptyList(), questions)
        assertTrue(!design.leftovers.asked.any())
    }

    @Test
    fun aNameThatIsAnotherEverywhereAsksNothing() {
        compared()
        val before = design.project
        val all = copper
        swap()
        assertEquals(all, copper)
        design.undo.undo()
        assertEquals(before, design.project)
    }

    @Test
    fun aPartThatIsGoneIsAskedAboutWithItsNets() {
        compared()
        val before = copper
        val symbol = design.project.loadSchematic()!!.files.values.single().items.let { items ->
            items.handles.asList().map { items[it] }.filterIsInstance<dittotrace.schematic.Symbol>()
        }
        for (one in symbol) {
            edit { it.takeIf { it.id != one.id } }
            if (questions.isNotEmpty()) assertTrue(askedOf(questions).title.startsWith("Remove "))
            design.undo.undo()
        }
        compared()
        assertEquals(before, copper)
        assertEquals(emptyList(), questions)
        val part = board.all<Footprint>().maxBy { it.pads.size }
        edit { item -> item.takeIf { "${it.id}" != "${part.origin.path.steps.last()}" } }
        answer("Keep")
        assertEquals(before, copper)
        assertTrue(design.leftovers.all.isNotEmpty(), "Keep is only for now")
        answer("Remove")
        assertEquals(emptyList(), design.leftovers.all.map { rowOf(it, false) })
        assertTrue(board.all<Footprint>().none { it.id == part.id })
    }

    @Test
    fun whatLosesNothingIsDoneInTheSameStep() {
        compared()
        val before = design.project
        val part = board.all<Footprint>().first { it.reference.startsWith("R") }
        design.changePart(checkNotNull(design.project.loadSchematic()!!.keyOf(part.origin.path)), "Value", texts = mapOf("Value" to "47k"))
        compared()
        assertEquals("47k", board.all<Footprint>().single { it.id == part.id }.value)
        assertEquals(0, design.inStep.steps.values.single().told.size)
        design.undo.undo()
        assertEquals(before, design.project)
        compared()
        assertEquals(part.value, board.all<Footprint>().single { it.id == part.id }.value)
        design.undo.redo()
        assertEquals("47k", board.all<Footprint>().single { it.id == part.id }.value)
    }
}
