package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import com.isycat.compose.ditto.Vec3
import dittotrace.board.Footprint
import dittotrace.board.ItemKey
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye
import dittotrace.painting.SolidMesh
import dittotrace.painting.SolidPart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What is chosen while the main button is held still and after it, with the events that a mouse gives. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class HoldingTest {
    private val document = SmallDesign.document(SmallDesign.pair()).also {
        it.take(OpenBoard.of(it.project, checkNotNull(it.board)), it.project)
    }
    private val open = checkNotNull(document.openBoard)
    private val choice = document.tools.choice
    private val parts = open.view.board.let { board -> board.all<Footprint>().map { board.handles.getValue(it.id) } }

    /** A mouse over a view of 400 by 300 pixels that [hears] it. */
    private inner class Mouse(hears: suspend PointerInputScope.() -> Unit) {
        private val clock = TestCoroutineScheduler()
        private val scene = ImageComposeScene(SIZE.first, SIZE.second, coroutineContext = UnconfinedTestDispatcher(clock)) {
            Box(Modifier.fillMaxSize().pointerInput(Unit) { hears() })
        }.also { it.render() }

        private fun send(type: PointerEventType, at: Offset, isDown: Boolean) = scene.sendPointerEvent(
            type,
            at,
            timeMillis = clock.currentTime,
            buttons = PointerButtons(isPrimaryPressed = isDown),
            button = PointerButton.Primary.takeIf { type != PointerEventType.Move },
        )

        fun down(at: Offset) {
            send(PointerEventType.Move, at, false)
            send(PointerEventType.Press, at, true)
        }

        fun move(to: Offset) = send(PointerEventType.Move, to, true)

        fun up(at: Offset) = send(PointerEventType.Release, at, false)

        fun rest(millis: Long) = clock.advanceTimeBy(millis)
    }

    private val sight = document.sight.also { it.eye = FlatEye(20.0, 10.0, 0.1) }
    private var listed: List<Under> = emptyList()
    private val overBoard = Mouse { handles(sight, { document.tools }) { _, things -> listed = things } }

    private fun pixel(x: Double, y: Double) =
        Offset(((x - 20) / 0.1 + SIZE.first / 2).toFloat(), ((y - 10) / 0.1 + SIZE.second / 2).toFloat())

    @Test
    fun aHeldPressChoosesNothingBeforeARowIsClicked() {
        val (left, right) = parts
        choice.choose(setOf(right))
        val at = pixel(10.0, 10.0)
        overBoard.down(at)
        overBoard.rest(LONG)
        assertTrue(listed.size > 1)
        assertEquals(setOf(right), choice.items)
        overBoard.up(at)
        assertEquals(setOf(right), choice.items)
        assertNull(choice.pad)
        listed.last().choose(false)
        assertEquals(setOf(left), choice.items)
    }

    @Test
    fun aShortPressChoosesAndADragAfterHoldingCarries() {
        val (left, right) = parts
        val at = pixel(10.0, 10.0)
        overBoard.down(at)
        overBoard.rest(SHORT)
        assertTrue(choice.items.isEmpty())
        overBoard.up(at)
        assertEquals(setOf(left), choice.items)
        val other = pixel(30.0, 10.0)
        overBoard.rest(LONG)
        overBoard.down(other)
        overBoard.rest(LONG)
        overBoard.move(other + Offset(0f, 30f))
        assertTrue(listed.isEmpty())
        assertEquals(setOf(right), choice.items)
        overBoard.up(other + Offset(0f, 30f))
        assertEquals(Point(30_000_000, 13_000_000), (checkNotNull(document.openBoard).view[ItemKey(right)]?.item as Footprint).at)
    }

    @Test
    fun aLongPressOnNothingLetsGoOfWhatIsChosen() {
        choice.choose(parts.toSet())
        val at = pixel(20.0, 16.0)
        overBoard.down(at)
        overBoard.rest(LONG)
        overBoard.up(at)
        assertTrue(listed.isEmpty() && choice.items.isEmpty())
    }

    @Test
    fun aHeldPressInSpaceChoosesNothingEither() {
        val solid = open.solid
        val space = SolidSight()
        space.painting = solid
        space.eye = SolidEye.around(solid.width, solid.depth, SIZE.first, SIZE.second)
        // A triangle over the board, as no part of this one has a body.
        val corners = listOf(0f to 0f, 4f to 0f, 0f to 4f).flatMap { (x, z) ->
            listOf(x, HEIGHT, z).map { it.toRawBits() } + List(SolidMesh.NUMBERS - 3) { 0 }
        }
        val (low, high) = SolidPart.Corner(0.0, HEIGHT.toDouble(), 0.0) to SolidPart.Corner(4.0, HEIGHT.toDouble(), 4.0)
        val part = SolidPart(parts.first(), SolidMesh(corners.toIntArray(), intArrayOf(0, 1, 2)), 1.0, true, low, high)
        val hand = SolidHand(document, space) { listOf(part) }
        val mouse = Mouse { hand.presses(this) }
        val top = Vec3(1.0, HEIGHT.toDouble(), 1.0)
        val at = assertNotNull(space.eye?.at(top))
        mouse.down(at)
        mouse.rest(LONG)
        mouse.up(at)
        assertTrue(choice.items.isEmpty())
        assertNotNull(hand.held).things.first().choose(false)
        assertEquals(setOf(part.handle), choice.items)
        hand.close()
        choice.choose(emptySet())
        mouse.rest(LONG)
        mouse.down(at)
        mouse.up(at)
        assertEquals(setOf(part.handle), choice.items)
    }

    private companion object {
        val SIZE = 400 to 300
        const val HEIGHT = 5f
        const val LONG = 600L
        const val SHORT = 100L
    }
}
