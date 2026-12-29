package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.ItemKey
import dittotrace.board.NetItem
import dittotrace.board.Track
import dittotrace.board.Via
import dittotrace.board.channels.Channels
import dittotrace.board.editing.DeleteItems
import dittotrace.board.editing.ItemProperty
import dittotrace.board.editing.PropertyBearer
import dittotrace.board.editing.SetProperty
import dittotrace.board.editing.TrackCleaning
import dittotrace.board.editing.cleaned
import dittotrace.model.Layer
import dittotrace.routing.Router
import dittotrace.routing.fanOut
import kotlin.random.Random

/** What the menus of a board do with its tracks, those of what is chosen or all. */
internal class TrackEdits(private val document: DesignDocument, private val choice: BoardChoice, private val edits: ChoiceEdits) {
    private val open get() = document.openBoard
    private val board: Board? get() = open?.view?.board

    /** The widths that tracks of the board have, the thinnest first. */
    fun widths(): List<Int> = buildSet { board?.items?.forEach { _, item -> if (item is Track) add(item.width) } }.sorted()

    fun setWidth(width: Int) = choice.edit(SetProperty(bearers(edits.tracks), ItemProperty.LINE_WIDTH, width))

    fun moveTo(layer: Layer) = choice.edit(SetProperty(bearers(edits.tracks), ItemProperty.TRACK_LAYER, layer))

    private fun bearers(items: Set<Int>) = items.mapTo(HashSet()) { PropertyBearer(ItemKey(it)) }

    /** Joins pieces of tracks that go on straight, and takes out what leads nowhere or does nothing. */
    fun tidy() {
        val open = open ?: return
        val all = TrackCleaning(vias = true, merges = true, looseTracks = true, looseVias = true, tracksInPads = true)
        val (after, done) = open.rules.facts.connectivity.value.cleaned(all)
        if (done.isEmpty()) choice.refusal = "There is nothing to tidy" else choice.keep("Tidy tracks", after.board)
    }

    /** Takes the tracks and vias of the [nets] off the board, or all where that is null. Those that are locked stay, and all vias where it [keepsVias]. */
    fun takeOut(nets: Set<Int>?, keepsVias: Boolean = false) {
        val items = HashSet<Int>()
        board?.items?.forEach { handle, item ->
            val isWanted = nets == null || (item as? NetItem)?.net in nets
            val isKind = if (keepsVias) item.isTrackOrVia && item !is Via else item.isTrackOrVia
            if (isKind && !item.isLocked && isWanted) items += handle
        }
        choice.edit(DeleteItems(items))
    }

    /** Lays out like what is chosen the parts elsewhere that are wired like it. */
    fun repeatLayout() {
        val open = open ?: return
        val channels = Channels(open.rules.facts, Random.Default)
        val selection = channels.selection(choice.items)
        val plan = selection.candidates().takeIf { it.isNotEmpty() }?.let(selection::plan)
        if (plan == null || plan.targets.isEmpty()) {
            choice.refusal = "No other parts are wired like these"
        } else {
            choice.keep("Repeat a layout", channels.withRepeated(plan))
        }
    }

    fun fanOut() {
        val open = open ?: return
        val result = Router(open.rules).fanOut(open.placed(choice.items))
        if (result.board === open.view.board) choice.refusal = "No pin has to be fanned out" else choice.keep("Fan out", result.board)
        if (result.noRoom.isNotEmpty()) choice.refusal = "${result.noRoom.size} pins have no room for a via"
    }

    fun chooseNets() {
        choice.choose(open?.tracksOn(edits.nets).orEmpty())
    }
}
