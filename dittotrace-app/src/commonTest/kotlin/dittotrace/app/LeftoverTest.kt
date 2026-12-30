package dittotrace.app

import dittotrace.board.Footprint
import dittotrace.board.Track
import dittotrace.board.Zone
import dittotrace.project.withSchematic
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Label
import dittotrace.schematic.SchematicItem
import dittotrace.schematic.Symbol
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

    @Test
    fun whatWasPutOffIsNotAskedAboutAsAnUndoBringsItBack() {
        compared()
        swapOne("PA1", "PA2")
        design.leftovers.putOff(design.leftovers.all)
        design.undo.undo()
        compared()
        assertEquals(emptyList(), questions)
        design.undo.redo()
        compared()
        assertTrue(questions.isNotEmpty() && design.leftovers.all.all(design.leftovers::isPutOff))
        design.leftovers.opened(checkNotNull(design.board))
        assertTrue(design.leftovers.all.none(design.leftovers::isPutOff))
    }

    @Test
    fun tracksOfANetThatIsGoneGoOnAnotherNet() = runTest {
        compared()
        edit("Remove names") { item -> item.takeIf { (it as? Label)?.content?.text != "PA1" } }
        assertEquals("Remove the tracks of PA1?", askedOf(questions).title)
        design.leftovers.putOn(design.leftovers.all, "/PA2")
        design.leftovers.work()
        assertTrue("/PA1" !in netsWithTracks())
        assertTrue(design.leftovers.all.all { it.case == LeftoverCase.PIN_MOVED })
        design.undo.undo()
        compared()
        assertTrue("/PA1" in netsWithTracks())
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
        design.questions.look()
        assertTrue(!design.leftovers.asked.any())
    }

    /** Most of what was on GND is on another net, and GND is there still, so that nothing on the board says who keeps its area. */
    private fun splitGround() {
        var left = 4
        edit("Split") { item ->
            val value = (item as? Symbol)?.fields?.find { it.kind == FieldKind.VALUE }
            if (value?.text != "GND" || left-- <= 0) return@edit item
            item.copy(fields = item.fields.map { if (it.kind == FieldKind.VALUE) it.withText("AGND") else it })
        }
    }

    private fun netOfArea() = board.run { nets.name(all<Zone>().single().net) }

    @Test
    fun anAreaOfASplitNetIsAskedAboutOnceWhicheverNetKeepsIt() {
        compared()
        for (net in listOf("GND", "AGND")) {
            splitGround()
            val split = design.project
            assertEquals("Which net keeps the GND area?", askedOf(questions).title)
            assertEquals("GND was split, and the area touches pads of both nets.", askedOf(questions).about)
            answer(net)
            assertEquals(net, netOfArea())
            assertTrue(questions.isNotEmpty() && questions.all { it.case == LeftoverCase.PIN_MOVED }, "$net: ${questions.map { it.case }}")
            answer("Remove")
            assertEquals(emptyList(), questions, net)
            design.undo.undo()
            design.undo.undo()
            compared()
            assertEquals(split, design.project)
            assertEquals(listOf(LeftoverCase.SPLIT), questions.map { it.case }, "an answer that was undone is asked for again")
            design.undo.undo()
            compared()
            assertEquals(emptyList(), questions)
        }
    }

    @Test
    fun keptTracksWhoseNameIsUsedAgainAreNotAskedAboutAtOnce() {
        compared()
        edit { item ->
            when ((item as? Label)?.content?.text) {
                "PA1" -> null
                "PB3" -> item.copy(content = item.content.copy(text = "PA1"))
                else -> item
            }
        }
        assertEquals("Remove the tracks of PA1?", askedOf(questions).title)
        assertEquals("Board: The net is gone from the schematic. 18.4 mm of track, 1 via", askedOf(questions, hasSeveral = true).about)
        design.leftovers.pick(questions.single())
        answer("Keep")
        assertEquals(listOf("/PA1_1"), design.leftovers.all.map { it.net })
        assertTrue(design.leftovers.all.all(design.leftovers::isPutOff))
    }

    /** Calls PA1 what PA2 is called, everywhere. */
    private fun join() = edit("Join") { item ->
        if ((item as? Label)?.content?.text == "PA1") item.copy(content = item.content.copy(text = "PA2")) else item
    }

    private fun netsWithTracks() = board.run { all<Track>().mapTo(HashSet()) { nets.name(it.net) } }

    @Test
    fun netsThatBecomeOneAreJoinedOnTheBoardWhereAPersonSaysSo() {
        compared()
        val before = design.project
        join()
        design.questions.look()
        val asked = askedOf(design.leftovers.asked)
        assertEquals("Join PA1 and PA2?", asked.title)
        assertEquals("They have the same name now. 18.4 mm of track and 1 via go to PA2", asked.about)
        assertEquals("Two nets joined" to "PA1 and PA2", rowOf(design.leftovers.all.single(), false))
        assertEquals(listOf("PA1 joins PA2"), design.inStep.steps.values.single().rows.map { it.title })
        assertTrue("/PA1" in netsWithTracks())
        answer("Undo")
        design.questions.look()
        assertEquals(before, design.project)
        assertEquals(emptyList(), design.leftovers.asked)
        design.undo.redo()
        compared()
        design.questions.look()
        answer("Join them")
        assertTrue("/PA1" !in netsWithTracks() && "/PA2" in netsWithTracks())
        assertEquals(emptyList(), questions)
        design.undo.undo()
        compared()
        assertTrue("/PA1" in netsWithTracks())
        // Once something else was done, there is no edit that brought it.
        design.changePart(
            design.project.loadSchematic()!!.keyOf(
                board.all<Footprint>().first {
                    it.reference == "R1"
                }.origin.path,
            )!!,
            "Value",
            texts = mapOf("Value" to "47k"),
        )
        compared()
        assertEquals(listOf("Later", "Join them"), LeftoverAnswers(design.leftovers).to(questions).map { it.text })
    }

    @Test
    fun netsThatWereAgreedToBeOneAreNotAskedAboutAgain() {
        compared()
        join()
        design.leftovers.agree(listOf("/PA1", "/PA2"))
        design.questions.look()
        assertEquals(emptyList(), design.leftovers.asked)
        compared()
        assertTrue("/PA1" !in netsWithTracks())
        design.undo.undo()
        compared()
        assertTrue("/PA1" in netsWithTracks())
        assertEquals(emptyList(), questions)
    }

    @Test
    fun questionsComeInTheOrderInWhichTheyCameUp() {
        compared()
        swapOne("PA1", "PA2")
        design.questions.look()
        val first = design.leftovers.asked
        assertEquals(setOf(LeftoverCase.PIN_MOVED), first.mapTo(HashSet()) { it.case })
        // What would come first if both had come up at once waits.
        edit { item -> item.takeIf { (it as? Label)?.content?.text != "PA3" } }
        design.questions.look()
        assertEquals(first.map { it.key }, design.leftovers.asked.map { it.key })
        design.leftovers.putOff(design.leftovers.asked)
        design.questions.look()
        assertEquals("Remove the tracks of PA3?", askedOf(design.leftovers.asked).title)
        design.leftovers.pick(design.leftovers.all.first { it.key == first.first().key })
        design.questions.look()
        assertEquals(listOf(first.first().key), design.leftovers.asked.map { it.key })
        design.leftovers.putOff(design.leftovers.asked)
        design.questions.look()
        design.leftovers.putOff(design.leftovers.asked)
        design.questions.look()
        assertEquals(emptyList(), design.leftovers.asked)
        assertTrue(!design.questions.isAsking && design.leftovers.all.isNotEmpty())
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
            items.handles.asList().map { items[it] }.filterIsInstance<Symbol>()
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
