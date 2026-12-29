package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.Tone
import dittotrace.board.Board
import dittotrace.board.Track
import dittotrace.board.view.PlacedItem
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.geometry.Segment
import dittotrace.geometry.distanceTo
import dittotrace.geometry.squaredDistanceTo
import dittotrace.painting.FlatEye
import dittotrace.routing.Router
import dittotrace.routing.RoutingSettings
import dittotrace.routing.itemOf
import dittotrace.routing.startSpreading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/** Moves the chosen [tracks] of [open] apart. The one in the middle stays, and those beside it make way along it. */
internal class SpreadJob(private val document: DesignDocument, private val open: OpenBoard, private val tracks: List<PlacedItem>) :
    BoardJob {
    /** How much is to be free between a track and the next. */
    var apart: Int by mutableStateOf(APART)

    /** Whether the tracks can't go so far apart. */
    var hasNoRoom: Boolean by mutableStateOf(false)
        private set

    /** Whether there is nothing to do, as the tracks are so far apart already. */
    var isApart: Boolean by mutableStateOf(false)
        private set

    override var shown: OpenBoard? by mutableStateOf(null)
        private set

    private val count = tracks.map { it.net }.distinct().size

    override val status: List<String> get() = listOf("Spreading ${many(count, "track")}")

    override suspend fun work() = snapshotFlow { apart }.collectLatest { apart ->
        val already = open.view.board.isSpread(apart)
        val after = if (already) null else withContext(Dispatchers.Default) { spread(apart) }
        shown = after
        isApart = already
        hasNoRoom = !already && after == null
    }

    /**
     * The board with the tracks so far [apart], or null where one can't go there. Tracks that end beside each other, as at pads, need some
     * way to come apart, so the first and last of it are left out where all of it can't be, and as little of it as will do.
     */
    private fun spread(apart: Int): OpenBoard? {
        val others = tracks.filter { it.net != stays.net }
        val step = others.map { it.net }.distinct().size * (apart + others.maxOf { it.widthOfTrack })
        val part = tracks.filter { it.net == stays.net }.maxOf { max(it.box.width, it.box.height).toInt() } / PARTS
        val ways = (0..TRIES).map { it * step } + (1..PARTS / 2).map { it * part }
        return ways.distinct().sorted().firstNotNullOfOrNull { spread(apart, others, it) }
    }

    /** The one in the middle, which stays. */
    private val stays: PlacedItem = tracks.map { it.box }.reduce(Box::merged).center.let { middle ->
        tracks.minBy { it.box.center.squaredDistanceTo(middle) }
    }

    /** Whether the others are so far [apart] from the one that stays, where they were chosen. */
    private fun Board.isSpread(apart: Int): Boolean {
        val kept = tracks.filter { it.net == stays.net }.mapNotNull { it.item as? Track }
        return tracks.filter { it.net != stays.net }.all { other ->
            val piece = other.item as? Track ?: return@all true
            val beside = kept.map { Segment(it.start, it.end).nearestPoint(Segment(piece.start, piece.end).center) }
            var least = Double.MAX_VALUE
            items.forEach { _, item ->
                if (item is Track && item.net == other.net && item.layer == piece.layer) {
                    least = minOf(least, beside.minOf { it.distanceTo(Segment(item.start, item.end).nearestPoint(it)) } - item.width / 2)
                }
            }
            least >= apart + stays.widthOfTrack / 2 - ROUNDING
        }
    }

    private fun spread(apart: Int, others: List<PlacedItem>, leftOut: Int): OpenBoard? {
        val router = Router(open.rules, RoutingSettings(spreadDistance = apart))
        val sides = tracks.filter { it.net == stays.net }.mapNotNull { (it.item as? Track)?.run { Segment(start, end) } }
        val ends = sides.flatMap { listOf(it.a to it, it.b to it) }
        val (first, last) = ends.flatMap { a -> ends.map { b -> a to b } }.maxBy { (a, b) -> a.first.squaredDistanceTo(b.first) }
        val from = first.second.inside(first.first, leftOut, sides.size)
        val to = last.second.inside(last.first, leftOut, sides.size)
        if (from == null || to == null) return null
        val root = router.itemOf(open.placed(setOf(stays.key.handle)).single())
        val pieces = others.mapNotNull(router::itemOf)
        val isSpread = router.startSpreading(from, root, pieces) == null && router.move(to)
        return if (isSpread) router.apply { commit() }.book.let(open::with).takeIf { it.view.board.isSpread(apart) } else null
    }

    /** The place on this [way] from its [end], or null where the others of [count] would be left out too. */
    private fun Segment.inside(end: Point, way: Int, count: Int): Point? {
        val length = a.distanceTo(b)
        if (way >= if (count == 1) length / 2 else length) return null
        val other = if (end == a) b else a
        val share = way / length
        return Point(end.x + ((other.x - end.x) * share).roundToInt(), end.y + ((other.y - end.y) * share).roundToInt())
    }

    private val PlacedItem.widthOfTrack get() = (item as? Track)?.width ?: 0

    fun apply() {
        shown?.let { document.tools.choice.keep("Spread tracks", it.view.board) }
        cancel()
    }

    override fun cancel() = document.tools.jobs.leave(this)

    @Composable
    override fun Panel() = OneOffPanel(
        "Spread tracks",
        ::apply,
        ::cancel,
        icon = DittoIcons.Spacer,
        enabled = shown != null,
        why = "There is no room for them that far apart",
    ) {
        PropertyRows {
            PropertyRow("Apart") {
                NumberField(
                    apart / FlatEye.BOARD_UNITS,
                    { if (it > 0) apart = (it * FlatEye.BOARD_UNITS).roundToInt() },
                    "Apart",
                    Modifier.weight(1f),
                    unit = Measure.Millimetres,
                    step = STEP,
                )
            }
        }
        if (isApart) NoticeBar("They are so far apart already", tone = Tone.Quiet, inPanel = true)
        if (hasNoRoom) NoticeBar("No room to go so far apart", tone = Tone.Warning, inPanel = true)
    }

    private companion object {
        const val APART = 500_000
        const val STEP = 0.05
        const val TRIES = 3

        /** Into how many parts the track that stays is cut to find how much of it is left out. */
        const val PARTS = 40
        const val ROUNDING = 1_000
    }
}
