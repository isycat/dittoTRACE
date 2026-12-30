package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.compose.ditto.BarFill
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import dittotrace.board.Board
import dittotrace.board.BoardItem
import dittotrace.board.ItemKey
import dittotrace.board.editing.MoveItems
import dittotrace.board.editing.PastedReferences
import dittotrace.board.editing.Pasting
import dittotrace.board.editing.piece
import dittotrace.board.editing.withPasted
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.schematic.LibraryItem
import dittotrace.schematic.editing.Fragment
import dittotrace.schematic.editing.PasteItems
import dittotrace.schematic.editing.copied
import toolkit.appshell.keys.KeyCodes
import kotlin.random.Random

/** Copies what is chosen on one side of a design, and puts it down again there or in another design that is open. */
internal interface Copying {
    /** Whether something is chosen, and nothing else is under way. */
    val canCopy: Boolean

    /** Whether something of this side was copied, and nothing else is under way. */
    val canPaste: Boolean

    fun copy()

    fun cut()

    /** Puts what was copied where the pointer is. */
    fun paste()

    fun chooseAll()
}

/** What was copied last of a sheet, a board and the two sides of a part, for all designs that are open. */
internal object Copies {
    /** Of a sheet, with the middle of it. */
    var ofSheet: Pair<Fragment, Point>? by mutableStateOf(null)
    var ofBoard: Board? by mutableStateOf(null)

    /** Of a symbol and of a footprint, with the middle of it. */
    var ofSymbol: Pair<List<LibraryItem>, Point>? by mutableStateOf(null)
    var ofFootprint: Pair<List<BoardItem>, Point>? by mutableStateOf(null)
}

/** The keys of this, made by [action] from an id, a title, what it does, a key held with Ctrl and when it can be used. */
internal fun <T> Copying.keys(
    action: (id: String, words: Pair<String, String>, key: Int, enabled: () -> Boolean, run: () -> Unit) -> T,
): List<T> = listOf(
    action("copy", "Copy" to "Keeps a copy of what is selected, to paste it", KeyCodes.C, ::canCopy, ::copy),
    action("cut", "Cut" to "Takes what is selected away, to paste it", KeyCodes.X, ::canCopy, ::cut),
    action("paste", "Paste" to "Puts what was copied where the pointer is", KeyCodes.V, ::canPaste, ::paste),
    action("all", "Select all" to "Selects all there is", KeyCodes.A, { true }, ::chooseAll),
)

/** What a right press on something offers of this, for who wants buttons beside the keys. [keysOf] gives the keys of an action. */
internal fun Copying.onChosen(keysOf: (String) -> String): List<MenuEntry> = if (ActionButtons.fill == BarFill.Slick) {
    emptyList()
} else {
    listOf(
        MenuItem("Copy", DittoIcons.ContentCopy, keysOf("copy")) { copy() },
        MenuItem("Cut", DittoIcons.ContentCut, keysOf("cut")) { cut() },
    )
}

/** What a right press beside all things offers of this, for who wants buttons beside the keys. */
internal fun Copying.onNothing(keysOf: (String) -> String): List<MenuEntry> = if (ActionButtons.fill == BarFill.Slick) {
    emptyList()
} else {
    listOf(
        MenuItem("Paste", DittoIcons.ContentPaste, keysOf("paste"), enabled = canPaste, why = "Nothing was copied yet") { paste() },
        MenuItem("Select all", TraceIcons.Alike, keysOf("all")) { chooseAll() },
    )
}

/** Copies what is chosen on a sheet. */
internal class SheetCopying(private val document: DesignDocument, private val tools: SheetTools) : Copying {
    private val choice get() = tools.choice

    /** Where the pointer was last over the sheet. */
    var pointer: Point? = null

    override val canCopy get() = tools.pen == null && choice.items.isNotEmpty()
    override val canPaste get() = tools.pen == null && Copies.ofSheet != null

    override fun copy() {
        val view = choice.sheet?.view ?: return
        val piece = document.project.loadSchematic()?.copied(view.place, choice.items) ?: return
        val box = choice.items.fold(Box.EMPTY) { all, item -> all.merged(view.box(item)) }
        Copies.ofSheet = piece to box.center
    }

    override fun cut() {
        copy()
        tools.edits.delete()
    }

    override fun paste() {
        val (piece, middle) = Copies.ofSheet ?: return
        val path = choice.sheet?.view?.place?.file ?: return
        val before = document.project.loadSchematic() ?: return
        // What was cut comes back as itself, so that boards still know it. What was on the grid stays on it.
        val by = pointer?.let { SHEET_GRID.nearest(it - middle) } ?: ASIDE
        when (val outcome = PasteItems(path, piece, by, Uuid.random(), keepsLost = true).applyTo(before)) {
            is Outcome.Refused -> choice.refusal = outcome.reason
            is Outcome.Done -> choice.choose(choice.keep("Paste", outcome.design))
        }
    }

    override fun chooseAll() {
        tools.putAway()
        choice.sheet?.view?.file?.items?.handles?.let { choice.choose(it.toSet()) }
    }

    private companion object {
        val ASIDE = Point(127_000, 127_000)
    }
}

/** Copies what is chosen on a board. */
internal class BoardCopying(private val document: DesignDocument, private val tools: BoardTools) : Copying {
    private val choice get() = tools.choice

    override val canCopy get() = tools.isFree && choice.items.isNotEmpty()
    override val canPaste get() = tools.isFree && Copies.ofBoard != null && document.openBoard != null

    override fun copy() {
        val board = choice.view?.board ?: return
        Copies.ofBoard = board.piece(choice.items.mapNotNull { board.items.find(it)?.id })
    }

    override fun cut() {
        copy()
        tools.edits.delete()
    }

    /** What is pasted hangs on the pointer until the next press, where a board is in the main view. */
    override fun paste() {
        val piece = Copies.ofBoard ?: return
        val open = document.openBoard ?: return
        val pasted = open.view.board.withPasted(piece, Random.Default, Pasting(PastedReferences.RENUMBER))
        val items = pasted.ids.values.mapNotNullTo(HashSet()) { pasted.board.handles[it] }
        if (items.isEmpty()) {
            choice.refusal = "This board has none of the layers of what was copied"
            return
        }
        val at = choice.pointer
        val there = open.with(open.rules.after(pasted.board)).view
        val middle = items.mapNotNull { there[ItemKey(it)]?.box }.fold(Box.EMPTY, Box::merged).center
        val moved = (MoveItems(items, at - middle).applyTo(pasted.board) as? Outcome.Done)?.design ?: pasted.board
        choice.keep("Paste", moved)
        choice.choose(items)
        if (document.side == DesignDocument.Side.BOARD) choice.takeNew("Paste", at)
    }

    override fun chooseAll() {
        val view = choice.view ?: return
        tools.putAway()
        choice.choose(choice.picker.inside(view.box, isWhole = true))
    }
}
