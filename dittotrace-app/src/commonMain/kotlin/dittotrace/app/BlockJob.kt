package dittotrace.app

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.ScrollColumn
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.SwitchRow
import dittotrace.board.ItemKey
import dittotrace.geometry.Point
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import dittotrace.geometry.Box as Around

/** Adds a finished block of a library to the board that is [open]. It is seen in the middle of the view before, and then hangs on the pointer. */
internal class BlockJob(private val document: DesignDocument, private val open: OpenBoard) : BoardJob {
    var search: String by mutableStateOf("")

    /** The block that is chosen, or null. */
    var block: PartBlock? by mutableStateOf(null)
    var keepsTracks: Boolean by mutableStateOf(true)

    /** Whether the block can be brought up to its library later. */
    var follows: Boolean by mutableStateOf(true)

    /** The design with the block, or null while there is none. */
    var placed: PlacedBlock? by mutableStateOf(null)
        private set

    /** Whether nothing of the chosen block can be on a board. */
    var isEmpty: Boolean by mutableStateOf(false)
        private set

    private val middle: Point = document.sight.eye?.run { Point((x * units).roundToInt(), (y * units).roundToInt()) } ?: Point.ZERO

    override val shown: OpenBoard? get() = placed?.open

    /** What is around the block. */
    override val outlines: List<Around>
        get() = listOfNotNull(placed?.run { items.mapNotNull { open.view[ItemKey(it)]?.box }.fold(Around.EMPTY, Around::merged) })

    override val status: List<String> get() = listOf(block?.id?.name ?: "Choose a block")

    override suspend fun work() = snapshotFlow { Triple(block, keepsTracks, follows) }.collectLatest { (block, keepsTracks, follows) ->
        val placer = BlockPlacer(open, document.sheets.shown?.view?.place?.file, document.shelf.all.footprints)
        val made = block?.let { withContext(Dispatchers.Default) { placer.with(it, middle, keepsTracks, follows) } }
        placed = made
        isEmpty = block != null && made == null
    }

    fun apply() {
        val placed = placed ?: return
        val name = "Add ${block?.id?.name}"
        cancel()
        document.change(name, placed.open)
        document.tools.choice.choose(placed.items)
        document.tools.choice.takeNew(name, middle)
    }

    override fun cancel() = document.tools.jobs.leave(this)

    @Composable
    override fun Panel() {
        document.shelf.Kept()
        OneOffPanel(
            TITLE,
            ::apply,
            ::cancel,
            main = "Add block",
            icon = ToolIcons.Block,
            enabled = placed != null,
            why = "Choose a block first",
        ) {
            SearchField(
                search,
                { search = it },
                "Search blocks",
                onEnter = { if (block == null) step(0) else apply() },
                onKey = { it.stepIn(::step) },
                focused = true,
            )
            if (document.shelf.libraries == null) {
                LoadingMark(Modifier.align(Alignment.CenterHorizontally))
                return@OneOffPanel
            }
            val blocks = document.shelf.all.blocks.values
            if (blocks.isEmpty()) {
                val add = NoticeAction("Libraries") { document.showRules(RulesPage.LIBRARIES) }
                return@OneOffPanel NoticeBar("No library has blocks yet", actions = listOf(add), inPanel = true)
            }
            Results(blocks)
            PropertyRows {
                SwitchRow("Keep its tracks", keepsTracks, { keepsTracks = it })
                SwitchRow("Follow the library", follows, { follows = it })
            }
            val lack = if (isEmpty) "None of its parts has a footprint in a library" else placed?.lack
            lack?.let { NoticeBar(it, inPanel = true) }
        }
    }

    /** Goes [by] blocks on from the chosen one among those found, or to the first. */
    private fun step(by: Int) {
        val found = PartBlock.search(document.shelf.all.blocks.values, search)
        val at = found.indexOfFirst { it.id == block?.id }
        block = found.getOrNull(if (at < 0) 0 else (at + by).coerceIn(found.indices)) ?: return
    }

    @Composable
    private fun Results(blocks: Collection<PartBlock>) {
        val found = remember(blocks, search) { PartBlock.search(blocks, search) }
        if (found.isEmpty()) {
            EmptyState("Nothing found", Modifier.fillMaxWidth().padding(vertical = 12.dp))
        } else {
            ScrollColumn(Modifier.fillMaxWidth().heightIn(max = RESULTS)) {
                ItemList(
                    found.map { ListItem(it.id, it.id.name, icon = ToolIcons.Block, about = it.inWords) },
                    block?.id,
                    { id -> block = blocks.find { it.id == id } },
                )
            }
        }
    }

    companion object {
        const val TITLE = "Add a block"

        /** Four results are seen at once. */
        private val RESULTS = 184.dp
    }
}
