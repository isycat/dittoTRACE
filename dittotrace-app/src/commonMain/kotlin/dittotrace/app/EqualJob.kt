package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.isycat.compose.ditto.PanelSpec
import dittotrace.board.generators.withEqualLengths
import dittotrace.board.lengths.EqualNets
import dittotrace.board.rules.partner
import dittotrace.geometry.Point
import dittotrace.geometry.Segment
import dittotrace.nets.NetClass
import dittotrace.routing.MeanderSettings
import dittotrace.routing.TuneMode
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

/** Makes [nets] of [open] as long as the rule of their [group] asks, with waves in those that are too short. The waves follow that rule. */
internal class EqualJob(
    private val document: DesignDocument,
    private val open: OpenBoard,
    val group: NetClass,
    private val nets: Set<Int>,
    mode: TuneMode? = null,
) : WaveJob {
    /** Whether any of the nets has another that it is a pair with. */
    val hasPairs: Boolean = nets.any { open.rules.facts.partner(it) != null }

    /** What gets waves: the track, both of the pair, or the shorter one of the pair. */
    var mode: TuneMode by mutableStateOf(mode ?: usualMode())
    override var waves: MeanderSettings by mutableStateOf(MeanderSettings())
    override var places: Map<Int, Segment> by mutableStateOf(emptyMap())

    /** The nets of the group as they come out. */
    var after: EqualNets? by mutableStateOf(null)
        private set

    /** Those that no waves could be put in, though they are too short. */
    var short: List<Int> by mutableStateOf(emptyList())
        private set

    override var shown: OpenBoard? by mutableStateOf(null)
        private set

    override var frames: Map<Int, WaveFrame> by mutableStateOf(emptyMap())
        private set

    /** The nets that this is about: some of the group, or those of it that got waves. */
    val lit: Set<Int> get() = nets.takeIf { it.size < (after?.nets?.size ?: 0) } ?: frames.keys

    /** What a net may differ by from those that it is compared with. */
    val within: Int?
        get() = group.equalLengths.run { if (mode == TuneMode.SKEW) withinPairs ?: within else within }

    private fun usualMode(): TuneMode = when {
        group.equalLengths.within == null -> TuneMode.SKEW
        group.equalLengths.withinPairs != null && nets.size == 2 && open.rules.facts.partner(nets.first()) in nets -> TuneMode.SKEW
        else -> TuneMode.TRACK
    }

    override val status: List<String>
        get() {
            val name = nets.singleOrNull()?.let(::nameOf) ?: if (nets.size == after?.nets?.size) group.name else many(nets.size, "net")
            return listOfNotNull(name, after?.countInWords)
        }

    fun nameOf(net: Int): String = open.view.board.nets.name(net).removePrefix("/")

    // While a frame is pulled, the waves come after it as fast as they can be laid.
    override suspend fun work() = snapshotFlow { Triple(mode, waves, places) }.conflate().collect { (mode, waves, places) ->
        val (next, match) = withContext(Background) {
            val match = open.rules.withEqualLengths(nets.toList(), waves, mode, places = places)
            (if (match.board === open.view.board) null else open.with(open.rules.after(match.board)).also { it.equalNets() }) to match
        }
        val (framed, equal) = withContext(Background) {
            next?.view?.board?.waveFrames(open.view.board, places).orEmpty() to
                (next ?: open).equalNets().find { it.group == group.name }
        }
        frames = framed.keeping(frames, places)
        shown = next
        after = equal
        short = match.short
    }

    fun apply() {
        shown?.let { document.tools.choice.keep("Match lengths", it.view.board) }
        cancel()
    }

    override fun cancel() = document.tools.jobs.leave(this)

    /** How much was added, and where the top of that is on the board. */
    fun labels(): List<Pair<Point, String>> {
        val now = after ?: return emptyList()
        val before = document.equal.of(group.name)?.nets.orEmpty().associateBy { it.net }
        return now.nets.mapNotNull { net ->
            val added = (net.amount ?: return@mapNotNull null) - (before[net.net]?.amount ?: return@mapNotNull null)
            if (!now.words.tells(added)) return@mapNotNull null
            (frames[net.net]?.top ?: (shown ?: open).view.board.topOf(net.net, open.view.board))?.let {
                it to
                    "+${now.words(added)}"
            }
        }
    }

    /** The middle of the waves that [net] got, or else of its tracks. */
    fun placeOf(net: Int): Point? = (shown ?: open).view.board.middleOf(net, open.view.board)

    override fun panels(): List<PanelSpec> {
        val equal = after ?: return emptyList()
        return listOf(
            equalPanel(group, PartIcons.Lengths) {
                EqualRows(equal, nets.takeIf { it.size < equal.nets.size }.orEmpty(), { document.menuOfNet(it.net) }, null)
            },
        )
    }

    @Composable
    override fun Panel() = EqualToolPanel(this, document)
}

/** Opens the panel that makes [nets] as long as the rule of their group asks. */
internal fun DesignDocument.matchEqual(nets: Set<Int>, mode: TuneMode? = null) {
    val open = openBoard ?: return
    val group = open.equalGroupOf(nets) ?: return
    tools.putAway()
    sight.showTracks(emptyList())
    tools.jobs.now = EqualJob(this, open, group, nets, mode)
}
