package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dittotrace.board.Footprint
import dittotrace.board.ItemKey
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

/** Lets gates or pins of one part of [open] have each other's nets, so that fewer lines cross. */
internal class SwapJob(private val document: DesignDocument, private val open: OpenBoard, private val first: Int?) : BoardJob {
    /** The parts that have something to swap, by their handles, in the order that a person would sort them. */
    var parts: List<Pair<Int, Footprint>> by mutableStateOf(emptyList())
        private set

    /** The part whose gates or pins are swapped, by its handle, or null where no part has any. */
    var part: Int? by mutableStateOf(null)
        private set
    private var units by mutableStateOf(PartUnits.NONE)

    /** Whether whole gates are swapped, and not single pins. */
    var isOfGates: Boolean by mutableStateOf(false)
        private set

    val hasGates: Boolean get() = footprint?.let { units.gatesOf(it).isNotEmpty() } == true

    var changesSchematic: Boolean by mutableStateOf(document.project.loadSchematic() != null)
    val hasSchematic: Boolean = document.project.loadSchematic() != null

    /** What can be swapped, the best first, or null until that is worked out. */
    var swaps: List<Swap>? by mutableStateOf(null)
        private set
    var chosen: Swap? by mutableStateOf(null)
        private set

    /** Why the chosen swap can't be made on the schematic, or null where it can. */
    var refusal: String? by mutableStateOf(null)
        private set

    private val footprint: Footprint? get() = part?.let { open.view.board.items.find(it) as? Footprint }

    override val shown: OpenBoard? get() = chosen?.after

    override val status: List<String>
        get() = listOfNotNull(footprint?.reference, shownLinks?.let { "${many(it, "line")} left to route" })

    /** How many lines go to the part, or null until that is worked out. */
    private val shownLinks: Int?
        get() {
            val handle = part ?: return null
            return (shown ?: open).takeIf { it.missingKnown != null }?.missing?.count { it.isOn(setOf(handle)) }
        }

    fun choosePart(handle: Int) {
        part = handle
        isOfGates = hasGates
        document.tools.choice.choose(setOf(handle))
    }

    fun swapGates(isOfGates: Boolean) {
        this.isOfGates = isOfGates
    }

    fun choose(swap: Swap) {
        chosen = swap
        refusal = null
    }

    override suspend fun work() {
        val schematic = document.project.loadSchematic()
        val (known, all) = withContext(Dispatchers.Default) {
            val units = schematic?.let(PartUnits::of) ?: PartUnits.NONE
            units to SwapSearch.partsOf(open, units)
        }
        units = known
        parts = all
        if (all.isEmpty()) swaps = emptyList() else choosePart(all.find { it.first == first }?.first ?: all.first().first)
        snapshotFlow { part to isOfGates }.collectLatest { (part, isOfGates) -> part?.let { look(it, isOfGates) } }
    }

    private suspend fun look(part: Int, isOfGates: Boolean) {
        swaps = null
        chosen = null
        refusal = null
        val found = withContext(Dispatchers.Default) {
            val search = SwapSearch(open, part, units)
            val pairs = if (isOfGates) search.gates() else search.pins()
            pairs.mapNotNull { pair ->
                ensureActive()
                search.tried(pair)
            }.sortedByDescending { it.fewer }
        }
        swaps = found
        chosen = found.firstOrNull()
    }

    /** Makes the chosen swap, on the schematic too where that is wanted, as one step that can be undone. */
    fun apply() {
        val swap = chosen ?: return
        val name = "Swap ${swap.words}"
        val schematic = document.project.loadSchematic()?.takeIf { changesSchematic }
        if (schematic == null) {
            document.change(name, swap.after)
            return cancel()
        }
        val changed = footprint?.let { SheetSwap(schematic, it).swapped(swap.pair) }
        if (changed == null) {
            refusal = "The schematic can\u2019t follow this swap"
        } else {
            document.change(name, SameNetNames(open, document.inStep.libraries()).on(swap.after.beside(changed)))
            cancel()
        }
    }

    override fun cancel() = document.tools.jobs.leave(this)

    /** The letters and numbers of what is swapped, at their places on the board. */
    fun labels(): List<Pair<Point, String>> {
        val footprint = footprint ?: return emptyList()
        return (if (isOfGates) units.gatesOf(footprint) else sides).map { boxOf(it).center to it.name }
    }

    /** Around the pads of each of the two that are swapped. */
    override val outlines: List<Box> get() = sides.map(::boxOf)

    private val sides get() = chosen?.pair?.toList().orEmpty()

    private fun boxOf(side: SwapSide): Box = side.pads.fold(Box.EMPTY) { box, pad ->
        part?.let { open.view[ItemKey(it, ItemKey.Part.PAD, pad)] }?.box?.let(box::merged) ?: box
    }

    @Composable
    override fun Panel() = SwapPanel(this)
}
