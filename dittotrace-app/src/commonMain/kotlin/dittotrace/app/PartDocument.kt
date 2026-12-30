package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.PanelPlaces
import com.isycat.compose.ditto.Tone
import com.isycat.editormodule.Command
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.SaveOutcome
import dittotrace.board.Footprint
import dittotrace.model.LibraryId
import dittotrace.schematic.FieldKind
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.Symbol
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import toolkit.appshell.keys.KeyAction
import toolkit.files.FilePath
import toolkit.ui.Notice
import toolkit.ui.model.Edit
import toolkit.ui.model.UndoStack

/** This by the name that the [placed] part knows it by, with the footprint that was chosen for that. */
internal fun LibrarySymbol.asOn(placed: Symbol): LibrarySymbol {
    val footprint = placed.fields.find { it.kind == FieldKind.FOOTPRINT }?.text.orEmpty()
    return copy(id = placed.source).run { if (footprint.isEmpty()) this else with(FieldKind.FOOTPRINT, footprint) }
}

/** What of a part is undone and saved together. */
internal class PartState(
    val symbol: LibrarySymbol,
    /** The library that it is saved in. */
    val home: PartHome,
    /** Its footprint once that was changed here, or null while it is as the libraries have it. */
    val footprint: Footprint? = null,
) {
    fun isSame(other: PartState): Boolean = symbol === other.symbol && home == other.home && footprint === other.footprint
}

/** A part that is worked on in a tab of its own, beside the [design] that it is for. It is undone and saved apart from that. */
internal class PartDocument(
    internal val design: DesignDocument,
    symbol: LibrarySymbol,
    home: PartHome,
    /** What the part is called in its library now, or null for one that is new there. */
    keptAs: LibraryId?,
    /** Whether there is a symbol to it, and not only a footprint that a symbol without meaning stands for. */
    val hasSymbol: Boolean = true,
) : EditorDocument {
    /** What of a part is looked at. */
    enum class Side(val words: String) { SYMBOL("Symbol"), FOOTPRINT("Footprint") }

    private var state: PartState by mutableStateOf(PartState(symbol, home))
    private var saved: PartState? by mutableStateOf(state.takeIf { keptAs != null || !hasSymbol })

    /** The part as it is worked on. */
    val symbol: LibrarySymbol get() = state.symbol
    val home: PartHome get() = state.home
    var keptAs: LibraryId? by mutableStateOf(keptAs)
        private set
    var side: Side by mutableStateOf(if (hasSymbol) Side.SYMBOL else Side.FOOTPRINT)

    private val usual: Footprint? by derivedStateOf { this.symbol.usualFootprint?.let(LibraryId::parse)?.let(design.shelf::footprint) }

    /** Its footprint, which is empty where no library has one for it. */
    val footprint: Footprint get() = state.footprint ?: usual ?: none
    private val none: Footprint by derivedStateOf { NewInFootprint.empty(LibraryId.repaired(this.symbol.name)) }

    val barRoom = BarRoom()
    val tools = SymbolTools(this)
    val footprintTools = FootprintTools(this)
    val frameKey = FrameKey({ if (side == Side.SYMBOL) tools.sight else footprintTools.sight }, { chosenBox() })
    val panels = PanelPlaces(listOf(PINS), listOf(PIN, PART))
    val footprintPanels = PanelPlaces(listOf(PADS), listOf(PAD, FOOTPRINT))

    /** How often it was asked to be saved. Its tab does that, as not every platform has a thread for windows that is known here. */
    private var asked by mutableIntStateOf(0)

    override val file: FilePath get() = design.file
    override val untitled: Boolean get() = false
    override val title: String get() = if (hasSymbol) symbol.name else footprint.source.name
    override val icon: ImageVector get() = SheetIcons.Part
    override val undo: UndoStack = UndoStack()
    override val dirty: Boolean get() = saved?.isSame(state) != true
    override val keyActions: List<KeyAction>
        get() = (if (side == Side.SYMBOL) tools.keyActions else footprintTools.keyActions) + frameKey.action

    /** A copy would have to be put into a library, which only saving does. */
    override val canAutoSave: Boolean get() = false

    override fun snapshot(): DocumentSnapshot? = null

    override fun crashCopy(): DocumentSnapshot? = null

    /** Puts [changed] in the place of the symbol, as one step that can be undone by that [name]. */
    fun change(name: String, changed: LibrarySymbol) {
        // Another footprint for the part is that of a library again.
        val kept = state.footprint.takeIf { changed.usualFootprint == symbol.usualFootprint }
        if (changed.usualFootprint != symbol.usualFootprint) footprintTools.sight.eye = null
        change(name, PartState(changed, home, kept))
    }

    /** Puts [changed] in the place of the footprint, as [change] does with the symbol. */
    fun change(name: String, changed: Footprint) {
        if (changed != footprint) change(name, PartState(symbol, home, changed))
    }

    /** Has the part saved in [library] from now on. */
    fun move(library: PartHome) = change("Change the library", PartState(symbol, library, state.footprint))

    private fun change(name: String, changed: PartState) {
        val isOther = changed.symbol != symbol || changed.home != home || changed.footprint !== state.footprint
        if (isOther) undo.perform(PartEdit(name, state, changed))
    }

    override suspend fun saveAndWait(): SaveOutcome {
        val part = state
        val wish = PartToSave(part.symbol.takeIf { hasSymbol }, part.footprint, part.home, keptAs)
        return when (val outcome = PartSaver(design).save(wish)) {
            is SavedPart.Refused -> SaveOutcome.NotSaved(outcome.why)
            is SavedPart.Done -> {
                val id = outcome.footprint
                val symbol = if (id == null) part.symbol else part.symbol.with(FieldKind.FOOTPRINT, "$id")
                val now = PartState(symbol, part.home, part.footprint?.run { if (id == null) this else copy(source = id) })
                if (state === part) state = now
                saved = now
                keptAs = outcome.symbol
                SaveOutcome.Saved
            }
        }
    }

    override suspend fun saveAndWait(file: FilePath): SaveOutcome = saveAndWait()

    override fun perform(command: Command): Boolean {
        val isSave = command == Command.SAVE || command == Command.SAVE_AS
        if (isSave) save()
        return isSave
    }

    /** Saves the part, and tells why where it can't. */
    fun save() {
        asked++
    }

    private var answered = 0

    @Composable
    override fun Content(modifier: Modifier) {
        LaunchedEffect(asked) {
            if (asked == answered) return@LaunchedEffect
            answered = asked
            // Another tab may come to the front meanwhile, which must not leave half of it written.
            val outcome = withContext(NonCancellable) { saveAndWait() }
            if (outcome is SaveOutcome.NotSaved) design.context?.tell(Notice(outcome.why, tone = Tone.Warning))
        }
        design.places.Keep("symbol", tools.place)
        design.places.Keep("footprint", footprintTools.place)
        PartScreen(this, modifier)
    }

    private inner class PartEdit(override val name: String, private val before: PartState, private val after: PartState) : Edit {
        override fun apply() = show(after)

        override fun revert() = show(before)

        private fun show(state: PartState) {
            this@PartDocument.state = state
            tools.keepIn(symbol)
            footprintTools.keepIn(footprint)
        }
    }

    companion object {
        /** Opens the part [id] of [library]. One that comes with the app is copied into the design. */
        fun open(design: DesignDocument, library: PartLibrary, id: LibraryId) {
            val symbol = library.parts.symbols[id] ?: return
            val isOwn = library.kind != PartLibrary.Kind.APP
            show(design, symbol, if (isOwn) library.home else design.home, id.takeIf { isOwn })
        }

        /** Opens the part of the design that is [symbol]. */
        fun open(design: DesignDocument, symbol: LibrarySymbol) {
            show(design, symbol, design.home, symbol.id)
        }

        /** Opens the footprint [id], with the [symbol] of a part that is mounted on it where there is one. */
        suspend fun openFootprint(design: DesignDocument, id: LibraryId, symbol: LibrarySymbol?) {
            if (design.shelf.libraries == null) design.shelf.take(design.project)
            val part = if (symbol?.usualFootprint == "$id") {
                show(design, symbol, design.home, symbol.id)
            } else {
                val stands = NewInSymbol.part(id).with(FieldKind.FOOTPRINT, "$id")
                val library = design.shelf.libraries.orEmpty().find { it.kind == PartLibrary.Kind.COMPUTER && id in it.parts.footprints }
                show(design, stands, library?.home ?: design.home, null, hasSymbol = false)
            }
            part.side = Side.FOOTPRINT
        }

        /** Begins a new part in [library]. */
        fun new(design: DesignDocument, library: PartLibrary) {
            val home = if (library.kind == PartLibrary.Kind.APP) design.home else library.home
            val taken = library.parts.symbols.keys.map { it.name }
            val name = (listOf(NEW) + (2..taken.size + 2).map { "$NEW $it" }).first { it !in taken }
            show(design, NewInSymbol.part(LibraryId(home.name, name)), home, null)
        }

        private fun show(
            design: DesignDocument,
            symbol: LibrarySymbol,
            home: PartHome,
            keptAs: LibraryId?,
            hasSymbol: Boolean = true,
        ): PartDocument {
            val open = design.parts.find {
                if (hasSymbol) keptAs != null && it.keptAs == keptAs && it.home == home else !it.hasSymbol && it.symbol.id == symbol.id
            }
            val part = open ?: PartDocument(design, symbol, home, keptAs, hasSymbol).also { design.parts += it }
            design.context?.show(part)
            return part
        }

        private const val NEW = "New part"
    }

    override fun close() {
        design.parts -= this
        // The window remembers the steps of the document it showed last, and with them the design.
        undo.clear()
    }
}
