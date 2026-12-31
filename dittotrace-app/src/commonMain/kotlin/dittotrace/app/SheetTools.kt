package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.compose.ditto.BarPlace
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.Tool
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye
import dittotrace.schematic.Label
import dittotrace.schematic.Line
import dittotrace.schematic.Schematic
import dittotrace.schematic.connectionPoints
import dittotrace.schematic.isConnectedAt
import dittotrace.schematic.isWired
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext

/** The tools of the schematic of [document], of which one is in the hand. */
internal class SheetTools(private val document: DesignDocument) : FlatHand {
    /** What is chosen, by the tool that is there when no other is in the hand. */
    val choice = SheetChoice(document)
    val edits = SheetEdits(document, choice)
    val order = SheetOrder(document, choice)
    val names = SheetNames(document, choice)
    val rows = RowNames(document, choice)

    /** What is done with the nets that are chosen by their names. */
    val grouping = NetGrouping(
        document,
        { null },
        { document.sheets.nets?.netNames.orEmpty() },
        { document.sheets.netsChosen },
    ) { choice.refusal = it }

    /** Whether the list of sheets has the many parts of one type in one row. */
    val groupsByType: Boolean get() = document.wishes.groupsByType

    /** Whether nets are chosen by their names, which then are what the keys act on. */
    private val hasNets: Boolean get() = document.sheets.netsChosen.isNotEmpty()

    private fun canGroup() = pen == null && (hasNets || choice.items.isNotEmpty())

    /** What a right press on the list of nets offers for those that are chosen in it. */
    fun onNets(): List<MenuEntry> =
        if (document.sheets.netsChosen.isEmpty()) emptyList() else grouping.menu(keysOf("nets.group"), keysOf("nets.ungroup"))
    val menus = SheetMenus(document)
    val copying = SheetCopying(document, this)
    val sights get() = document.sheets
    val adder = PartAdder(document)
    val replace = SheetReplace(document)

    /** Puts something new on the sheet, while that is the tool in the hand. */
    var pen: SheetPen? by mutableStateOf(null)
        private set

    /** What the held tools of the bar show, which is what was put on a sheet last. */
    private var lastPut: Set<SheetKind> by mutableStateOf(emptySet())

    /** The net that the next symbol for power is for. */
    var power: String by mutableStateOf(PowerSymbols.USUAL.first())

    /** Where the bar of the tools is. */
    val place = document.places.bar("schematic")

    val keyActions: List<KeyAction> = listOf(
        action("part", "Add a part", "Finds a part and puts it on the sheet", KeyCodes.A) { take(SheetKind.PART) },
        action("wire", "Draw a wire", "Starts a wire with the next press", KeyCodes.W) { take(SheetKind.WIRE) },
        action("bus", "Draw a bus", "Starts a bus with the next press", KeyCodes.W, shift = true) { take(SheetKind.BUS) },
        action("name", "Name a wire", "Puts a name on the wire that you press", KeyCodes.N) { take(SheetKind.NAME) },
        action("power", "Add power", "Puts a wire on a net for power", KeyCodes.P) { take(SheetKind.POWER) },
        action("sheet", "Add a sheet", "Draws a sheet within this one", KeyCodes.S) { take(SheetKind.SHEET) },
        action("replace", "Find and replace", "Finds texts and puts another in their place", KeyCodes.H, ctrl = true) { startReplace() },
        action("finish", "Finish this wire", "Keeps the wire up to its last corner", KeyCodes.F, {
            pen != null
        }, KeyCodes.ENTER) { finish() },
        action("drop", "Stop", "Drops what is under way, then puts the tool away", KeyCodes.ESCAPE, {
            pen != null || choice.items.isNotEmpty() || choice.frame != null || replace.isOpen
        }) { stop() },
        edit("delete", "Delete", "Takes what is selected off the sheet", KeyCodes.DELETE) { edits.delete() },
        action("turn", "Rotate", "Rotates what is selected by a quarter", KeyCodes.R, {
            adder.hangs || (pen == null && choice.items.isNotEmpty())
        }) { if (adder.hangs) adder.turn() else edits.turn() },
        edit("part.edit", EDIT_PART, "Opens the symbol of the selected part in a tab of its own", KeyCodes.E) { edits.editPart() },
        edit("lock", "Lock", "Keeps what is selected where it is, or lets it go again", KeyCodes.L) { edits.lock(!edits.isLocked) },
        // One key each for nets and for things: a key runs only one action.
        action("nets.group", "Group", GROUPS, KeyCodes.G, ::canGroup, ctrl = true) { if (hasNets) grouping.group() else order.group() },
        action("nets.ungroup", "Ungroup", UNGROUPS, KeyCodes.G, ::canGroup, shift = true, ctrl = true) {
            if (hasNets) grouping.ungroup() else order.ungroup()
        },
    ) + copying.keys { id, (title, explains), key, enabled, run -> action(id, title, explains, key, enabled, ctrl = true, run = run) }

    fun bar(): List<List<Tool>> = listOf(
        listOf(
            Tool("Select", TraceIcons.Select, on = pen == null) { putAway() },
            tool(SheetKind.PART),
            held("Draw a wire", listOf(SheetKind.WIRE, SheetKind.BUS)),
            tool(SheetKind.NAME),
            tool(SheetKind.POWER),
            held("Add a sheet", listOf(SheetKind.SHEET, SheetKind.SHEET_PIN)),
            tool(SheetKind.NOT_CONNECTED),
            held("Draw", DRAWN),
            tool(SheetKind.TEXT),
        ),
    )

    private fun tool(kind: SheetKind) = Tool(kind.title, kind.icon, keys = keysOf(kind), on = pen?.kind == kind) { take(kind) }

    private fun keysOf(kind: SheetKind) = when (kind) {
        SheetKind.PART -> "part"
        SheetKind.WIRE -> "wire"
        SheetKind.BUS -> "bus"
        SheetKind.NAME -> "name"
        SheetKind.POWER -> "power"
        SheetKind.SHEET -> "sheet"
        else -> null
    }?.let { listOf(keysOf(it)) }.orEmpty()

    /** The tool [name], held for others of its kind. It is the one of [kinds] that was in the hand last, or else its first one. */
    private fun held(name: String, kinds: List<SheetKind>): Tool {
        val shown = kinds.firstOrNull { it in lastPut } ?: kinds.first()
        return Tool(name, shown.icon, keys = keysOf(shown), on = pen?.kind in kinds, family = kinds.map(::tool)) { take(shown) }
    }

    /** Opens the panel that finds texts. */
    fun startReplace() {
        putAway()
        replace.open()
    }

    /** Takes the tool that puts something new of [kind] on a sheet. */
    fun take(kind: SheetKind) {
        replace.close()
        adder.drop()
        pen = SheetPen(kind)
        lastPut = lastPut.filterTo(HashSet()) { it.shape != kind.shape && !(it in DRAWN && kind in DRAWN) } + kind
        choice.choose(emptySet())
    }

    fun putAway() {
        adder.drop()
        pen = null
    }

    /** One step back: from what is under way, then from the tool, then from what is chosen. */
    private fun stop() {
        val tool = pen
        if (tool != null) {
            if (!adder.drop() && !tool.drop()) pen = null
        } else if (replace.isOpen) {
            replace.close()
        } else if (!choice.putBack()) {
            choice.choose(emptySet())
        }
    }

    fun finish() {
        pen?.let { tool -> tool.finish()?.let { putNew(tool.kind, it) } }
    }

    /** The name or text that was just put on the sheet and has yet to be typed. */
    var newName: Uuid? by mutableStateOf(null)

    private fun putNew(kind: SheetKind, points: List<Point>) {
        val schematic = document.project.loadSchematic() ?: return
        val path = choice.sheet?.view?.place?.file ?: return
        val name = if (kind == SheetKind.POWER) power else names.nameFor(points.first())
        val made = NewOnSheet(schematic, path).put(kind, points, name)
        made.schematic?.let { keepNew(kind, it) }
        newName = names.chosen?.takeIf { it.words != null }?.id
        choice.refusal = made.refusal
    }

    private fun placePart(at: Point) {
        if (!adder.hangs) return
        val made = adder.placeAt(at) ?: return
        choice.keep(SheetKind.PART.title, made)
        adder.goOn()
    }

    /** What has words is chosen at once, so that they can be written. */
    fun keepNew(kind: SheetKind, schematic: Schematic) {
        val new = choice.keep(kind.title, schematic)
        if (kind.shape != PenShape.WIRE && kind != SheetKind.POWER) choice.choose(new)
    }

    override fun press(at: Point, how: Pressing) {
        val tool = pen ?: return choice.press(at, reach, how.adds, how.next)
        val place = near(at)
        if (tool.kind == SheetKind.PART) return placePart(place)
        tool.press(place, ends = joinsAt(place))?.let { putNew(tool.kind, it) }
    }

    override fun under(at: Point): List<Under> = if (pen == null) choice.under(at, reach) else emptyList()

    override fun hover(at: Point) {
        copying.pointer = at
        val tool = pen ?: return
        if (tool.kind == SheetKind.PART) adder.hangAt(near(at)) else tool.move(near(at))
    }

    override fun lift(at: Point): Boolean {
        if (pen == null) choice.lift(at, reach)
        return pen == null
    }

    override fun carry(to: Point) = choice.carry(to)

    override fun letGo(how: Pressing) = choice.letGo(how.adds)

    /** What a right press at [at] opens. */
    override fun menu(at: Point): List<MenuEntry> {
        val tool = pen ?: return if (choice.pointAt(at, reach)) menus.onChosen(at) else copying.onNothing(::keysOf)
        return toolMenu(::keysOf, tool.points.size > 1, ::finish, ::putAway)
    }

    private val reach: Int get() {
        val sheet = choice.sheet ?: return 0
        return (REACH * (document.sheets[sheet.view.path].eye?.scale ?: 0.0) * FlatEye.SHEET_UNITS).toInt()
    }

    /** The place nearest to [at] where something can be joined, or else that on the grid. */
    private fun near(at: Point): Point {
        val view = (if (pen?.kind == SheetKind.PART) adder.settled() else choice.sheet)?.view ?: return at
        // Not what is hit there: a pin stands out of the body that a part is picked by.
        val places = view.near(boxOf(at).inflated(reach)).flatMap { view.file.connectionPoints(view.file.items[it]) }
        val nearest = places.minByOrNull { (it - at).run { dot(this) } }
        return nearest?.takeIf { (it - at).run { dot(this) } <= reach.toLong() * reach } ?: SHEET_GRID.nearest(at)
    }

    /** Whether a wire that comes to [at] meets a pin there, or another wire. */
    private fun joinsAt(at: Point): Boolean {
        val view = choice.sheet?.view ?: return false
        return view.near(boxOf(at).inflated(1)).any { handle ->
            val item = view.file.items[handle]
            item !is Label && (view.file.isConnectedAt(item, at) || (item is Line && item.isWired && handle in view.hits(at, 1)))
        }
    }

    private fun boxOf(at: Point) = Box(at.x, at.y, at.x, at.y)

    /** The first key of the action [id], as a menu writes it. */
    fun keysOf(id: String): String = keyActions.first { it.id == "$TOOLS.$id" }.defaults.first().text()

    /** A key for what is chosen, while nothing else is under way. */
    private fun edit(id: String, title: String, explains: String, key: Int, run: () -> Unit) =
        action(id, title, explains, key, { pen == null && choice.items.isNotEmpty() }, run = run)

    private fun action(
        id: String,
        title: String,
        explains: String,
        key: Int,
        enabled: () -> Boolean = { true },
        other: Int? = null,
        shift: Boolean = false,
        ctrl: Boolean = false,
        run: () -> Unit,
    ) = KeyAction(
        id = "$TOOLS.$id",
        title = title,
        explains = explains,
        context = SHEET_KEYS,
        defaults = listOfNotNull(key, other).map { KeyChord(it, control = ctrl, shift = shift) },
        enabled = { document.side == DesignDocument.Side.SCHEMATIC && enabled() },
        run = run,
    )

    private companion object {
        const val TOOLS = "dittotrace.schematic.tools"

        /** Where the keys of a schematic act. */
        val SHEET_KEYS = KeyContext("dittotrace.schematic", "Schematic")

        /** How many pixels off a thing a press still chooses it. */
        const val REACH = 6

        /** What only shows something. */
        val DRAWN = listOf(SheetKind.DRAWING, SheetKind.RECTANGLE, SheetKind.CIRCLE)
    }
}
