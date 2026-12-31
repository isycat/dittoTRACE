package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.DittoIcons
import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.BoardText
import dittotrace.board.BoardTextBox
import dittotrace.board.Dimension
import dittotrace.board.DrillMap
import dittotrace.board.GeneratedTable
import dittotrace.board.Group
import dittotrace.board.LayerItem
import dittotrace.board.TableColumn
import dittotrace.board.project.BoardDefaults
import dittotrace.board.project.NewText
import dittotrace.board.rules.BoardFacts
import dittotrace.board.tables.withNewTable
import dittotrace.drawing.HorizontalAlign
import dittotrace.drawing.StyledText
import dittotrace.drawing.TextFormat
import dittotrace.drawing.VerticalAlign
import dittotrace.drawing.box
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.Uuid
import dittotrace.painting.BoardType
import dittotrace.geometry.Box as Extent

/** What is drawn beside a board to tell of it, and is not made with it. */
internal enum class DrawingKind(val title: String, val icon: ImageVector) {
    SIZES("Sizes", DittoIcons.Straighten),
    HOLES("Drill table", ToolIcons.Table),
    LAYERS("Layer table", ToolIcons.Table),
    NOTES("Notes", ToolIcons.Text),
    LINES("Lines", ToolIcons.Draw),
}

/** The drawings beside the board of [document]. */
internal class Drawings(private val document: DesignDocument) {
    /** Whether the person asked for their panel, or null until then: it is there where the board has any. */
    var isAsked: Boolean? by mutableStateOf(null)
    val isShown: Boolean get() = isAsked ?: found.isNotEmpty()

    /** The kinds that are not to be seen. */
    var hidden: Set<DrawingKind> by mutableStateOf(emptySet())
        private set

    private val board get() = document.openBoard?.view?.board
    private var known: Pair<Board, Map<DrawingKind, Set<Int>>>? = null

    /** The handles of the drawings there are, by their kind. */
    val found: Map<DrawingKind, Set<Int>>
        get() {
            val board = board ?: return emptyMap()
            return known?.takeIf { it.first === board }?.second ?: board.drawings().also { known = board to it }
        }

    /** The handles of all that is not to be seen. */
    val away: Set<Int> get() = if (hidden.isEmpty()) emptySet() else hidden.flatMapTo(HashSet()) { found[it].orEmpty() }

    /** The kind that all that is chosen is of, or null. */
    val chosen: DrawingKind?
        get() {
            val items = document.tools.choice.items.ifEmpty { return null }
            return found.entries.find { it.value.containsAll(items) }?.key
        }

    /** The table that is chosen, alone or with its title. */
    val table: Pair<Int, GeneratedTable>?
        get() {
            val items = board?.items ?: return null
            val all = document.tools.choice.items.associateWith(items::find)
            val (handle, table) = all.entries.singleOrNull { it.value is GeneratedTable } ?: return null
            return (handle to table as GeneratedTable).takeIf { all.values.all { it is GeneratedTable || it is BoardText } }
        }

    fun choose(kind: DrawingKind) {
        // The signs on the holes are no thing of their own.
        document.tools.choice.choose(found[kind].orEmpty().filterTo(HashSet()) { board?.items?.find(it) !is DrillMap })
    }

    fun show(kinds: Set<DrawingKind>, isShown: Boolean) {
        hidden = if (isShown) hidden - kinds else hidden + kinds
        if (chosen in hidden) document.tools.choice.choose(emptySet())
    }

    fun remove(kind: DrawingKind) {
        val gone = found[kind].orEmpty()
        val board = board ?: return
        document.tools.choice.keep("Delete ${kind.title.lowercase()}", board.edited { gone.forEach { remove(it) } })
    }

    /** Draws one of [kind] beside the board. */
    fun add(kind: DrawingKind) {
        val open = document.openBoard ?: return
        val facts = open.rules.facts
        val put = facts.withDrawing(kind, open.defaults)
        isAsked = true
        hidden = hidden - kind
        document.sight.showDrawn(listOf(BoardType.DRAWINGS), listOf(Layer.DRAWINGS))
        put.board?.let { document.keepNew("Add ${kind.title.lowercase()}", it) }
        document.tools.choice.refusal = put.refusal
        if (put.board != null) document.sight.eye = null
    }
}

/** How many lines the notes with these [handles] have. */
internal fun Board.linesOf(handles: Set<Int>): Int = handles.sumOf { handle ->
    when (val item = items.find(handle)) {
        is BoardText -> item.content.text.lines().size
        is BoardTextBox -> item.content.text.lines().size
        else -> 0
    }
}

/** What is on the layer for drawings, by its kind. The title of a table goes with it. */
private fun Board.drawings(): Map<DrawingKind, Set<Int>> {
    val ofTables = HashMap<Uuid, DrawingKind>()
    items.forEach { _, item ->
        if (item !is Group) return@forEach
        val table = item.members.firstNotNullOfOrNull { id -> handles[id]?.let(items::find) as? GeneratedTable } ?: return@forEach
        item.members.forEach { ofTables[it] = table.kind }
    }
    val found = HashMap<DrawingKind, MutableSet<Int>>()
    items.forEach { handle, item ->
        if (item !is LayerItem || item.layer != Layer.DRAWINGS) return@forEach
        val kind = when (item) {
            is GeneratedTable -> item.kind
            is DrillMap -> DrawingKind.HOLES
            is Dimension -> DrawingKind.SIZES
            is BoardText, is BoardTextBox -> ofTables[item.id] ?: DrawingKind.NOTES
            else -> DrawingKind.LINES
        }
        found.getOrPut(kind, ::HashSet) += handle
    }
    return found
}

internal val GeneratedTable.kind: DrawingKind
    get() = if (source is GeneratedTable.Stack) DrawingKind.LAYERS else DrawingKind.HOLES

/** The box around what the board is cut out along, or null where nothing is drawn of that. */
internal val Board.outlineBox: Extent?
    get() = all<BoardShape>().filter { it.layer == Layer.EDGE_CUTS }.fold(Extent.EMPTY) { box, shape ->
        box.merged(shape.graphic.run { copy(stroke = stroke.copy(width = 0)) }.box)
    }.takeIf { it.width > 0 && it.height > 0 }

private fun BoardFacts.withDrawing(kind: DrawingKind, defaults: BoardDefaults): Put = when (kind) {
    DrawingKind.SIZES -> withSizes(defaults)
    DrawingKind.HOLES -> withTable(GeneratedTable.Holes(hasTotals = false), freePlace())
    DrawingKind.LAYERS -> withTable(GeneratedTable.Stack, freePlace())
    DrawingKind.NOTES, DrawingKind.LINES -> {
        val look = defaults.text(Layer.DRAWINGS)
        val at = freePlace() + Point(0, look.size.y)
        val words = StyledText("Notes", look.format().copy(horizontal = HorizontalAlign.LEFT))
        Put(board.edited { add(BoardText(Uuid.random(), words, at, Layer.DRAWINGS)) })
    }
}

/** Where the next drawing goes: right of the board, under those that are there. */
private fun BoardFacts.freePlace(): Point {
    val whole = board.outlineBox ?: view.box.takeIf { it.width >= 0 } ?: return Point.ZERO
    val left = whole.right + DrawingLook.GAP
    var top = whole.top
    view.forEach(Layer.DRAWINGS, view.box) { if (it.box.right > left) top = maxOf(top, it.box.bottom + DrawingLook.APART) }
    return Point(left, top)
}

/** The board with a table made from [source], whose title starts at [at], in a group with that. */
internal fun BoardFacts.withTable(source: GeneratedTable.Source, at: Point): Put {
    val under = at + Point(0, DrawingLook.TITLE * 2)
    val made = withNewTable(source, Layer.DRAWINGS, under, DrawingLook.columns(source), isPlain = true)
        ?: return Put(null, "The board has nothing for this table")
    val table = made.items.items.last { it is GeneratedTable }
    val isHoles = source is GeneratedTable.Holes
    val words = StyledText(if (isHoles) "Holes" else "Layers", DrawingLook.title)
    val title = BoardText(Uuid.random(), words, at + Point(0, DrawingLook.TITLE), Layer.DRAWINGS)
    val kind = if (isHoles) DrawingKind.HOLES else DrawingKind.LAYERS
    return Put(
        made.edited {
            add(title)
            add(Group(Uuid.random(), kind.title, listOf(table.id, title.id)))
        },
    )
}

/** The board with its width over it and its height at its left. */
private fun BoardFacts.withSizes(defaults: BoardDefaults): Put {
    val box = board.outlineBox ?: return Put(null, "Draw the outline of the board first")
    val corner = Point(box.left, box.top)
    val across = newDimension(corner, Point(box.right, box.top), -DrawingLook.GAP).styledAsNew(defaults)
    val down = newDimension(corner, Point(box.left, box.bottom), DrawingLook.GAP).styledAsNew(defaults)
    return Put(
        board.edited {
            add(across)
            add(down)
        },
    )
}

/** A size from [start] to [end], whose line is [height] beside them. */
internal fun newDimension(start: Point, end: Point, height: Int) = Dimension(
    Uuid.random(),
    Dimension.Aligned(height),
    start,
    end,
    BoardText(Uuid.random(), StyledText("", DrawingLook.format.copy(horizontal = HorizontalAlign.CENTER)), start, Layer.DRAWINGS),
    Dimension.ValueStyle(
        unit = Dimension.Unit.MILLIMETRE,
        unitStyle = Dimension.UnitStyle.BARE,
        precision = Dimension.Precision.X_XX,
        dropsZeros = true,
    ),
    Dimension.LineStyle(width = DrawingLook.LINE, textPlace = Dimension.TextPlace.IN_LINE),
)

/** This dimension with the looks that a board has for new ones by its [defaults]. */
internal fun Dimension.styledAsNew(defaults: BoardDefaults): Dimension {
    val look = defaults.dimensions
    val content = text.content
    val format = defaults.text(text.layer).format().copy(horizontal = content.format.horizontal, vertical = content.format.vertical)
    return copy(
        kind = (kind as? Dimension.Aligned)?.copy(extensionHeight = look.extensionHeight) ?: kind,
        text = text.copy(content = content.copy(format = format)),
        value = look.value.copy(prefix = value.prefix, suffix = value.suffix, override = value.override),
        lines = look.lines(defaults.line(text.layer)),
    )
}

/** What a new text is like by this, on the back where it [isMirrored]. */
internal fun NewText.format(isMirrored: Boolean = false) =
    TextFormat(size, thickness = thickness, isItalic = isItalic, isMirrored = isMirrored, isKeptUpright = isUpright)

/** How drawings beside a board look. */
internal object DrawingLook {
    const val TEXT = 1_000_000
    const val LINE = 150_000
    const val TITLE = 1_200_000

    /** How far drawings are from the board, and from each other. */
    const val GAP = 4_000_000
    const val APART = 3_000_000
    val format = TextFormat(Point(TEXT, TEXT), thickness = LINE, horizontal = HorizontalAlign.LEFT)
    val title = format.copy(size = Point(TITLE, TITLE), thickness = TITLE / 5, vertical = VerticalAlign.BOTTOM)

    private val HOLE_COLUMNS = listOf("symbol" to "", "drill_diameter" to "Hole", "operation_count" to "Count", "plating" to "Wall")
    private val LAYER_COLUMNS = listOf("layer" to "Layer", "material" to "Made of", "thickness" to "Thick")

    fun columns(source: GeneratedTable.Source): List<TableColumn> {
        val words = if (source is GeneratedTable.Holes) HOLE_COLUMNS else LAYER_COLUMNS
        return words.map { (word, heading) -> column(source, word, heading) }
    }

    fun column(source: GeneratedTable.Source, word: String, heading: String) =
        TableColumn(source.kinds.first { it.word == word }, heading, HorizontalAlign.LEFT)
}
