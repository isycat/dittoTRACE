package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.lengths.NetList
import dittotrace.board.project.BoardDefaults
import dittotrace.board.rules.RuleBook
import dittotrace.board.tables.withTablesUpdated
import dittotrace.board.view.BoardView
import dittotrace.board.view.FootprintItem
import dittotrace.board.zones.ZoneFiller
import dittotrace.model.UuidPath
import dittotrace.painting.BoardPainting
import dittotrace.painting.SolidPainting
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import dittotrace.project.boardSettings
import dittotrace.project.withBoard
import dittotrace.project.withSchematic
import dittotrace.schematic.Schematic
import dittotrace.work.Progress
import dittotrace.work.StopSign

/** A [board] of a [project], ready to be looked at and worked on under its [rules]. It doesn't change: work on it gives another. */
internal class OpenBoard private constructor(
    val project: Project,
    val board: ProjectBoard,
    val rules: RuleBook,
    private val before: Lazy<NetList>?,
    /** What an earlier state looked like, from which [painting] takes what is the same. */
    private val looked: BoardPainting?,
) {
    val view: BoardView get() = rules.facts.view
    private val paintingMade = lazy { looked?.takeIf { it.isOf(view) } ?: BoardPainting(view, looked) }
    val painting: BoardPainting by paintingMade
    private val lastLook: BoardPainting? get() = if (paintingMade.isInitialized()) painting else looked

    /** What lines, texts and dimensions are like that are added to the board. */
    val defaults: BoardDefaults by lazy { BoardDefaults.of(project.boardSettings(board)) }

    /** The board in space, which takes a while to work out. */
    val solid: SolidPainting by lazy { SolidPainting(view) }

    private val netsKnown = lazy {
        before?.takeIf { it.isInitialized() }?.value?.after(rules.facts) ?: NetList(rules.facts, rules.settings)
    }

    /** How far each net is, which takes a while on a large board when it is first asked for. */
    val nets: NetList by netsKnown

    /** The [nets] where they were asked for before, as this doesn't wait for them. */
    val netsIfKnown: NetList? get() = netsKnown.takeIf { it.isInitialized() }?.value

    /** The nets that a part takes its power from, ground too. */
    val powerNets: Set<Int> by lazy {
        val nets = HashSet<Int>()
        view.forEach { item -> (item as? FootprintItem)?.item?.pads?.filter { it.pinType.startsWith("power") }?.mapTo(nets) { it.net } }
        nets
    }

    /** The connections that no copper makes yet. */
    val missing: List<MissingLink> get() = missingLinks.value

    /** How many those are, or null until they are worked out. */
    val missingKnown: Int? get() = missingLinks.takeIf { it.isInitialized() }?.value?.size

    /** How many of those are of [nets]. */
    fun missingKnownOf(nets: Set<Int>): Int? = missingLinks.takeIf { it.isInitialized() }?.value?.count { it.net in nets }
    private val missingLinks = lazy { rules.facts.connectivity.value.missingLinks() }

    /** The handles of the footprints for a part that the schematic has at one of [paths]. */
    fun footprintsOf(paths: Set<UuidPath>): Set<Int> = if (paths.isEmpty()) {
        emptySet()
    } else {
        buildSet { view.forEach { if ((it as? FootprintItem)?.item?.origin?.path in paths) add(it.key.handle) } }
    }

    /** This with [rules] for a later state of the board, saved in the project. Areas keep the copper of before until it is [filled]. */
    fun with(rules: RuleBook): OpenBoard = OpenBoard(saved(rules.facts.board, isFilled = false), board, rules, netsKnown, lastLook)

    /** This with [rules] for a later state of the board, whose areas have the copper that is right for it. */
    fun withFilled(rules: RuleBook): OpenBoard = OpenBoard(saved(rules.facts.board, isFilled = true), board, rules, netsKnown, lastLook)

    /** A locked board stays in the project as it is. */
    private fun saved(content: Board, isFilled: Boolean): Project =
        if (board.isLocked) project else project.withBoard(board, content, isFilled)

    /** This in the design with another [schematic]. */
    fun beside(schematic: Schematic): OpenBoard = OpenBoard(project.withSchematic(schematic), board, rules, netsKnown, lastLook)

    /** This in another state of its [project], in which the board is the same. */
    fun inProject(project: Project): OpenBoard = OpenBoard(project, board, rules, netsKnown, lastLook)

    /** This with the copper of its areas and with what its tables say, or null where that is there. */
    fun filled(stop: StopSign = StopSign.NEVER, progress: Progress = Progress.NONE): OpenBoard? {
        if (project.hasCopper(board)) return null
        return filledAs(ZoneFiller(rules, stop, progress).fill().board)
    }

    /** This with its copper as [poured] has it, which is this board filled. */
    fun filledAs(poured: Board): OpenBoard {
        val content = if (board.isLocked) poured else rules.after(poured).facts.withTablesUpdated()
        return OpenBoard(project.withBoard(board, content), board, rules.after(content), netsKnown, lastLook)
    }

    /** This with its [painting] made, which takes too long to do it while a picture is drawn. */
    fun readyToSee(): OpenBoard = also { painting.ready() }

    companion object {
        fun of(project: Project, board: ProjectBoard): OpenBoard =
            OpenBoard(project, board, project.openBoard(board, ComputerClock).rules, null, null)
    }
}
