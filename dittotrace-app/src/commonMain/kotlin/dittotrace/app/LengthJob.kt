package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.isycat.compose.ditto.PanelSpec
import dittotrace.board.Board
import dittotrace.board.TrackArc
import dittotrace.board.TrackSegment
import dittotrace.board.editing.Alike
import dittotrace.board.generators.withMatchedLengths
import dittotrace.board.lengths.NetList
import dittotrace.board.rules.RuleBook
import dittotrace.board.rules.partner
import dittotrace.geometry.Point
import dittotrace.geometry.Segment
import dittotrace.routing.MeanderSettings
import dittotrace.work.StopSign
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

/** What the lengths of nets are matched to and how the waves look that make tracks longer. */
internal data class LengthWishes(
    /** Whether only the two nets of each pair are matched with each other. */
    val isInsidePairs: Boolean = false,

    /** The net whose length the others are to have, or null for the longest. */
    val model: Int? = null,
    val followsResistors: Boolean = true,

    /** Lengths that differ by no more than this match. */
    val within: Int = WITHIN,
    val waves: MeanderSettings = MeanderSettings(),

    /** Where the waves of a net go whose frame was pulled. */
    val places: Map<Int, Segment> = emptyMap(),
) {
    private companion object {
        const val WITHIN = 500_000
    }
}

/** How long a net is: [before], and [now] with the waves it got. */
internal class LengthRow(val net: Int, val name: String, val before: Double, val now: Double, val wanted: Double, val within: Int) {
    val matches: Boolean get() = now >= wanted - within
    val added: Double get() = now - before
    val missing: Double get() = wanted - now
}

/** Gives [nets] of [open] the same length, with waves in the tracks of those that are shorter. */
internal class LengthJob(private val document: DesignDocument, private val open: OpenBoard, private val nets: List<Int>) : WaveJob {
    var wishes: LengthWishes by mutableStateOf(LengthWishes(isInsidePairs = nets.size == 2 && open.rules.facts.partner(nets[0]) == nets[1]))

    override var waves: MeanderSettings
        get() = wishes.waves
        set(value) {
            wishes = wishes.copy(waves = value)
        }
    override var places: Map<Int, Segment>
        get() = wishes.places
        set(value) {
            wishes = wishes.copy(places = value)
        }

    override var frames: Map<Int, WaveFrame> by mutableStateOf(emptyMap())
        private set

    var rows: List<LengthRow> by mutableStateOf(emptyList())
        private set

    override var shown: OpenBoard? by mutableStateOf(null)
        private set

    /** Whether any two of the nets are a pair. */
    val hasPairs: Boolean = nets.any { open.rules.facts.partner(it) in nets }

    /** Whether any net goes on behind a resistor. */
    val hasChains: Boolean get() = open.nets.nets.any { it.net in nets && it.chain.isNotEmpty() }

    val names: List<Pair<Int, String>> = nets.map { it to open.view.board.nets.name(it).removePrefix("/") }

    /** What the nets have in common in their names. */
    val title: String = nets.map { Alike.groupOfNet(open.view.board.nets.name(it)) }.distinct().singleOrNull()
        ?.removePrefix("/")?.trimEnd('_', '-') ?: "${nets.size} nets"

    override val status: List<String>
        get() = buildList {
            val short = rows.count { !it.matches }
            add(
                "${rows.count { it.matches }} of ${nets.size} match" +
                    if (short > 0) ", $short ${if (short == 1) "has" else "have"} no room" else "",
            )
        }

    // While a frame is pulled, the waves come after it as fast as they can be laid.
    override suspend fun work() = snapshotFlow { wishes }.conflate().collect { wishes ->
        val (after, found) = beside { stop -> matched(open.rules, wishes, stop) }
        val laid = after.facts.board
        frames = withContext(Background) { laid.waveFrames(open.view.board, wishes.places) }.keeping(frames, wishes.places)
        shown = if (after === open.rules) null else open.with(after)
        rows = found
    }

    private fun matched(rules: RuleBook, wishes: LengthWishes, stop: StopSign): Pair<RuleBook, List<LengthRow>> {
        val before = lengths(open.nets, wishes)
        val wanted = goals(before, wishes)
        var book = rules
        for (net in nets) {
            stop.check()
            val has = before.getValue(net)
            val goal = wanted.getValue(net)
            if (goal - has <= wishes.within) continue
            // The kernel counts what comes after a resistor. Where that is not asked for, it is asked to reach so much more.
            val behind = lengths(open.nets, wishes.copy(followsResistors = true)).getValue(net) - has
            val match = book.withMatchedLengths(listOf(net), (goal + behind).toLong(), wishes.waves, places = wishes.places)
            if (match.short.isEmpty()) book = book.after(match.board)
        }
        val now = if (book === rules) before else lengths(open.nets.after(book.facts), wishes)
        return book to nets.map { net ->
            LengthRow(
                net,
                names.first {
                    it.first == net
                }.second,
                before.getValue(net),
                now.getValue(net),
                wanted.getValue(net),
                wishes.within,
            )
        }
    }

    private fun lengths(list: NetList, wishes: LengthWishes): Map<Int, Double> {
        val chains = if (wishes.followsResistors) list.chains.associateBy { it.name } else emptyMap()
        return nets.associateWith { net -> list[net]?.let { chains[it.chain]?.length ?: it.length.total } ?: 0.0 }
    }

    private fun goals(lengths: Map<Int, Double>, wishes: LengthWishes): Map<Int, Double> = lengths.mapValues { (net, own) ->
        if (wishes.isInsidePairs) {
            maxOf(own, lengths[open.rules.facts.partner(net)] ?: 0.0)
        } else {
            lengths[wishes.model] ?: lengths.values.max()
        }
    }

    fun apply() {
        shown?.let { document.tools.choice.keep("Match lengths", it.view.board) }
        cancel()
    }

    override fun cancel() = document.tools.jobs.leave(this)

    /** The middle of the waves that [row] got, or else of its longest track. */
    fun placeOf(row: LengthRow): Point? = (shown ?: open).view.board.middleOf(row.net, open.view.board)

    override fun panels(): List<PanelSpec> = if (rows.isEmpty()) {
        emptyList()
    } else {
        listOf(PanelSpec(LENGTHS, title, onRename = null, icon = PartIcons.Lengths) { LengthRows(this@LengthJob, document) })
    }

    @Composable
    override fun Panel() = LengthPanel(this)
}

/** The middle of the tracks of [net] that weren't there [before], or else of all of them. */
internal fun Board.middleOf(net: Int, before: Board): Point? = placesOf(net, before).ifEmpty { placesOf(net, null) }.middle()

/** The highest place of the tracks of [net] that weren't there [before], in the middle of all that are as high. */
internal fun Board.topOf(net: Int, before: Board): Point? {
    val places = placesOf(net, before).ifEmpty { placesOf(net, null) }
    val top = places.minOfOrNull { it.y } ?: return null
    return places.filter { it.y - top < AS_HIGH }.middle()
}

/** Places of a board that differ by less than this, in nanometres, are as high as each other. */
private const val AS_HIGH = 10_000

private fun Board.placesOf(net: Int, without: Board?): List<Point> = buildList {
    items.forEach { handle, item ->
        if (without != null && without.items.find(handle) === item) return@forEach
        when (item) {
            is TrackSegment -> if (item.net == net) add(Point((item.start.x + item.end.x) / 2, (item.start.y + item.end.y) / 2))
            is TrackArc -> if (item.net == net) add(item.mid)
            else -> Unit
        }
    }
}

private fun List<Point>.middle(): Point? = if (isEmpty()) {
    null
} else {
    Point((minOf { it.x } + maxOf { it.x }) / 2, (minOf { it.y } + maxOf { it.y }) / 2)
}
