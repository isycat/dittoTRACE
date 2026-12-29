package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import dittotrace.board.Board
import dittotrace.board.ExtrudedModel
import dittotrace.board.FileModel
import dittotrace.board.Footprint
import dittotrace.geometry.Angle
import dittotrace.geometry.Point
import dittotrace.model.Command
import dittotrace.model.Outcome
import dittotrace.model.compareNatural
import dittotrace.painting.FlatEye
import dittotrace.painting.SolidPart
import kotlin.math.roundToInt

/** A row of the parts: a kind of them by its name, or one by the handle of its footprint. */
internal sealed interface PartRow {
    data class Kind(val name: String) : PartRow

    data class One(val handle: Int) : PartRow
}

/** What parts are called together whose references begin alike, in the order in which they are listed. */
private val KINDS = listOf(
    "Chips" to setOf("U", "IC"),
    "Connectors" to setOf("J", "P", "CN", "X", "USB"),
    "Resistors" to setOf("R", "RN"),
    "Capacitors" to setOf("C"),
    "Switches" to setOf("S", "SW"),
    "Diodes" to setOf("D", "LED"),
    "Transistors" to setOf("Q", "T"),
    "Coils" to setOf("L", "FB"),
    "Crystals" to setOf("Y"),
)
private const val OTHERS = "Others"

internal fun kindOf(reference: String): String {
    val letters = reference.takeWhile { it.isLetter() }.uppercase()
    return KINDS.find { letters in it.second }?.first ?: OTHERS
}

/** The parts of [board] by their kinds, with those among them whose reference or value has [search] in it. */
internal fun partsByKind(board: List<Pair<Int, Footprint>>, search: String = ""): Map<String, List<Pair<Int, Footprint>>> {
    val order = KINDS.map { it.first } + OTHERS
    return board
        .filter { (_, part) -> part.reference.isNotEmpty() && Footprint.Attribute.BOARD_ONLY !in part }
        .filter { (_, part) -> part.reference.contains(search, ignoreCase = true) || part.value.contains(search, ignoreCase = true) }
        .sortedWith { a, b -> compareNatural(a.second.reference, b.second.reference) }
        .groupBy { kindOf(it.second.reference) }
        .entries.sortedBy { order.indexOf(it.key) }.associate { it.toPair() }
}

/** The parts of a board. The eye of each hides it in space, and what is chosen here is chosen in the view. */
@Composable
internal fun PartsPanel(open: OpenBoard, document: DesignDocument) {
    var search by remember { mutableStateOf("") }
    val board = open.view.board
    val all = remember(board) {
        buildList { board.items.forEach { handle, item -> if (item is Footprint) add(handle to item) } }
    }
    val kinds = remember(all, search) { partsByKind(all, search.trim()) }
    var unfolded by remember { mutableStateOf<Set<String>?>(null) }
    val hidden = document.hiddenParts.handles
    SearchField(search, { search = it }, "Filter parts")
    if (kinds.isEmpty()) return EmptyState(if (search.isBlank()) "No parts yet" else "No part found")
    val isOpen = { kind: String -> search.isNotBlank() || kind in (unfolded ?: setOf(kinds.keys.first())) }
    fun handlesOf(row: PartRow): Set<Int> = when (row) {
        is PartRow.One -> setOf(row.handle)
        is PartRow.Kind -> kinds[row.name].orEmpty().mapTo(HashSet()) { it.first }
    }
    Tree(
        items = kinds.flatMap { (kind, parts) ->
            val head = TreeItem<PartRow>(
                PartRow.Kind(kind),
                kind,
                detail = "${parts.size}",
                icon = PartIcons.Part,
                open = isOpen(kind),
                hidden = parts.all { it.first in hidden },
            )
            val rows = parts.map { (handle, part) ->
                TreeItem<PartRow>(
                    PartRow.One(handle),
                    part.reference,
                    level = 1,
                    detail = part.value,
                    icon = PartIcons.Part,
                    hidden = handle in hidden,
                )
            }
            listOf(head) + if (isOpen(kind)) rows else emptyList()
        },
        chosen = document.tools.choice.items.mapTo(HashSet()) { PartRow.One(it) },
        onChoose = { rows -> document.tools.choice.choose(rows.flatMapTo(HashSet(), ::handlesOf)) },
        onOpen = { row, opens ->
            val before = unfolded ?: setOf(kinds.keys.first())
            if (row is PartRow.Kind) unfolded = if (opens) before + row.name else before - row.name
        },
        onHide = { rows, isHidden -> document.hiddenParts.show(rows.flatMapTo(HashSet(), ::handlesOf), !isHidden) },
        ordered = false,
        menu = { row -> if (row is PartRow.One) document.tools.menus.onPart(row.handle) else emptyList() },
    )
}

/** Where a chosen [part] is and how high its body is, which [solid] shows. */
@Composable
internal fun SolidPartPanel(part: Footprint, solid: SolidPart?, tools: BoardTools) = PropertyRows {
    val edits = tools.edits
    PropertyRow("Side") {
        SegmentedChoice(listOf(Choice(false, "Front"), Choice(true, "Back")), part.isOnBack, { if (it != part.isOnBack) edits.flip() })
    }
    PropertyRow("Turn") {
        NumberField(part.transform.rotation.degrees, { edits.turnTo(Angle(it)) }, "Turn", Modifier.weight(1f), Measure.Degrees)
    }
    PropertyRow("Position") {
        val at = part.at
        NumberField(at.x / FlatEye.BOARD_UNITS, {
            edits.place(Point(units(it), at.y))
        }, "Position across", Modifier.weight(1f), Measure.Millimetres, step = STEP)
        NumberField(at.y / FlatEye.BOARD_UNITS, {
            edits.place(Point(at.x, units(it)))
        }, "Position down", Modifier.weight(1f), Measure.Millimetres, step = STEP)
    }
    if (solid != null) {
        PropertyRow("Height") {
            NumberField(solid.height, { tools.choice.raise(units(it)) }, "Height", Modifier.weight(1f), Measure.Millimetres, step = STEP)
        }
    }
    val model = part.models.filterIsInstance<FileModel>().firstOrNull { it.isShown }
    PropertyRow("3D model") { Text(model?.path?.substringAfterLast('/')?.substringBeforeLast('.') ?: "From its outline") }
}

/** Gives the part that alone is chosen a body of this [height]. */
private fun BoardChoice.raise(height: Int) = edit(
    object : Command<Board> {
        override val name = "Height"

        override fun applyTo(design: Board): Outcome<Board> {
            val handle = items.single()
            val part = design.items.find(handle) as? Footprint
            if (part == null || height <= 0) return Outcome.Refused("A part is higher than nothing")
            val models = part.models.map { if (it is ExtrudedModel) it.copy(height = height) else it }
            return Outcome.Done(design.edited { set(handle, part.copy(height = height, models = models)) })
        }
    },
)

private fun units(millimetres: Double) = (millimetres * FlatEye.BOARD_UNITS).roundToInt()

private const val STEP = 0.1
