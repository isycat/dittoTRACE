package dittotrace.app

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.FloatingMenus
import com.isycat.compose.ditto.PanelPlaces
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import dittotrace.board.Footprint
import dittotrace.model.Layer
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import dittotrace.project.withNewBoard
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext
import toolkit.files.FilePath
import toolkit.ui.MenuItem
import toolkit.ui.TextFocus
import toolkit.ui.model.Edit
import toolkit.ui.model.UndoStack

/** A design that is open: its [project], and which of its boards is shown. */
class DesignDocument(
    file: FilePath,
    project: Project,
    untitled: Boolean,
    /** What the program has open beside this, or null where it is in none. */
    internal val context: DocumentContext? = null,
) : EditorDocument {
    override var file: FilePath by mutableStateOf(file)
        private set
    override var untitled: Boolean by mutableStateOf(untitled)
        private set

    var project: Project by mutableStateOf(project)
        private set

    /** The project as it is where it is kept, or null where that place was let go of. */
    private var saved: Project? by mutableStateOf(project)

    /** Counts how often it was saved since it is open. */
    internal var timesSaved: Int by mutableStateOf(0)
        private set

    /** The board in the view, or null where the design has none. */
    var board: ProjectBoard? by mutableStateOf(project.head.boards.firstOrNull())
        private set

    /** The board in the view as it is worked on, or null until it is read. It can be that of an earlier state of the project. */
    internal var openBoard: OpenBoard? by mutableStateOf(null)
        private set

    internal val boardsBefore = BoardsBefore()

    /** The edit that made the project what it is, or null where it is as it was opened. */
    private var last: DesignEdit? = null

    /** The project as it was before boards followed it in a step of their own that was undone. They are left as they are then. */
    private var leftBehindOnPurpose: Project? = null

    /** Stands for the edit that made the project what it is. What boards follow it with is a part of it. */
    internal val lastEdit: Any? get() = last

    /** Whether the boards are not to follow the schematic until something else is done. */
    internal val isLeftBehind: Boolean get() = project === leftBehindOnPurpose

    private val labelClasses = LabelClasses()

    /**
     * Puts [changed] in the place of the project, as one step that can be undone by that [name]. The classes that labels give to nets
     * are a part of that step, and so are the teardrops of boards that it changes.
     */
    internal fun change(name: String, changed: Project) = perform(name, changed.withTeardropsSince(project, openBoard))

    private fun perform(name: String, changed: Project) =
        undo.perform(DesignEdit(name, project, labelClasses.after(project, changed), last))

    /** Has the boards as [followed] says. That belongs to the edit it follows from, and is a step of its own where there was none. */
    internal fun follow(followed: Project) {
        val edit = last ?: return undo.perform(DesignEdit("Match the schematic", project, followed, null, isFollowing = true))
        edit.after = followed
        project = followed
        board = board?.let { followed.head.board(it.file) }
    }

    /** Whether a dialog about the design is open. */
    internal val hasDialog: Boolean get() = exporting != null || printing != null || newDirectory != null || leftBehind != null

    /** Whether nothing is being dragged, drawn or asked for in a panel, so that the boards can be compared and changed. */
    internal val isFree: Boolean
        get() = tools.job == null && tools.route == null && tools.put == null && !tools.sketcher.isBusy &&
            !tools.choice.isInHand && tools.choice.carrying == null &&
            sheetTools.pen == null && sheetTools.choice.carried == null

    /** Has [board] in the view from now on. What was put off about it is asked again then, unless it is [onlySeen] for a question. */
    internal fun show(board: ProjectBoard, onlySeen: Boolean = false) {
        if (!onlySeen) leftovers.opened(board)
        if (board.file == this.board?.file) return
        tools.putAway()
        tools.jobs.drop()
        tools.choice.choose(emptySet())
        openBoard = null
        this.board = project.head.board(board.file) ?: return
    }

    /** Takes on a board as [name] left it, as one step that can be undone. One that is locked stays as it is. */
    internal fun change(name: String, worked: OpenBoard) {
        if (board?.isLocked == true) return tools.choice.refuseLocked()
        val now = openBoard?.let(worked::withTeardropsSince) ?: worked
        perform(name, now.project)
        openBoard = now
        // Where labels changed the classes of nets, the board is read again under its new rules.
        if (project === now.project) boardsBefore.keep(now)
    }

    /** Adds the first board, whose outline is drawn before anything else. */
    internal fun startBoard() {
        change("Start the board", project.withNewBoard(FIRST_BOARD))
        board = project.head.boards.first()
        sight.layer = Layer.EDGE_CUTS
        tools.take(PutKind.RECTANGLE)
    }

    /** Takes on the board in the view as it was read or filled, which is no edit. */
    internal fun take(read: OpenBoard, of: Project) {
        if (project !== of) return
        if (saved === project) saved = read.project
        if (leftBehindOnPurpose === project) leftBehindOnPurpose = read.project
        last?.takeIf { it.after === project }?.after = read.project
        project = read.project
        openBoard = read.also(boardsBefore::keep)
        tools.choice.keepIn(read.view.board)
    }

    /** Which side of the design is in the view. One without a board starts with its schematic. */
    internal var side: Side by mutableStateOf(if (board == null) Side.SCHEMATIC else Side.BOARD)

    internal val sight = BoardSight(if (context == null) LayerTints() else LayerTints.OF_COMPUTER) { tools.kept }
    internal val sheets = SheetSights()
    internal val solidSight = SolidSight()
    internal val hiddenParts = HiddenParts()
    internal val small = SmallView()
    internal val wishes = if (context == null) Wishes() else Wishes.OF_COMPUTER
    internal val places = if (context == null) KeptPlaces() else KeptPlaces.OF_COMPUTER
    internal val cubeSpot = places.cube("solid")
    internal val tools = BoardTools(this)
    internal val frameKey = FrameKey({ flatSight }, { chosenBox() })
    internal val solidKeys = SolidKeys(this)
    internal val problems = BoardProblems(this)

    internal val filling = BoardWork("Filling copper", "The copper was not filled", "Fill again") { ToolIcons.Area }

    /** Whether something else is asked or told over the board. */
    internal val isAsking: Boolean
        get() = questions.isAsking || filling.isTelling || problems.work.isTelling

    /** What parts can be taken from. */
    internal val shelf = PartShelf(this)
    internal val sheetTools = SheetTools(this)
    internal val sheetProblems = SheetProblems(this)
    internal val sheetJoins = SheetJoins(this)
    internal val equal = EqualGroups(this)
    internal val boardJoins = BoardJoins(this)
    internal val toPlace = WaitingParts(this)
    internal val footprintQuestion = FootprintQuestion(this)
    internal val inStep = InStep(this)
    internal val leftovers = LeftoverQuestions(this)
    internal val questions = QuestionQueue(this)
    internal val drawings = Drawings(this)
    internal val variants = Variants(this)
    internal val boardPanels =
        PanelPlaces(
            listOf(VARIANTS, LAYERS, DRAWINGS, TO_PLACE, CLICKS, AREA_ORDER, UNCONNECTED, PROBLEMS, BOARD_NETS, GIT),
            listOf(LENGTHS, AUTO, ROUTE, GAP, PROBLEM, PAD, PLACE, SEVERAL, AREA, SHAPE, WORDS, TABLE, VARIANT),
            emptySet(),
            emptyMap(),
            AT_FOOT,
            null,
        )
    internal val solidPanels = PanelPlaces(listOf(PARTS, GIT), listOf(PLACE), emptySet(), emptyMap(), AT_FOOT, null)
    internal val sheetPanels =
        PanelPlaces(
            listOf(SHEETS, NETS, PROBLEMS, GIT),
            listOf(PROBLEM, PART, SEVERAL, POWER, SHEET_WORDS),
            setOf(NETS),
            emptyMap(),
            AT_FOOT,
            null,
        )

    override val title: String get() = if (isProjectPlace(file)) file.name else file.nameWithoutExtension

    /** What it lies in: a project in its own directory, and one file beside others. One that was never saved comes from where it would go. */
    internal val directory: FilePath? get() = if (!untitled && isProjectPlace(file)) file else file.parent
    override val dirty: Boolean get() = project !== saved
    override val undo: UndoStack = UndoStack()

    /** Where a key is for more than one that can be done, the first of them is. */
    override val keyActions: List<KeyAction> =
        listOf(sight.turnOver, exportKey(this), printKey(this)) + tools.keyActions + sheetTools.keyActions +
            frameKey.action + solidKeys.actions

    /** The rules of this design, whose tab closes with this one. */
    internal val rules = RulesDocument(this)

    /** What the board in the view is itself, in a tab of its own. */
    internal val setup = SetupDocument(this)

    /** The table of its parts, whose tab closes with this one too. */
    internal val barRoom = BarRoom()
    internal val partsTable = PartsDocument(this)

    /** The part whose footprint is to be opened, or null. */
    internal var footprintWanted: Footprint? by mutableStateOf(null)

    /** The parts that are worked on in tabs of their own. */
    internal var parts: List<PartDocument> by mutableStateOf(emptyList())

    override fun commands(): List<MenuItem> = listOfNotNull(
        MenuItem(SAVE_AS_PROJECT, icon = DittoIcons.AccountTree) { newDirectory = NewDirectory(this) }.takeIf {
            untitled || !isProjectPlace(file)
        },
        MenuItem(EXPORT, exportKey(this).defaults.first().text(), ExportIcons.Export) { export() },
        MenuItem(PRINTING, printKey(this).defaults.first().text(), PaperIcons.Print) { print() },
        MenuItem("All parts", icon = PartIcons.Table) { showParts() },
        MenuItem(BoardAddJob.TITLE, icon = DittoIcons.Add) { addBoard() },
        MenuItem("Board setup", icon = DittoIcons.Tune) { setup.show() },
        MenuItem("Rules", icon = TraceIcons.Rules) { showRules() },
    )

    /** What is asked about before the design is exported, or null while that is not wanted. */
    internal var exporting: Exporting? by mutableStateOf(null)

    internal fun export() {
        exporting = Exporting(this, if (context == null) ExportChoices() else ExportChoices.OF_COMPUTER)
    }

    /** What is asked about before the design is printed, or null while that is not wanted. */
    internal var printing: Exporting? by mutableStateOf(null)

    /** Asks how the side in the view is printed. */
    internal fun print() {
        printing = toPrint(this)
    }

    /** Shows the rules in their tab, at [page] where one is given. */
    internal fun showRules(page: RulesPage? = null) {
        page?.let { rules.page = it }
        context?.show(rules)
    }

    /** Shows all parts in their tab. */
    internal fun showParts() {
        context?.show(partsTable)
    }

    override fun close() {
        listOf(setup, rules, partsTable).forEach { context?.close(it) }
        // One that is not saved stays, so that nothing is lost.
        parts.filter { !it.dirty }.forEach { context?.close(it) }
        // The window remembers the steps of the document it showed last, and each step has the whole design.
        undo.clear()
        last = null
    }

    private val unfinished = UnfinishedSaves()

    override fun snapshot(): DocumentSnapshot = DesignSnapshot(project, saved.takeUnless { untitled }, file, unfinished) { written, taken ->
        file = written
        untitled = false
        saved = taken
        timesSaved++
    }

    /** What git does to it: it changes the files under it, or lets go of them. */
    internal val kept = Kept()

    internal inner class Kept {
        /** Has [read] in place of the project, as its files were changed. The steps before led to something else, so they go. */
        fun replaceBy(read: Project) {
            tools.putAway()
            tools.jobs.drop()
            tools.choice.choose(emptySet())
            boardJoins.leave()
            undo.clear()
            last = null
            leftBehindOnPurpose = null
            openBoard = null
            project = read
            saved = read
            board = board?.let { read.head.board(it.file) } ?: read.head.boards.firstOrNull()
        }

        /** Forgets where it is kept. It stays open, with all of it unsaved. */
        fun letGo() {
            file = placeOfNew(title)
            untitled = true
            saved = null
        }
    }

    /** What did not come along from KiCad, until the person was told. */
    internal var leftBehind: LeftBehind? by mutableStateOf(null)

    /** Asks for the directory that this design becomes a project in. */
    internal var newDirectory: NewDirectory? by mutableStateOf(null)

    @Composable
    override fun Content(modifier: Modifier) {
        // A press on the tab gives the keyboard to the first thing here that takes it: the view, and no button on it that Enter would press.
        BoxWithConstraints(modifier.answers(this).focusable()) {
            val wide = maxWidth
            inStep.KeptUp()
            leftovers.Worked()
            questions.KeptUp()
            KeepPlaces()
            leftBehind?.let { left -> LaunchedEffect(left) { left.tell(this@DesignDocument) } }
            newDirectory?.let { SaveAsProject(it) }
            exporting?.let { ExportDialog(it) }
            printing?.let { PrintDialog(it) }
            tools.job?.let { job -> LaunchedEffect(job) { job.work() } }
            FootprintOpened(this@DesignDocument)
            when (side) {
                Side.SCHEMATIC -> places.Kept("schematic") { SchematicScreen(this@DesignDocument, Modifier) }
                Side.BOARD -> places.Kept("board") { BoardScreen(this@DesignDocument, Modifier) }
                Side.SOLID -> places.Kept("solid") { SolidScreen(this@DesignDocument, Modifier) }
            }
            // A part that is added needs the room of its panel.
            val isAddingPart = side == Side.SCHEMATIC && sheetTools.pen?.kind == SheetKind.PART
            if (wide >= NARROW && !isAddingPart) SmallView(this@DesignDocument)
            Row(
                Modifier.padding(start = panelsShown.besideLeft, top = 16.dp, end = VIEW_EDGE).then(barRoom.watched(wide)),
                Arrangement.spacedBy(8.dp),
            ) {
                SideTabs(this@DesignDocument)
                if (side != Side.SCHEMATIC && openBoard != null) FloatingMenus(tools.menus.overView())
                if (side == Side.SCHEMATIC && sheets.shown != null) FloatingMenus(sheetTools.menus.overView())
            }
            CubeAndEye(this@DesignDocument)
        }
    }

    private inner class DesignEdit(
        override val name: String,
        private val before: Project,
        var after: Project,
        private val previous: DesignEdit?,
        private val isFollowing: Boolean = false,
    ) : Edit {
        override fun apply() {
            show(after)
            last = this
        }

        override fun revert() {
            // The edit before can have become more since, as boards followed it.
            show(previous?.after ?: before)
            last = previous
            if (isFollowing) leftBehindOnPurpose = project
        }

        private fun show(state: Project) {
            tools.jobs.drop()
            boardJoins.leave()
            project = state
            board = board?.let { state.head.board(it.file) } ?: state.head.boards.firstOrNull()
        }
    }

    @Composable
    private fun KeepPlaces() {
        places.Keep("board", tools.place)
        places.Keep("schematic", sheetTools.place)
    }

    /** The panels over the view that is shown. */
    internal val panelsShown: PanelPlaces
        get() = when (side) {
            Side.SCHEMATIC -> sheetPanels
            Side.BOARD -> boardPanels
            Side.SOLID -> solidPanels
        }

    internal enum class Side(val words: String) {
        SCHEMATIC("Schematic"),
        BOARD("Board"),
        SOLID("3D"),
        ;

        /** Whether the board is seen, flat or in space. */
        val showsBoard: Boolean get() = this != SCHEMATIC
    }

    private companion object {
        const val FIRST_BOARD = "Board"
    }
}

/** The key that asks what the design is exported as, whichever of its sides is seen. */
private fun exportKey(design: DesignDocument) = KeyAction(
    id = "dittotrace.export",
    title = "Export",
    explains = "Asks what the design is exported as",
    context = KeyContext("dittotrace.design", "Design"),
    defaults = listOf(KeyChord(KeyCodes.E, control = true)),
    run = { design.export() },
)

/** The key that asks how the design is printed, whichever of its sides is seen. */
private fun printKey(design: DesignDocument) = KeyAction(
    id = "dittotrace.print",
    title = "Print",
    explains = "Asks how the design is printed",
    context = KeyContext("dittotrace.design", "Design"),
    defaults = listOf(KeyChord(KeyCodes.P, control = true)),
    run = { design.print() },
)

/** Enter and Escape answer what a job of [design] asks, wherever the keyboard is, unless what has it takes them for itself. */
@Composable
private fun Modifier.answers(design: DesignDocument): Modifier {
    val keys = remember { FocusRequester() }
    var hasKeys by remember { mutableStateOf(false) }
    // A press beside everything that takes the keyboard leaves it with nothing, and then no key would be heard here.
    return onKeyEvent(design::answer).onFocusChanged { hasKeys = it.hasFocus }.focusRequester(keys).pointerInput(design) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                if (event.type == PointerEventType.Release && design.tools.job?.asks != null && !hasKeys) keys.requestFocus()
            }
        }
    }
}

/** The same for lists, which would take Enter for their row. */
internal fun Modifier.answersFirst(design: DesignDocument) = onPreviewKeyEvent { !TextFocus.typing && design.answer(it) }

private fun DesignDocument.answer(event: KeyEvent): Boolean {
    val question = tools.job?.asks.takeIf { side == DesignDocument.Side.BOARD && event.type == KeyEventType.KeyDown }
    return when (event.key) {
        Key.Enter, Key.NumPadEnter -> question?.answer(isLikely = true)
        Key.Escape -> question?.answer(isLikely = false)
        else -> null
    } != null
}

/** Right of the panels at the left, with 16 on both sides of them. */
internal val PanelPlaces.besideLeft: Dp get() = width(Edge.Left) + 32.dp

/** What stands beside Save in the menu. */
internal const val SAVE_AS_PROJECT = "Save as project…"
internal const val EXPORT = "Export…"
internal const val PRINTING = "Print…"

/** The panels, by the names their places are kept under. */
internal const val LAYERS = "layers"
internal const val DRAWINGS = "drawings"
internal const val TABLE = "table"
internal const val VARIANTS = "variants"
internal const val VARIANT = "variant"
internal const val BOARD_NETS = "board-nets"
internal const val PARTS = "parts"
internal const val ROUTE = "route"
internal const val GAP = "gap"
internal const val PAD = "pad"
internal const val PLACE = "place"
internal const val WORDS = "words"
internal const val CLICKS = "clicks"
internal const val SEVERAL = "several"
internal const val AREA = "area"
internal const val SHAPE = "shape"
internal const val TO_PLACE = "to-place"
internal const val AREA_ORDER = "area-order"
internal const val PROBLEMS = "problems"
internal const val PROBLEM = "problem"
internal const val UNCONNECTED = "not-connected"
internal const val AUTO = "auto"
internal const val LENGTHS = "lengths"
internal const val SHEETS = "sheets"
internal const val NETS = "nets"
internal const val PART = "part"
internal const val POWER = "power"
internal const val PINS = "pins"
internal const val PIN = "pin"
internal const val PADS = "pads"
internal const val FOOTPRINT = "footprint"
internal const val SHEET_WORDS = "sheet-words"
internal const val GIT = "git"

/** Those that stand at the foot of their side. */
private val AT_FOOT = setOf(GIT)
