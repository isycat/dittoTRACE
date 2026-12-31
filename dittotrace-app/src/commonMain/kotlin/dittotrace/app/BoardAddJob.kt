package dittotrace.app

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.Track
import dittotrace.board.Via
import dittotrace.board.sync.BoardScope
import dittotrace.project.BoardCopy
import dittotrace.project.ProjectBoard
import dittotrace.project.withChanged
import dittotrace.project.withCopy
import dittotrace.project.withNewBoard

/** Adds one more board to [document] for the same schematic, empty or as a copy of another. */
internal class BoardAddJob(private val document: DesignDocument) : BoardJob {
    private val project = document.project
    val boards: List<ProjectBoard> = project.head.boards
    var name: String by mutableStateOf("")
    var isCopy: Boolean by mutableStateOf(boards.isNotEmpty())
    var original: ProjectBoard? by mutableStateOf(document.board ?: boards.firstOrNull())

    /** The variant that the board is for, or empty for all of them. */
    var variant: String by mutableStateOf("")
    val variants: List<String> = project.loadSchematic()?.settings?.variants?.keys.orEmpty().sorted()

    /** Parts and copper stand on layers, so they only come with those. */
    var copy: BoardCopy by mutableStateOf(BoardCopy(copper = false))
        private set

    /** What is said against the name, or null where it can be taken. */
    val refusal: String? get() = "There is a board ${name.trim()}".takeIf { boards.any { it.name.equals(name.trim(), ignoreCase = true) } }

    val content: Board? get() = original?.let(project::readBoard)

    override val isOfDesign: Boolean get() = true
    override val shown: OpenBoard? get() = null
    override val status: List<String>
        get() = listOf(if (boards.size == 1) "A second board for the same schematic" else "One more board for the same schematic")

    fun copyParts(on: Boolean) {
        copy = copy.copy(parts = on, rules = copy.rules || on, drawings = copy.drawings || on)
    }

    fun copyCopper(on: Boolean) {
        copy = copy.copy(copper = on, rules = copy.rules || on, drawings = copy.drawings || on)
    }

    /** The outline and other drawings go with the layers. */
    fun copyRules(on: Boolean) {
        copy =
            if (on) copy.copy(rules = true, drawings = true) else BoardCopy(parts = false, copper = false, drawings = false, rules = false)
    }

    override suspend fun work() = Unit

    fun apply() {
        val name = name.trim()
        val from = original.takeIf { isCopy }
        var changed = if (from == null) project.withNewBoard(name, scope = BoardScope(variant)) else project.withCopy(from, name, copy)
        val board = changed.head.boards.last()
        if (board.scope.variant != variant) changed = changed.withChanged(board.copy(scope = board.scope.copy(variant = variant)))
        document.change("Add the board $name", changed)
        document.show(changed.head.boards.last())
        cancel()
    }

    override fun cancel() = document.tools.jobs.leave(this)

    @Composable
    override fun Panel() = OneOffPanel(
        TITLE,
        ::apply,
        ::cancel,
        main = "Add board",
        icon = StepIcons.Board,
        enabled = name.isNotBlank() && refusal == null,
    ) {
        PropertyRows {
            PropertyRow("Name") {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                Field(name, { name = it }, "Name", Modifier.weight(1f).focusRequester(focus), error = refusal, live = true)
            }
            if (boards.isNotEmpty()) {
                PropertyRow("Start from") {
                    SegmentedChoice(listOf(Choice(false, "Empty"), Choice(true, "A copy")), isCopy, { isCopy = it })
                }
            }
            if (isCopy) {
                PropertyRow("Copy of") {
                    SelectField(
                        boards.map {
                            Option(it, it.name)
                        },
                        original ?: boards.first(),
                        { original = it },
                        "Copy of",
                        Modifier.weight(1f),
                    )
                }
            }
            PropertyRow("Variants") {
                val all = listOf(Option("", "All of them")) + variants.map { Option(it, it) }
                SelectField(all, variant, { variant = it }, "Variants", Modifier.weight(1f))
            }
        }
        if (isCopy) Copied()
    }

    @Composable
    private fun Copied() {
        val board = content ?: return
        val parts = board.all<Footprint>().count()
        val tracks = board.all<Track>().count()
        val vias = board.all<Via>().count()
        SwitchRow(
            "Places of the parts",
            copy.parts,
            ::copyParts,
            about = if (copy.parts) many(parts, "part") else "Left out, all are to place",
        )
        SwitchRow(
            "Tracks and copper",
            copy.copper,
            ::copyCopper,
            about = if (copy.copper) "${many(tracks, "track")}, ${many(vias, "via")}" else "Left out, every net is to route",
        )
        SwitchRow(
            "Layers and rules",
            copy.rules,
            ::copyRules,
            about = if (copy.rules) {
                "${board.layers.copperCount} layers and their smallest sizes"
            } else {
                "Left out, 2 layers as in a new design"
            },
        )
    }

    companion object {
        const val TITLE = "Add a board"
    }
}
