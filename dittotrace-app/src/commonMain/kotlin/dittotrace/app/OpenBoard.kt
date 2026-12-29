package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Zone
import dittotrace.board.lengths.NetList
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
import dittotrace.project.withBoard
import dittotrace.project.withSchematic
import dittotrace.schematic.Schematic
import dittotrace.work.Progress
import dittotrace.work.StopSign
import dittotrace.work.mapInParallel

/** A [board] of a [project], ready to be looked at and worked on under its [rules]. It doesn't change: work on it gives another. */
internal class OpenBoard private constructor(
    val project: Project,
    val board: ProjectBoard,
    val rules: RuleBook,
    private val before: Lazy<NetList>?,
) {
    val view: BoardView get() = rules.facts.view
    val painting: BoardPainting by lazy { BoardPainting(view) }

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
    fun with(rules: RuleBook): OpenBoard = OpenBoard(saved(rules.facts.board, isFilled = false), board, rules, netsKnown)

    /** This with [rules] for a later state of the board, whose areas have the copper that is right for it. */
    fun withFilled(rules: RuleBook): OpenBoard = OpenBoard(saved(rules.facts.board, isFilled = true), board, rules, netsKnown)

    /** A locked board stays in the project as it is. */
    private fun saved(content: Board, isFilled: Boolean): Project =
        if (board.isLocked) project else project.withBoard(board, content, isFilled)

    /** This in the design with another [schematic]. */
    fun beside(schematic: Schematic): OpenBoard = OpenBoard(project.withSchematic(schematic), board, rules, netsKnown)

    /** This in another state of its [project], in which the board is the same. */
    fun inProject(project: Project): OpenBoard = OpenBoard(project, board, rules, netsKnown)

    /** This with the copper of its areas and with what its tables say, or null where that is there. */
    fun filled(stop: StopSign = StopSign.NEVER, progress: Progress = Progress.NONE): OpenBoard? {
        if (project.hasCopper(board)) return null
        return filledAs(ZoneFiller(rules, stop, progress).fill().board)
    }

    /** This with its copper as [poured] has it, which is this board filled. */
    fun filledAs(poured: Board): OpenBoard {
        val content = if (board.isLocked) poured else rules.after(poured).facts.withTablesUpdated()
        return OpenBoard(project.withBoard(board, content), board, rules.after(content), netsKnown)
    }

    /** This, with the triangles of its copper areas made, which takes too long to do it while a picture is drawn. */
    fun withAreasReady(): OpenBoard {
        val fills = view.board.all<Zone>().flatMap { it.fills.values }
        mapInParallel(fills.size) { fills[it].polygons.triangles }
        return this
    }

    companion object {
        fun of(project: Project, board: ProjectBoard): OpenBoard =
            OpenBoard(project, board, project.openBoard(board, ComputerClock).rules, null)
    }
}
