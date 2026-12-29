package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Answer
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Prompt
import dittotrace.board.Nets
import dittotrace.board.Track
import dittotrace.board.TrackArc
import dittotrace.board.Via
import dittotrace.board.view.PadItem
import dittotrace.board.view.PlacedItem
import dittotrace.geometry.collides

/** Copper of the net [own] that a drag of [what] laid on [on], which is of the net [other]. */
internal class NetTouch(val what: String, val own: String, val other: String, val on: String)

/** Asks about nets that a drag on the board made touch. */
internal class BoardJoins(private val document: DesignDocument) {
    /** What touches since the last drag, until it is answered for or the design changes again. */
    var asked: NetTouch? by mutableStateOf(null)
        private set

    /** Asks about what [edit] makes touch, which puts [items] elsewhere. */
    fun watch(items: Set<Int>, edit: () -> Unit) {
        val before = document.openBoard?.takeIf { document.wishes[Wishes.Wish.ASKS_TO_JOIN] } ?: return edit()
        edit()
        val after = document.openBoard?.takeIf { it !== before } ?: return
        asked = after.touched(items, before)
    }

    fun leave() {
        asked = null
    }

    fun putBack() {
        if (asked != null) document.undo.undo()
        leave()
    }

    /** The first two nets whose copper touches where [items] are now, and did not [before]. */
    private fun OpenBoard.touched(items: Set<Int>, before: OpenBoard): NetTouch? {
        val known = before.touches(items).mapTo(HashSet()) { (a, b) -> a.net to b.net }
        val (own, other) = touches(items).firstOrNull { (a, b) -> (a.net to b.net) !in known } ?: return null
        fun name(net: Int) = view.board.nets.name(net).removePrefix("/")
        return NetTouch(nameOf(document, setOf(own.key.handle)), name(own.net), name(other.net), other.inWords())
    }

    private fun OpenBoard.touches(items: Set<Int>): Sequence<Pair<PlacedItem, PlacedItem>> =
        items.asSequence().flatMap { copperOf(it) }.filter { it.net != Nets.NONE }.flatMap { own ->
            own.layers.filter { it.isCopper }.asSequence().flatMap { layer ->
                val shape = own.shape(layer)
                val near = ArrayList<PlacedItem>()
                view.forEach(layer, own.box) { if (it.isOfNet && it.net != own.net && it.key.handle !in items) near += it }
                near.filter { other -> shape != null && other.shape(layer)?.let { shape.collides(it) } == true }.map {
                    own to
                        it
                }
            }
        }

    private val PlacedItem.isOfNet get() = net != Nets.NONE && (this is PadItem || item.isTrackOrVia)

    private fun PlacedItem.inWords(): String = when (item) {
        is Track, is TrackArc -> "a track"
        is Via -> "a via"
        else -> "a pad"
    }
}

/** The question whether nets shall touch that the last drag laid on each other. Any other edit leaves them so. */
@Composable
internal fun TouchQuestion(document: DesignDocument, modifier: Modifier) {
    val joins = document.boardJoins
    val touch = joins.asked ?: return
    Prompt(
        "Join ${touch.own} and ${touch.other}?",
        listOf(Answer("Put it back", onClick = joins::putBack), Answer("Join them", onClick = joins::leave)),
        modifier,
        about = "${touch.what} now touches ${touch.on} of ${touch.other}",
        icon = DittoIcons.Warning,
    )
}
