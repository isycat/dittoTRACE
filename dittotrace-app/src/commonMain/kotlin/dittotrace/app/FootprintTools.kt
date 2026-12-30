package dittotrace.app

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.BarPlace
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.Tool
import dittotrace.board.BoardItem
import dittotrace.board.BoardShape
import dittotrace.board.BoardText
import dittotrace.board.Footprint
import dittotrace.board.Pad
import dittotrace.board.constraints.madeOf
import dittotrace.board.mirrored
import dittotrace.board.moved
import dittotrace.board.rotated
import dittotrace.geometry.Angle
import dittotrace.geometry.Point
import dittotrace.geometry.Segment
import dittotrace.model.Uuid
import dittotrace.painting.FlatEye
import dittotrace.painting.Showing
import dittotrace.snapping.EvenGrid
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext

/** What a tool puts into a footprint. */
internal enum class FootprintPen(
    val title: String,
    private val symbol: () -> ImageVector,
    /** How it is drawn, or null where one press puts it. */
    val sketch: SketchKind? = null,
) {
    PAD("Add a pad", { SymbolIcons.Pad }),
    HOLE("Add a hole", { ToolIcons.Hole }),
    LINE("Line", { SymbolIcons.Line }, SketchKind.LINE),
    BOX("Rectangle", { SymbolIcons.Rectangle }, SketchKind.RECTANGLE),
    MIDDLE_BOX("Centre rectangle", { ToolIcons.MiddleRectangle }, SketchKind.MIDDLE_RECTANGLE),
    CIRCLE("Circle", { SymbolIcons.Circle }, SketchKind.CIRCLE),
    ARC("Arc", { DittoIcons.Curve }, SketchKind.ARC),
    ARC_THROUGH("Arc from 3 points", { DittoIcons.Curve }, SketchKind.ARC_THROUGH),
    TANGENT_ARC("Tangent arc", { DittoIcons.Curve }, SketchKind.TANGENT_ARC),
    SLOT("Slot", { ToolIcons.Slot }, SketchKind.SLOT),
    TRIM("Trim", { ToolIcons.Trim }, SketchKind.TRIM),
    FILLET("Fillet", { SketchToolIcons.Fillet }, SketchKind.FILLET),
    CHAMFER("Chamfer", { SketchToolIcons.Chamfer }, SketchKind.CHAMFER),
    OFFSET("Offset", { SketchToolIcons.Offset }, SketchKind.OFFSET),
    TEXT("Text", { SymbolIcons.Words }),
    MEASURE("Measure", { DittoIcons.Straighten }),
    ;

    val icon: ImageVector get() = symbol()

    companion object {
        /** Those that the tool Draw is held for. */
        val DRAWN = listOf(LINE, BOX, MIDDLE_BOX, CIRCLE, ARC, ARC_THROUGH, TANGENT_ARC, SLOT)

        /** What changes a sketch that is open. */
        val RESHAPING = listOf(TRIM, FILLET, CHAMFER, OFFSET)
    }
}

/** The tools for the footprint of the part in [document], of which one is in the hand. */
internal class FootprintTools(val document: PartDocument) : FlatHand {
    private val footprint: Footprint get() = document.footprint
    val sight = FlatSight()
    val place = document.design.places.bar("footprint")
    val measure = MeasureTool()
    val menus = FootprintMenus(document, this)
    val copying = FootprintCopying(document, this)
    val frame = ChoiceFrame()
    val rows = PadRows(document)

    /** How far apart the points are that things are put on. */
    var step: Int by mutableStateOf(STEP)

    /** What of it is seen. */
    var showing: Showing by mutableStateOf(
        Showing(hasCourtyards = true, hasOutlines = true, hasBodies = false, hasPartNotes = true, dims = false),
    )

    /** Whether the distances between the pads are written beside them. */
    var hasDistances: Boolean by mutableStateOf(true)

    /** The ids of what is chosen in the footprint. */
    var chosen: Set<Uuid> by mutableStateOf(emptySet())

    /** How far what is chosen is carried, or null while it is not. */
    var carried: Point? by mutableStateOf(null)
        private set
    private var grip = Point.ZERO

    var pen: FootprintPen? by mutableStateOf(null)
        private set

    /** What was drawn last, which the tool Draw stands for. */
    private var drawn: FootprintPen by mutableStateOf(FootprintPen.LINE)

    /** Draws shapes, and pulls what is drawn. */
    val sketcher = Sketcher(FootprintGround(this))

    /** The footprint with what is carried where it is now. */
    val shown: Footprint by derivedStateOf {
        val by = carried
        if (by != null) {
            footprint.mapped(chosen) { it.moved(by) }
        } else {
            sketcher.puller.pull?.let { pull ->
                sketcher.puller.pulled
                footprint.madeOf(pull.now)
            } ?: footprint
        }
    }
    val drawing: FootprintDrawing by derivedStateOf { FootprintDrawing.of(shown) }

    /** The pads with copper that are chosen, or none where something else is too. */
    val pads: List<Pad>
        get() = footprint.pads.filter { it.id in chosen && it.kind != Pad.Kind.HOLE }.takeIf { it.size == chosen.size }.orEmpty()

    /** The one thing that is chosen, or null. */
    val one: BoardItem? get() = chosen.singleOrNull()?.let { id -> footprint.things.find { it.id == id } }

    val keyActions: List<KeyAction> = sketchKeys(TOOLS, sketcher, { sketcher.kind != null || isInSketch }, ::takeSketched) + listOf(
        action("pad", "Add a pad", "Puts a pad where you press", KeyCodes.P) { take(FootprintPen.PAD) },
        action("hole", "Add a hole", "Puts a hole without copper where you press", KeyCodes.H) { take(FootprintPen.HOLE) },
        action("draw", "Draw a line", "Starts a line with the next press", KeyCodes.D) { take(FootprintPen.LINE) },
        action("measure", "Measure", "Shows how far two places are apart", KeyCodes.M) { take(FootprintPen.MEASURE) },
        action("drop", "Stop", "Drops what is under way, then puts the tool away", KeyCodes.ESCAPE, {
            pen != null || chosen.isNotEmpty() || sketcher.open.ids != null || frame.ends != null || sketcher.puller.pull != null
        }) { stop() },
        action("delete", "Delete", "Takes what is selected out of the footprint", KeyCodes.DELETE, {
            pen == null && if (isInSketch) sketcher.open.picks.all.isNotEmpty() else chosen.isNotEmpty()
        }) { if (isInSketch) sketcher.open.delete() else delete() },
        edit("turn", "Rotate", "Rotates what is selected by a quarter", KeyCodes.R) { turn() },
        edit("mirror", "Mirror", "Swaps left and right of what is selected", KeyCodes.X) { mirror() },
    ) + copying.keys { id, (title, explains), key, enabled, run -> action(id, title, explains, key, enabled, ctrl = true, run = run) }

    /** Whether a sketch is open, so that only what is of it is chosen and changed. */
    private val isInSketch: Boolean get() = sketcher.open.ids != null

    /** Takes the tool that draws [kind]. The key and the button of the tool in the hand put that away. */
    private fun takeSketched(kind: SketchKind?) =
        (FootprintPen.DRAWN + FootprintPen.RESHAPING).find { it.sketch == kind && it != pen }?.let(::take) ?: putAway()

    fun bar(): List<List<Tool>> = if (isInSketch) sketchBar(sketcher, ::takeSketched) else footprintBar()

    private fun footprintBar(): List<List<Tool>> = listOf(
        listOf(Tool("Select", TraceIcons.Select, keys = listOf("Esc"), on = pen == null) { putAway() }),
        listOf(tool(FootprintPen.PAD), tool(FootprintPen.HOLE), draw(), tool(FootprintPen.TEXT), tool(FootprintPen.MEASURE)),
    )

    private fun tool(kind: FootprintPen) = Tool(kind.title, kind.icon, keys = keysOf(kind), on = pen == kind) {
        // Its own button puts a tool that draws away again.
        if (pen == kind && kind in FootprintPen.DRAWN) putAway() else take(kind)
    }

    private fun draw() = Tool(
        "Draw",
        if (drawn == FootprintPen.LINE) ToolIcons.Draw else drawn.icon,
        keys = keysOf(drawn),
        on = pen in FootprintPen.DRAWN,
        family = FootprintPen.DRAWN.map(::tool),
    ) { if (pen in FootprintPen.DRAWN) putAway() else take(drawn) }

    fun keysOf(kind: FootprintPen): List<String> = when (kind) {
        FootprintPen.PAD -> listOf(keysOf("pad"))
        FootprintPen.HOLE -> listOf(keysOf("hole"))
        FootprintPen.LINE -> listOf(keysOf("draw"))
        FootprintPen.MEASURE -> listOf(keysOf("measure"))
        else -> sketchKeyOf(kind.sketch, sketcher.kind != null || isInSketch)
    }

    /** The first key of the action [id], as a menu writes it. */
    fun keysOf(id: String): String = keyActions.first { it.id == "$TOOLS.$id" }.defaults.first().text()

    fun take(kind: FootprintPen) {
        if (kind.sketch == null || sketcher.goesInto != kind.sketch) putAway()
        if (kind.sketch == null) sketcher.open.close()
        chosen = emptySet()
        pen = kind
        sketcher.take(kind.sketch)
        if (kind in FootprintPen.DRAWN) drawn = kind
    }

    fun putAway() {
        pen = null
        sketcher.take(null)
        measure.drop()
    }

    private fun stop() {
        when {
            frame.drop() -> Unit
            carried != null -> carried = null
            sketcher.stepBack() -> Unit
            measure.drop() -> Unit
            isInSketch && sketcher.open.letGo() -> Unit
            pen != null -> putAway()
            chosen.isNotEmpty() -> chosen = emptySet()
            else -> sketcher.open.close()
        }
    }

    private fun add(name: String, things: List<BoardItem>) {
        document.change(name, NewInFootprint.with(footprint, things))
        chosen = things.mapTo(HashSet()) { it.id }
        if (pen == FootprintPen.TEXT) pen = null
    }

    override fun press(at: Point, how: Pressing) {
        val next = near(at)
        when (pen) {
            null -> if (isInSketch) sketcher.open.press(at, how) else choose(at, how)
            FootprintPen.PAD -> add("Add a pad", listOf(NewInFootprint.pad(footprint, next)))
            FootprintPen.HOLE -> add("Add a hole", listOf(NewInFootprint.hole(next)))
            FootprintPen.TEXT -> add("Text", listOf(NewInFootprint.text(next)))
            FootprintPen.MEASURE -> measure.press(next)
            else -> sketcher.press(at)
        }
    }

    private fun choose(at: Point, how: Pressing) {
        val hits = hits(at)
        val now = chosen.singleOrNull()?.let(hits::indexOf) ?: -1
        val hit = if (how.next && hits.isNotEmpty()) hits[(now + 1) % hits.size] else hits.firstOrNull()
        val line = footprint.drawings.find { it.id == hit }?.takeIf { how.isDouble } as? BoardShape
        chosen = when {
            line != null -> emptySet<Uuid>().also {
                sketcher.open.open(line.joined(footprint.drawings.filterIsInstance<BoardShape>()))
            }
            hit == null -> if (how.adds) chosen else emptySet()
            !how.adds -> setOf(hit)
            hit in chosen -> chosen - hit
            else -> chosen + hit
        }
    }

    private fun hits(at: Point): List<Uuid> = drawing.at(at, (REACH * (sight.eye?.scale ?: 0.0) * FlatEye.BOARD_UNITS).toInt(), showing)

    override fun under(at: Point): List<Under> = if (pen != null || isInSketch) {
        emptyList()
    } else {
        hits(at).map { id ->
            val thing = footprint.things.find { it.id == id }
            Under(
                thing?.inFootprint.orEmpty(),
                detail = (thing as? BoardText)?.content?.text.orEmpty(),
                around = Around(footprint.boxOf(setOf(id))),
            ) {
                chosen = if (it) chosen + id else setOf(id)
            }
        }
    }

    override fun hover(at: Point) {
        copying.pointer = at
        sketcher.pointer = at
        if (pen == FootprintPen.MEASURE) measure.move(near(at))
    }

    override fun lift(at: Point): Boolean {
        if (pen == null && isInSketch) return sketcher.open.lift(at)
        val hits = if (pen == null) hits(at) else emptyList()
        if (hits.isEmpty()) {
            if (pen == null) frame.begin(at)
            return pen == null || sketcher.bends(at)
        }
        val board = footprint.things.filterIsInstance<BoardShape>().associateBy { it.id }
        val held = (chosen + hits.take(1)).mapNotNull(board::get)
        val whole = if (hits.any { it in chosen }) chosen else setOf(hits.first())
        if (sketcher.puller.lift(at, held, whole)) {
            chosen = (sketcher.puller.pull as? HandlePull)?.let { setOf(it.id) } ?: whole
            return true
        }
        chosen = whole
        grip = at
        carried = Point.ZERO
        return true
    }

    override fun carry(to: Point) {
        if (sketcher.isDragging) return sketcher.carry(to)
        frame.drag(to)
        if (carried != null) carried = near(to - grip)
    }

    override fun letGo(how: Pressing) {
        if (sketcher.isDragging) return sketcher.letGo(how.adds)
        val inside = frame.take(footprint.things.map { it.id }) { footprint.boxOf(setOf(it)) }
        if (inside != null) chosen = if (how.adds) chosen + inside else inside
        val by = carried ?: return
        val moved = shown
        carried = null
        if (by != Point.ZERO) document.change("Move", moved)
    }

    override fun menu(at: Point): List<MenuEntry> {
        if (isInSketch) return sketchMenu(sketcher, keysOf("delete"), ::takeSketched)
        if (pen != null) return toolMenu(::keysOf, sketcher.canFinish, sketcher::finish, ::putAway)
        val hit = hits(at).firstOrNull() ?: return copying.onNothing(::keysOf)
        if (hit !in chosen) chosen = setOf(hit)
        return menus.onChosen()
    }

    /** Lets go of what is no longer in [footprint], which another state of the part has. */
    fun keepIn(footprint: Footprint) {
        carried = null
        if (sketcher.puller.pull != null) sketcher.drop()
        val there = footprint.things.mapTo(HashSet()) { it.id }
        chosen = chosen.filterTo(HashSet()) { it in there }
    }

    private fun near(at: Point): Point = EvenGrid(Point(step, step)).nearest(at)

    /** The point of the grid in the middle of what is chosen, which that is turned about. */
    private fun middle(): Point = one?.let { NewInFootprint.anchorOf(it) } ?: near(footprint.boxOf(chosen).center)

    fun turn() = middle().let { middle -> document.change("Rotate", footprint.mapped(chosen) { it.rotated(middle, Angle.QUARTER) }) }

    fun mirror() {
        val middle = middle()
        document.change("Mirror", footprint.mapped(chosen) { it.mirrored(Segment(middle, middle + Point(0, step))) })
    }

    fun delete() {
        val left = footprint.without(chosen)
        chosen = emptySet()
        document.change("Delete", left)
    }

    /** Changes the one thing that is chosen. */
    fun edit(name: String, change: (BoardItem) -> BoardItem) = document.change(name, footprint.mapped(chosen, change))

    private fun edit(id: String, title: String, explains: String, key: Int, run: () -> Unit) =
        action(id, title, explains, key, { pen == null && !isInSketch && chosen.isNotEmpty() }, run = run)

    private fun action(
        id: String,
        title: String,
        explains: String,
        key: Int,
        enabled: () -> Boolean = {
            true
        },
        ctrl: Boolean = false,
        shift: Boolean = false,
        run: () -> Unit,
    ) = KeyAction(
        id = "$TOOLS.$id",
        title = title,
        explains = explains,
        context = FOOTPRINT_KEYS,
        defaults = listOf(KeyChord(key, control = ctrl, shift = shift)),
        enabled = enabled,
        run = run,
    )

    private companion object {
        const val TOOLS = "dittotrace.footprint.tools"
        val FOOTPRINT_KEYS = KeyContext("dittotrace.footprint", "Footprint of a part")

        /** How many pixels off a thing a press still chooses it. */
        const val REACH = 4

        /** A tenth of a millimetre. */
        const val STEP = 100_000
    }
}
