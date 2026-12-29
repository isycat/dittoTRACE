package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.compose.ditto.Tool
import dittotrace.geometry.Point

/** The jobs that the [tools] of the board of [document] can open, of which one is open at a time. */
internal class BoardJobs(private val document: DesignDocument, private val tools: BoardTools) {
    /** What is done to the board in a panel of its own, or null while nothing is. */
    var now: BoardJob? by mutableStateOf(null)
        private set

    /** Where the area for a job began that is being drawn, or null while none is. */
    private var from: Point? = null

    val autoTool: Tool
        get() = Tool("Auto trace", PartIcons.AutoTrace, keys = listOf(tools.keysOf("auto")), on = now is AutoJob, family = autos) { auto() }

    private val autos: List<Tool>
        get() = listOf(
            Tool("All nets", PartIcons.AutoTrace, keys = listOf(tools.keysOf("auto-all"))) { auto(isOfChosen = false) },
            Tool("Chosen nets", TraceIcons.Net, keys = listOf(tools.keysOf("auto"))) { auto() },
            Tool("Inside an area", ToolIcons.Area) { auto(isOfChosen = false, isInArea = true) },
        )

    val lengthTool: Tool get() = Tool("Match lengths", PartIcons.Lengths, on = now is LengthJob) { matchLengths() }

    /** Opens the panel that traces nets by itself, those that are chosen where there are any. */
    fun auto(isOfChosen: Boolean = true, isInArea: Boolean = false) {
        val open = document.openBoard ?: return
        val nets = if (isOfChosen) tools.edits.nets else emptySet()
        tools.putAway()
        now = AutoJob(document, open, nets).also { it.isInArea = isInArea }
    }

    /** Opens the panel that gives the chosen nets the same length. */
    fun matchLengths() {
        val open = document.openBoard ?: return
        val nets = tools.edits.nets.toList()
        tools.putAway()
        if (nets.size < 2) tools.choice.refusal = "Choose two or more nets first" else now = LengthJob(document, open, nets)
    }

    /** Opens the panel that swaps gates or pins of the chosen part, or else of the first that has some. */
    fun swap() {
        val open = document.openBoard ?: return
        val part = tools.choice.items.singleOrNull()
        tools.putAway()
        now = SwapJob(document, open, part)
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

    /** Begins an area at [at], where one is asked for. */
    fun lift(at: Point): Boolean {
        from = at.takeIf { (now as? AutoJob)?.takesArea == true }
        return from != null
    }

    /** Whether an area is being drawn, on to [to]. */
    fun carry(to: Point): Boolean {
        val from = from ?: return false
        (now as? AutoJob)?.drawArea(from, to)
        return true
    }

    fun letGo(): Boolean = (from != null).also { from = null }
}
