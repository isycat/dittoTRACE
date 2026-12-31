package dittotrace.app

import dittotrace.board.project.ruleSettings
import dittotrace.board.rules.BoardCheck
import dittotrace.files.Json
import dittotrace.model.Severity
import dittotrace.project.Project
import dittotrace.project.boardSettings
import dittotrace.project.withBoardSettings
import dittotrace.project.withSettings
import dittotrace.schematic.checks.Check
import dittotrace.schematic.files.checkSettings

/** Something the design is checked for, which can be several checks of the kernel that a person sees as one. */
internal class CheckRow(
    val name: String,
    val about: String,
    private val keys: List<String>,
    private val usual: List<Severity>,
    private val path: String,
) {
    /** How grave it is before anyone sets it. */
    val default: Severity get() = usual.gravest()

    /** How grave it is in [levels], the severities by the keys of their checks. */
    fun level(levels: Map<String, Severity>): Severity = keys.indices.map { levels[keys[it]] ?: usual[it] }.gravest()

    fun isChanged(levels: Map<String, Severity>): Boolean = keys.indices.any { at ->
        levels[keys[at]].let { it != null && it != usual[at] }
    }

    /** The [settings] with this as grave as [level]. */
    fun set(settings: Json.Object, level: Severity): Json.Object =
        keys.fold(settings) { all, key -> all.with("$path.$key", Json.Text(level.word)) }

    fun reset(settings: Json.Object): Json.Object = keys.fold(settings) { all, key -> all.without("$path.$key") }

    companion object {
        fun board(name: String, about: String, vararg checks: BoardCheck) =
            CheckRow(name, about, checks.map { it.key }, checks.map { it.usual }, "board.design_settings.rule_severities")

        fun schematic(name: String, about: String, vararg checks: Check) =
            CheckRow(name, about, checks.map { it.key }, checks.map { it.usual }, "erc.rule_severities")
    }
}

/** Checks that stand together under a [title]. */
internal class CheckGroup(val title: String, val rows: List<CheckRow>)

private fun List<Severity>.gravest() = GRAVEST.first { it in this || it == GRAVEST.last() }

private val GRAVEST = listOf(Severity.ERROR, Severity.WARNING, Severity.IGNORED)

/** The name of a level in the files. */
private val Severity.word: String
    get() = when (this) {
        Severity.ERROR -> "error"
        Severity.WARNING -> "warning"
        else -> "ignore"
    }

/** How grave each check is for the board of this design that is in the view, by the keys of the checks. */
internal val DesignDocument.boardLevels: Map<String, Severity>
    get() = board?.let { ruleSettings(project.boardSettings(it)).severities }.orEmpty().mapKeys { it.key.key }

internal val DesignDocument.sheetLevels: Map<String, Severity>
    get() = checkSettings(project.head.settings).severities.mapKeys { it.key.key }

/** Whether the rules of the board in the view can be changed. */
internal val DesignDocument.hasOpenRules: Boolean get() = board?.isLocked == false

/** Why the rules of the board can't be changed, or nothing where they can. */
internal val DesignDocument.whyClosed: String
    get() = if (board == null) {
        "This design has no board yet"
    } else if (hasOpenRules) {
        ""
    } else {
        IS_LOCKED
    }

/** This design's project with other settings for its board. */
internal fun DesignDocument.withBoard(change: (Json.Object) -> Json.Object): Project =
    board?.let { project.withBoardSettings(it, change(project.boardSettings(it))) } ?: project

/** This design's project with other settings for its schematic. */
internal fun DesignDocument.withSheets(change: (Json.Object) -> Json.Object): Project = project.withSettings(change(project.head.settings))

/** What a board is checked for, in the order of the page: before and after the rules of the person's own there is nothing else. */
internal val BOARD_CHECKS = listOf(
    CheckGroup(
        "Connections",
        listOf(
            CheckRow.board("Missing", "Pads of one net that no copper joins yet", BoardCheck.UNCONNECTED),
            CheckRow.board("Shorted", "Copper of two nets that touches", BoardCheck.SHORT, BoardCheck.TRACKS_CROSSING),
            CheckRow.board("Loose ends", "Tracks and vias with an unconnected end", BoardCheck.DANGLING_TRACK, BoardCheck.DANGLING_VIA),
        ),
    ),
    CheckGroup(
        "Spacing",
        listOf(
            CheckRow.board("Copper too close", "Copper of two nets with less than their gap between them", BoardCheck.CLEARANCE),
            CheckRow.board("Copper too close to the edge", "Copper that the cut around the board could reach", BoardCheck.EDGE_CLEARANCE),
            CheckRow.board(
                "Hole too close to a hole",
                "Holes that a drill could break into one",
                BoardCheck.HOLE_TO_HOLE,
                BoardCheck.HOLES_AT_ONE_PLACE,
            ),
            CheckRow.board("Creepage too short", "The way along the surface between two nets of high voltage", BoardCheck.CREEPAGE),
        ),
    ),
    CheckGroup(
        "Tracks and pairs",
        listOf(
            CheckRow.board("Width", "Tracks narrower or wider than their net may have", BoardCheck.TRACK_WIDTH),
            CheckRow.board("Length", "Nets that are too short or too long", BoardCheck.LENGTH),
            CheckRow.board("Equal lengths", "Nets that are not as long as each other", BoardCheck.SKEW),
            CheckRow.board(
                "Pair gap",
                "The two tracks of a pair too close, or too far apart",
                BoardCheck.PAIR_GAP,
                BoardCheck.PAIR_UNCOUPLED,
            ),
            CheckRow.board("Vias", "Nets with more vias than they may have", BoardCheck.VIA_COUNT),
        ),
    ),
    CheckGroup(
        "Holes and vias",
        listOf(
            CheckRow.board(
                "Size",
                "Holes and vias that are too small or too large to be made",
                BoardCheck.HOLE_SIZE,
                BoardCheck.VIA_DIAMETER,
            ),
            CheckRow.board("Ring", "Too little copper around a hole", BoardCheck.ANNULAR_WIDTH),
            CheckRow.board(
                "Laser vias",
                "Laser vias that can't be drilled or stacked as they are",
                BoardCheck.MICROVIA_HOLE_SIZE,
                BoardCheck.MALFORMED_MICROVIA_STACK_SPAN,
                BoardCheck.MICROVIA_STACK_NOT_FILLED,
                BoardCheck.MICROVIA_STACK_DEPTH,
                BoardCheck.MICROVIA_CROSSES_CORE,
                BoardCheck.MICROVIA_SPANS_DIELECTRICS,
            ),
        ),
    ),
    CheckGroup(
        "Parts",
        listOf(
            CheckRow.board("Overlap", "Parts that stand in each other's room", BoardCheck.COURTYARDS_OVERLAP),
            CheckRow.board(
                "Courtyard",
                "Courtyards with an open or crossing outline, or with another part's hole inside",
                BoardCheck.MALFORMED_COURTYARD,
                BoardCheck.PLATED_HOLE_IN_COURTYARD,
                BoardCheck.BARE_HOLE_IN_COURTYARD,
            ),
            CheckRow.board(
                "Library",
                "Footprints that no library has, or has in another form",
                BoardCheck.NOT_IN_LIBRARY,
                BoardCheck.DIFFERS_FROM_LIBRARY,
            ),
        ),
    ),
    CheckGroup(
        "Print and mask",
        listOf(
            CheckRow.board("Print over pads", "Print that the mask's openings cut off", BoardCheck.SILK_OVER_MASK),
            CheckRow.board("Thin text", "Print too small or too thin to be read", BoardCheck.TEXT_HEIGHT, BoardCheck.LINE_WIDTH),
        ),
    ),
)

internal val SHEET_CHECKS = CheckGroup(
    "On the schematic",
    listOf(
        CheckRow.schematic("Pin not connected", "Pins with nothing on them that aren't marked as unused", Check.PIN_NOT_CONNECTED),
        CheckRow.schematic("Power without a source", "Pins that take power from a net that nothing feeds", Check.POWER_NOT_DRIVEN),
        CheckRow.schematic(
            "Name used once",
            "Names that join nothing, as they are nowhere else",
            Check.LABEL_OF_ONE_PIN,
            Check.SINGLE_GLOBAL_LABEL,
        ),
    ),
)
