package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.BarPlace
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.Tool
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye
import dittotrace.schematic.LibraryItem
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.SymbolOrientation
import dittotrace.snapping.EvenGrid
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext

/** What a tool puts into a symbol, after so many presses at [least], or as many as wanted where it [goesOn]. */
internal enum class SymbolPen(val title: String, private val symbol: () -> ImageVector, val least: Int, val goesOn: Boolean = false) {
    PIN("Add a pin", { SymbolIcons.Pin }, 1),
    RECTANGLE("Rectangle", { SymbolIcons.Rectangle }, 2),
    LINE("Line", { SymbolIcons.Line }, 2, goesOn = true),
    CIRCLE("Circle", { SymbolIcons.Circle }, 2),
    TEXT("Text", { SymbolIcons.Words }, 1),
    ;

    val icon: ImageVector get() = symbol()
}

/** The tools for the symbol of the part in [document], of which one is in the hand. */
internal class SymbolTools(val document: PartDocument) : FlatHand {
    private val symbol: LibrarySymbol get() = document.symbol
    val sight = FlatSight()
    val place = document.design.places.bar("symbol")
    val menus = SymbolMenus(document, this)
    val copying = SymbolCopying(document, this)
    val frame = ChoiceFrame()

    /** Which unit is worked on. */
    var unit: Int by mutableStateOf(1)

    /** How far apart the points are that things are put on. */
    var step: Int by mutableStateOf(PITCH)

    /** The places of what is chosen among the items of the symbol, and below zero of its texts as in [textsSeen]. */
    var chosen: Set<Int> by mutableStateOf(emptySet())

    /** How far what is chosen is carried, or null while it is not. */
    var carried: Point? by mutableStateOf(null)
        private set
    private var grip = Point.ZERO

    var pen: SymbolPen? by mutableStateOf(null)
        private set

    /** The places that were pressed for something new, and that of the pointer. */
    var way: List<Point> by mutableStateOf(emptyList())
        private set
    private var pointer: Point? by mutableStateOf(null)
    val drawnWay: List<Point> get() = way + listOfNotNull(pointer.takeIf { way.isNotEmpty() })

    /** The symbol with what is carried where it is now. */
    val shown: LibrarySymbol get() = carried?.let { symbol.placed(chosen, it, SymbolOrientation.TURN_0, ::near) } ?: symbol

    val keyActions: List<KeyAction> = listOf(
        action("pin", "Add a pin", "Puts a pin where you press", KeyCodes.P) { take(SymbolPen.PIN) },
        action("line", "Draw a line", "Starts a line with the next press", KeyCodes.D) { take(SymbolPen.LINE) },
        action("finish", "Finish this line", "Keeps the line up to its last corner", KeyCodes.F, {
            way.size > 1
        }, KeyCodes.ENTER) { finish() },
        action("drop", "Stop", "Drops what is under way, then puts the tool away", KeyCodes.ESCAPE, {
            pen != null || chosen.isNotEmpty() || frame.ends != null
        }) {
            stop()
        },
        edit("delete", "Delete", "Takes what is selected out of the symbol", KeyCodes.DELETE) { delete() },
        edit("turn", "Rotate", "Rotates what is selected by a quarter", KeyCodes.R) { turn(SymbolOrientation.TURN_90, "Rotate") },
        edit("mirror", "Mirror", "Swaps left and right of what is selected", KeyCodes.X) { turn(SymbolOrientation.MIRROR_Y, "Mirror") },
    ) + copying.keys { id, (title, explains), key, enabled, run -> action(id, title, explains, key, enabled, ctrl = true, run = run) }

    fun bar(): List<List<Tool>> = listOf(
        listOf(Tool("Select", TraceIcons.Select, keys = listOf("Esc"), on = pen == null) { putAway() }),
        SymbolPen.entries.map { kind -> Tool(kind.title, kind.icon, keys = keysOf(kind), on = pen == kind) { take(kind) } },
    )

    fun keysOf(kind: SymbolPen): List<String> = when (kind) {
        SymbolPen.PIN -> listOf(keysOf("pin"))
        SymbolPen.LINE -> listOf(keysOf("line"))
        else -> emptyList()
    }

    /** The first key of the action [id], as a menu writes it. */
    fun keysOf(id: String): String = keyActions.first { it.id == "$TOOLS.$id" }.defaults.first().text()

    fun take(kind: SymbolPen) {
        putAway()
        chosen = emptySet()
        pen = kind
    }

    fun putAway() {
        pen = null
        way = emptyList()
    }

    private fun stop() = when {
        frame.drop() -> Unit
        carried != null -> carried = null
        way.isNotEmpty() -> way = emptyList()
        pen != null -> pen = null
        else -> chosen = emptySet()
    }

    fun finish() {
        val kind = pen ?: return
        val points = way.distinct()
        way = emptyList()
        if (points.size >= kind.least) add(kind.title, NewInSymbol(symbol, unit).of(kind, points))
    }

    /** Puts [items] into the symbol. A pin or a text is chosen at once, so that it can be named. */
    private fun add(name: String, items: List<LibraryItem>) {
        val before = symbol.items.size
        document.change(name, symbol.copy(items = symbol.items + items))
        if (pen == SymbolPen.PIN || pen == SymbolPen.TEXT) chosen = (before until before + items.size).toSet()
        if (pen == SymbolPen.TEXT) pen = null
    }

    override fun press(at: Point, how: Pressing) {
        val kind = pen ?: return choose(at, how)
        val next = near(at)
        if (kind.goesOn && way.size > 1 && way.last() == next) return finish()
        way = way + next
        if (!kind.goesOn && way.size == kind.least) finish()
    }

    private fun choose(at: Point, how: Pressing) {
        val hits = hits(at)
        val now = chosen.singleOrNull()?.let(hits::indexOf) ?: -1
        val hit = if (how.next && hits.isNotEmpty()) hits[(now + 1) % hits.size] else hits.firstOrNull()
        chosen = when {
            hit == null -> if (how.adds) chosen else emptySet()
            !how.adds -> setOf(hit)
            hit in chosen -> chosen - hit
            else -> chosen + hit
        }
    }

    /** What is at [at], the smallest first. */
    private fun hits(at: Point): List<Int> {
        val reach = (REACH * (sight.eye?.scale ?: 0.0) * FlatEye.SHEET_UNITS).toInt()
        return (symbol.itemsIn(unit) + symbol.textsSeen()).map { it to symbol.boxOf(it) }
            .filter { (index, box) -> at in box.inflated(reach) && symbol.isDrawnAt(index, at, reach) }
            .sortedBy { (_, box) -> box.area }.map { it.first }
    }

    override fun under(at: Point): List<Under> = if (pen != null) {
        emptyList()
    } else {
        symbol.under(hits(at)) { hit, adds ->
            chosen = if (adds) chosen + hit else setOf(hit)
        }
    }

    override fun hover(at: Point) {
        copying.pointer = at
        if (pen != null) pointer = near(at)
    }

    override fun lift(at: Point): Boolean {
        val hits = if (pen == null) hits(at) else emptyList()
        if (hits.isEmpty()) {
            if (pen == null) frame.begin(at)
            return pen == null
        }
        if (hits.none { it in chosen }) chosen = setOf(hits.first())
        grip = at
        carried = Point.ZERO
        return true
    }

    override fun carry(to: Point) {
        frame.drag(to)
        if (carried != null) carried = near(to - grip)
    }

    override fun letGo(how: Pressing) {
        frame.take(symbol.itemsIn(unit) + symbol.textsSeen(), symbol::boxOf)?.let { chosen = if (how.adds) chosen + it else it }
        val way = carried ?: return
        val moved = shown
        carried = null
        if (way != Point.ZERO) document.change("Move", moved)
    }

    override fun menu(at: Point): List<MenuEntry> {
        if (pen != null) return toolMenu(::keysOf, way.size > 1, ::finish, ::putAway)
        val hit = hits(at).firstOrNull() ?: return copying.onNothing(::keysOf)
        if (hit !in chosen) chosen = setOf(hit)
        return menus.onChosen()
    }

    /** Lets go of what is no longer in [symbol], which another state of the part has. */
    fun keepIn(symbol: LibrarySymbol) {
        carried = null
        val texts = symbol.textsSeen()
        chosen = chosen.filterTo(HashSet()) { it in symbol.items.indices || it in texts }
        unit = unit.coerceAtMost(symbol.unitCount)
    }

    private fun near(at: Point): Point = EvenGrid(Point(step, step)).nearest(at)

    fun turn(turn: SymbolOrientation, name: String) = document.change(name, symbol.placed(chosen, Point.ZERO, turn, ::near))

    fun delete() {
        val left = symbol.items.filterIndexed { index, _ -> index !in chosen }
        // Every symbol has its texts, so that these are only hidden.
        val texts = symbol.fields.mapIndexed { i, field -> if (-1 - i in chosen) field.copy(isVisible = false) else field }
        chosen = emptySet()
        document.change("Delete", symbol.copy(items = left, fields = texts))
    }

    /** Changes the one item that is chosen. */
    fun edit(name: String, change: (LibraryItem) -> LibraryItem) = document.change(name, symbol.mapped(chosen, change))

    private fun edit(id: String, title: String, explains: String, key: Int, run: () -> Unit) =
        action(id, title, explains, key, { pen == null && chosen.isNotEmpty() }, run = run)

    private fun action(
        id: String,
        title: String,
        explains: String,
        key: Int,
        enabled: () -> Boolean = { true },
        other: Int? = null,
        ctrl: Boolean = false,
        run: () -> Unit,
    ) = KeyAction(
        id = "$TOOLS.$id",
        title = title,
        explains = explains,
        context = PART_KEYS,
        defaults = listOfNotNull(key, other).map { KeyChord(it, control = ctrl) },
        enabled = enabled,
        run = run,
    )

    private companion object {
        const val TOOLS = "dittotrace.symbol.tools"
        val PART_KEYS = KeyContext("dittotrace.symbol", "Symbol of a part")

        /** How many pixels off a thing a press still chooses it. */
        const val REACH = 5
    }
}
