package dittotrace.app

import dittotrace.board.Footprint
import dittotrace.board.Track
import dittotrace.board.TrackSegment
import dittotrace.board.edited
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.Uuid
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BoardChoiceTest {
    private val document = SmallDesign.document().also { it.take(OpenBoard.of(it.project, checkNotNull(it.board)), it.project) }
    private val choice = document.tools.choice

    private val left = Point(SmallDesign.LEFT, SmallDesign.MIDDLE)
    private val right = Point(SmallDesign.RIGHT, SmallDesign.MIDDLE)
    private val empty = Point(SmallDesign.LEFT + 5_000_000, SmallDesign.MIDDLE - 5_000_000)
    private val places get() = checkNotNull(document.openBoard).view.board.all<Footprint>().map { it.at }.toSet()

    @Test
    fun aPressChoosesTheWholeFootprintAndOneOnNothingLetsGo() {
        choice.press(left, REACH)
        assertEquals(1, choice.items.size)
        choice.press(right, REACH, adds = true)
        assertEquals(2, choice.items.size)
        choice.press(left, REACH, adds = true)
        assertEquals(1, choice.items.size)
        choice.press(empty, REACH)
        assertTrue(choice.items.isEmpty())
    }

    @Test
    fun aDoublePressTakesThePadUnderTheEndOfATrack() {
        choice.press(left, REACH)
        val part = choice.items
        val board = checkNotNull(document.openBoard).view.board
        val net = checkNotNull(board.nets.find("/A"))
        val track = TrackSegment(Uuid.ofName("track"), left, right, 250_000, Layer.FRONT_COPPER, net = net)
        choice.keep("Track", board.edited { add(track) })
        choice.press(left, REACH)
        val chosen = choice.items
        assertTrue(chosen != part, "The track lies in the pad and is thinner")
        choice.press(left, REACH, goesIn = true)
        assertEquals(part to 0, choice.items to choice.pad)
        val between = Point(left.x + 3_000_000, left.y)
        choice.press(between, REACH)
        choice.press(between, REACH, goesIn = true)
        assertEquals(chosen to null, choice.items to choice.pad)
    }

    @Test
    fun aFrameToTheRightTakesWhatIsInsideAndOneToTheLeftWhatItTouches() {
        val across = Point(SmallDesign.LEFT, SmallDesign.MIDDLE + 5_000_000)
        choice.lift(Point(1_000_000, empty.y), REACH)
        choice.carry(across)
        choice.letGo()
        assertTrue(choice.items.isEmpty())
        choice.lift(across, REACH)
        choice.carry(Point(1_000_000, empty.y))
        choice.letGo()
        assertEquals(1, choice.items.size)
    }

    @Test
    fun netsThatADragLaysOnEachOtherAreAskedAbout() {
        val other = Point((SmallDesign.LEFT + SmallDesign.RIGHT) / 2, SmallDesign.MIDDLE)
        choice.lift(left, REACH)
        choice.carry(other)
        choice.letGo()
        assertEquals("A" to "B", document.boardJoins.asked?.run { own to this.other })
        assertTrue(left !in places)
        document.boardJoins.takeBack()
        assertEquals(null, document.boardJoins.asked)
        assertTrue(
            left in checkNotNull(OpenBoard.of(document.project, checkNotNull(document.board))).view.board.all<Footprint>().map {
                it.at
            },
        )
    }

    private fun key(id: String) = document.tools.keyActions.first { it.id.endsWith(".$id") }

    @Test
    fun keysActOnWhatIsUnderThePointer() {
        document.tools.hover(empty)
        assertTrue(!key("turn").enabled())
        document.tools.hover(left)
        assertEquals("Part", document.tools.pointing.label?.substringBefore(","))
        assertTrue(key("turn").enabled())
        key("lock").run()
        assertTrue(document.tools.edits.isLocked)
        assertEquals(1, choice.items.size)
        document.tools.hover(right)
        key("route").run()
        assertTrue(document.tools.route?.sketch != null)
        assertEquals(null, document.tools.pointing.over)
    }

    @Test
    fun keysNeedAChoiceWhereThePointerIsNotAsked() {
        document.wishes[Wishes.Wish.AT_POINTER] = false
        document.tools.hover(left)
        assertTrue(!key("turn").enabled())
    }

    @Test
    fun aDoublePressChoosesThePadAndItsPanelChangesIt() {
        choice.press(left, REACH)
        choice.press(left, REACH)
        assertEquals(null, choice.chosenPad)
        choice.press(left, REACH, goesIn = true)
        val chosen = checkNotNull(choice.chosenPad)
        assertEquals(PadSides.FRONT, PadSides.of(chosen.pad))
        choice.changePad(chosen) { on(PadSides.THROUGH) }
        val through = checkNotNull(choice.chosenPad).pad
        assertTrue(through.hasHole && Layer.BACK_COPPER in through.layers)
        choice.changePad(checkNotNull(choice.chosenPad)) { on(PadSides.FRONT) }
        assertEquals(chosen.pad.layers, checkNotNull(choice.chosenPad).pad.layers.copper)
        choice.press(left, REACH)
        assertEquals(null, choice.chosenPad)
        assertEquals(1, choice.items.size)
    }

    @Test
    fun pressesWithNextGoThroughWhatLiesThere() {
        choice.press(left, REACH)
        val part = choice.items
        choice.press(left, REACH, next = true)
        assertEquals(part, choice.items)
        assertTrue(choice.chosenPad != null)
        choice.press(left, REACH, next = true)
        assertEquals(part to null, choice.items to choice.chosenPad)
    }

    @Test
    fun whatIsCarriedMovesInOneStep() {
        val way = Point(0, 3_000_000)
        choice.lift(left, REACH)
        choice.carry(left + way)
        assertEquals(way, choice.carried)
        choice.letGo()
        assertTrue(left + way in places)
        document.undo.undo()
        assertTrue(
            document.project.let {
                OpenBoard.of(it, checkNotNull(document.board))
            }.view.board.all<Footprint>().any { it.at == left },
        )
    }

    @Test
    fun whatIsCarriedComesOntoTheGrid() {
        val beside = Point(210_000, 130_000)
        choice.lift(left + beside, REACH)
        choice.carry(left + beside + Point(1_020_000, 2_960_000))
        assertEquals(Point(1_000_000, 3_000_000), choice.carried)
    }

    @Test
    fun tracksFollowWhatIsCarried() {
        val tool = document.tools
        tool.takeRoute()
        listOf(left, Point(SmallDesign.LEFT + 5_000_000, SmallDesign.MIDDLE - 4_000_000), right).forEach {
            checkNotNull(tool.route).press(it, REACH, Layer.FRONT_COPPER)?.let { made ->
                document.change("Route a track", checkNotNull(document.openBoard).with(made))
            }
        }
        tool.putAway()
        assertTrue(checkNotNull(document.openBoard).missing.isEmpty())
        val to = left + Point(0, 3_000_000)
        val besideTheTrack = Point(-350_000, 350_000)
        choice.lift(left + besideTheTrack, REACH)
        choice.carry(to + besideTheTrack)
        assertTrue(choice.tracks.first.any { to in it.points })
        assertTrue(choice.tracks.second.isNotEmpty())
        choice.letGo()
        val open = checkNotNull(document.openBoard)
        assertTrue(open.missing.isEmpty())
        assertTrue(open.view.board.all<Track>().any { to in listOf(it.start, it.end) })
    }

    @Test
    fun aMissingLinkFollowsWhatIsCarried() {
        val open = checkNotNull(document.openBoard)
        val way = Point(0, 3_000_000)
        assertEquals(setOf(left, right), open.missing.single().run { setOf(from, to) })
        choice.lift(left, REACH)
        val ends = open.missing.endsWhile(choice.items, way) { open.rules.facts.connectivity.value }
        assertEquals(setOf(left + way, right), ends.values.single().toSet())
    }

    @Test
    fun whatIsPutBackStays() {
        choice.lift(left, REACH)
        choice.carry(right)
        assertTrue(choice.putBack())
        assertFalse(choice.putBack())
        assertTrue(left in places)
    }

    @Test
    fun whatIsDeletedIsNotChosen() {
        choice.press(left, REACH)
        document.tools.edits.delete()
        assertFalse(left in places)
        assertTrue(choice.items.isEmpty())
    }

    private companion object {
        const val REACH = 100_000
    }

    @Test
    fun aHoleIsCalledSoAndStaysBareWhenItGrows() {
        val put = NewThings(checkNotNull(document.openBoard), Layer.FRONT_COPPER, null).put(PutKind.HOLE, listOf(empty))
        document.keepNew("Hole", checkNotNull(put.board))
        assertEquals("Hole", nameOf(document, choice.items))
        choice.press(empty, REACH, goesIn = true)
        val wide = 5_000_000
        choice.changePad(checkNotNull(choice.chosenPad)) { drilled(wide) }
        val stack = checkNotNull(choice.chosenPad).pad.stack
        assertEquals(listOf(Point(wide, wide), Point(wide, wide)), listOf(stack.drill?.size, stack.main.size))
    }
}
