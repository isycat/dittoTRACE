package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.compose.ditto.Tool
import dittotrace.board.Footprint
import dittotrace.geometry.Point

/** The jobs that the [tools] of the board of [document] can open, of which one is open at a time. */
internal class BoardJobs(private val document: DesignDocument, private val tools: BoardTools) {
    /** What is done to the board in a panel of its own, or null while nothing is. */
    var now: BoardJob? by mutableStateOf(null)

    /** Where the area for a job began that is being drawn, or null while none is. */
    private var from: Point? = null

    /** The pull at a frame around waves, or null while there is none. */
    private var pull: WavePull? = null

    val autoTool: Tool
        get() = Tool(
            "Auto trace",
            PartIcons.AutoTrace,
            keys = listOf(tools.keysOf("auto")),
            on = now is AutoJob && now?.asks == null,
            family = autos,
        ) {
            auto()
        }

    private val autos: List<Tool>
        get() = listOf(
            Tool("All nets", PartIcons.AutoTrace, keys = listOf(tools.keysOf("auto-all"))) { auto(isOfChosen = false) },
            Tool("Selected nets", TraceIcons.Net, keys = listOf(tools.keysOf("auto"))) { auto() },
            Tool("Inside an area", ToolIcons.Area) { auto(isOfChosen = false, isInArea = true) },
        )

    val lengthTool: Tool get() = Tool("Match lengths", PartIcons.Lengths, on = now is LengthJob || now is EqualJob) { matchLengths() }

    /** Opens the panel that traces nets by itself, those that are chosen where there are any. */
    fun auto(isOfChosen: Boolean = true, isInArea: Boolean = false) {
        val open = document.openBoard ?: return
        val nets = if (isOfChosen) tools.edits.nets else emptySet()
        tools.putAway()
        document.sight.showTracks(open.painting.copper)
        now = AutoJob(document, open, nets).also { it.isInArea = isInArea }
    }

    /** Opens the panel that gives the chosen nets the same length, or that which the rule of their group asks. */
    fun matchLengths() {
        val open = document.openBoard ?: return
        if (open.equalGroupOf(tools.edits.nets) != null) return document.matchEqual(tools.edits.nets)
        val nets = tools.edits.nets.toList()
        tools.putAway()
        if (nets.size < 2) {
            tools.choice.refusal = "Select two or more nets first"
        } else {
            document.sight.showTracks(emptyList())
            now = LengthJob(document, open, nets)
        }
    }

    /** Opens the panel that swaps gates or pins of the chosen part, or else of the first that has some. */
    fun swap() {
        val open = document.openBoard ?: return
        val part = tools.choice.items.singleOrNull()
        tools.putAway()
        now = SwapJob(document, open, part)
    }

    /** Opens the panel that moves the chosen tracks apart. */
    fun spread() {
        val open = document.openBoard ?: return
        val tracks = open.placed(tools.edits.tracks)
        tools.putAway()
        if (tracks.distinctBy { it.net }.size < 2) tools.choice.refusal = TWO_TRACKS else now = SpreadJob(document, open, tracks)
    }

    /** Brings the chosen parts to what their libraries have, or shows first how that differs. */
    fun library(isUpdate: Boolean) {
        val open = document.openBoard ?: return
        val parts = open.placed(tools.choice.items).mapNotNull { item -> (item.item as? Footprint)?.let { item.key.handle to it } }.toMap()
        tools.putAway()
        if (parts.isNotEmpty()) now = LibraryJob(document, open, parts, isUpdate)
    }

    /** Lets go of a job, as when the design becomes another than the one it works on. */
    fun drop() {
        val old = now
        now = null
        old?.cancel()
    }

    /** Closes the panel of [done], if it is still open. */
    fun leave(done: BoardJob) {
        if (now === done) now = null
    }

    /** Begins to pull a frame around waves at [at], or an area, where one is asked for. */
    fun lift(at: Point): Boolean {
        pull = (now as? WaveJob)?.pullAt(at, document.sight.roomAround)
        if (pull != null) return true
        from = at.takeIf { (now as? AutoJob)?.takesArea == true }
        return from != null
    }

    /** Whether a frame is being pulled or an area drawn, on to [to]. */
    fun carry(to: Point): Boolean {
        pull?.let {
            it.carry(to)
            return true
        }
        val from = from ?: return false
        (now as? AutoJob)?.drawArea(from, to)
        return true
    }

    fun letGo(): Boolean = (from != null || pull != null).also {
        from = null
        pull = null
    }

    companion object {
        const val TWO_TRACKS = "Select tracks of two or more nets first"
    }
}

/** Changes the design by [change] for the job that is open, which stays open, where any other change ends it. */
internal fun BoardJobs.changeFor(change: () -> Unit) {
    val job = now
    now = null
    change()
    now = job
}
