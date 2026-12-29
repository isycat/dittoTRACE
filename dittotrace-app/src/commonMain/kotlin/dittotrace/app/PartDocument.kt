package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import dittotrace.model.LibraryId
import dittotrace.schematic.LibrarySymbol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import toolkit.appshell.keys.KeyAction
import toolkit.files.FilePath
import toolkit.ui.Notice
import toolkit.ui.model.Edit
import toolkit.ui.model.UndoStack

/** A part that is worked on in a tab of its own, beside the [design] that it is for. It is undone and saved apart from that. */
internal class PartDocument(
    internal val design: DesignDocument,
    symbol: LibrarySymbol,
    home: PartHome,
    /** What the part is called in its library now, or null for one that is new there. */
    keptAs: LibraryId?,
) : EditorDocument {
    /** The part as it is worked on. */
    var symbol: LibrarySymbol by mutableStateOf(symbol)
        private set

    /** The library that it is saved in. */
    var home: PartHome by mutableStateOf(home)
        private set
    var keptAs: LibraryId? by mutableStateOf(keptAs)
        private set
    private var saved: Pair<LibrarySymbol, PartHome>? by mutableStateOf(if (keptAs == null) null else symbol to home)

    val tools = SymbolTools(this)
    val panels = PanelPlaces(listOf(PINS), listOf(PIN, PART), emptySet())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override val file: FilePath get() = design.file
    override val untitled: Boolean get() = false
    override val title: String get() = symbol.name
    override val icon: ImageVector get() = SheetIcons.Part
    override val undo: UndoStack = UndoStack()
    override val dirty: Boolean get() = saved.let { it == null || it.first !== symbol || it.second != home }
    override val keyActions: List<KeyAction> get() = tools.keyActions

    /** A copy would have to be put into a library, which only saving does. */
    override val canAutoSave: Boolean get() = false

    override fun snapshot(): DocumentSnapshot? = null

    override fun crashCopy(): DocumentSnapshot? = null

    /** Puts [changed] in the place of the part, as one step that can be undone by that [name]. */
    fun change(name: String, changed: LibrarySymbol) = change(name, changed, home)

    /** Has the part saved in [library] from now on. */
    fun move(library: PartHome) = change("Change the library", symbol, library)

    private fun change(name: String, changed: LibrarySymbol, library: PartHome) {
        if (changed != symbol || library != home) undo.perform(PartEdit(name, symbol to home, changed to library))
    }

    override suspend fun saveAndWait(): SaveOutcome {
        val part = symbol to home
        return when (val outcome = PartSaver(design).save(part.first, part.second, keptAs)) {
            is SavedPart.Refused -> SaveOutcome.NotSaved(outcome.why)
            is SavedPart.Done -> {
                saved = part
                keptAs = outcome.id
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
        scope.launch {
            val outcome = saveAndWait()
            if (outcome is SaveOutcome.NotSaved) design.context?.tell(Notice(outcome.why, tone = Tone.Warning))
        }
    }

    @Composable
    override fun Content(modifier: Modifier) = SymbolScreen(this, modifier)

    private inner class PartEdit(
        override val name: String,
        private val before: Pair<LibrarySymbol, PartHome>,
        private val after: Pair<LibrarySymbol, PartHome>,
    ) : Edit {
        override fun apply() = show(after)

        override fun revert() = show(before)

        private fun show(state: Pair<LibrarySymbol, PartHome>) {
            symbol = state.first
            home = state.second
            tools.keepIn(symbol)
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
        fun open(design: DesignDocument, symbol: LibrarySymbol) = show(design, symbol, design.home, symbol.id)

        /** Begins a new part in [library]. */
        fun new(design: DesignDocument, library: PartLibrary) {
            val home = if (library.kind == PartLibrary.Kind.APP) design.home else library.home
            val taken = library.parts.symbols.keys.map { it.name }
            val name = (listOf(NEW) + (2..taken.size + 2).map { "$NEW $it" }).first { it !in taken }
            show(design, NewInSymbol.part(LibraryId(home.name, name)), home, null)
        }

        private fun show(design: DesignDocument, symbol: LibrarySymbol, home: PartHome, keptAs: LibraryId?) {
            val open = design.parts.find { keptAs != null && it.keptAs == keptAs && it.home == home }
            val part = open ?: PartDocument(design, symbol, home, keptAs).also { design.parts += it }
            design.context?.show(part)
        }

        private const val NEW = "New part"
    }

    override fun close() {
        design.parts -= this
    }
}
