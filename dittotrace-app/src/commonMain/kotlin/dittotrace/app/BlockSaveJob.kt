package dittotrace.app

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.ReadValue
import com.isycat.compose.ditto.SelectField
import dittotrace.board.Footprint
import dittotrace.board.Group
import dittotrace.model.LibraryId
import dittotrace.schematic.Sheet
import dittotrace.schematic.Symbol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import toolkit.ui.Notice

/** Keeps what is chosen in the [document] as a block of a library, from [source]. It is called [name] at first. */
internal class BlockSaveJob(private val document: DesignDocument, name: String, private val source: () -> BlockSource) : BoardJob {
    private val saver = BlockSaver(document)
    var name: String by mutableStateOf(name)
    var about: String by mutableStateOf("")
    var home: PartHome by mutableStateOf(document.home)

    /** What is saved, or null until that is put together. */
    private var made: BlockSource? by mutableStateOf(null)

    /** How large the block is, or null until that is known. */
    private var inWords: String? by mutableStateOf(null)
    private var refusal: String? by mutableStateOf(null)
    private var isSaving by mutableStateOf(false)

    private val id: LibraryId? get() = saver.idOf(name, home)

    /** Whether the library has a block of that name already. */
    private val isTaken: Boolean get() = id in document.shelf.all.blocks

    override val shown: OpenBoard? get() = null
    override val isOfDesign: Boolean get() = true
    override val status: List<String> get() = listOfNotNull(name.ifBlank { null }, inWords)

    override suspend fun work() {
        val made = withContext(Dispatchers.Default) { source() }
        inWords = withContext(Dispatchers.Default) { PartBlock(SOME, made.files(SOME.name, "")).inWords }
        this.made = made
    }

    suspend fun save() {
        val id = id ?: return
        val made = made ?: return
        if (isSaving) return
        isSaving = true
        refusal = saver.save(id, withContext(Dispatchers.Default) { made.files(id.name, about.trim()) }, home)
        isSaving = false
        if (refusal != null) return
        cancel()
        document.context?.tell(Notice("${id.name} is a block of ${home.name} now"))
    }

    override fun cancel() = document.tools.jobs.leave(this)

    @Composable
    override fun Panel() {
        document.shelf.Kept()
        val scope = rememberCoroutineScope()
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            // The panel takes the keys as it opens.
            withFrameNanos {}
            first.requestFocus()
        }
        val canSave = id != null && made != null && !isSaving
        val onEnter = {
            if (canSave) scope.launch { save() }
            canSave
        }
        OneOffPanel(
            TITLE,
            { scope.launch { save() } },
            ::cancel,
            main = if (isTaken) "Replace block" else "Save block",
            icon = ToolIcons.Block,
            enabled = canSave,
            why = if (id == null) "Give it a name that a file can have" else "It is being put together",
        ) {
            Field(
                name,
                { name = it },
                "Name",
                Modifier.fillMaxWidth().focusRequester(first),
                placeholder = "Name",
                icon = ToolIcons.Block,
                live = true,
                onEnter = onEnter,
            )
            Field(
                about,
                { about = it },
                "What it does",
                Modifier.fillMaxWidth(),
                placeholder = "What it does",
                live = true,
                onEnter = onEnter,
            )
            PropertyRows {
                PropertyRow("Library") {
                    SelectField(document.homes().map { Option(it, it.name) }, home, { home = it }, "Library", Modifier.weight(1f))
                }
                PropertyRow("Holds") { ReadValue(inWords ?: "–") }
            }
            if (isTaken) NoticeBar("${home.name} has a block called ${id?.name}. This one takes its place.", inPanel = true)
            (refusal ?: made?.lack)?.let { NoticeBar(it, inPanel = true) }
        }
    }

    companion object {
        const val TITLE = "Save as a block"
        private val SOME = LibraryId("", "Block")
    }
}

/** The entry that keeps what is chosen, on the side that is looked at, as a block. */
internal fun saveBlock(document: DesignDocument) = MenuItem(
    BlockSaveJob.TITLE,
    ToolIcons.Block,
    enabled = if (document.side == DesignDocument.Side.SCHEMATIC) document.sheetTools.hasPartChosen else document.hasPartChosen,
    why = "Choose its parts first",
) { document.startSavingBlock() }

/** Whether a part is chosen, or a sheet with parts, and not only wires and symbols for power. */
private val SheetTools.hasPartChosen: Boolean
    get() {
        val symbols = choice.sheet?.view?.file?.symbols.orEmpty()
        return choice.chosen.any { it is Sheet || (it is Symbol && symbols[it.libraryName]?.isPower != true) }
    }

private val DesignDocument.hasPartChosen: Boolean
    get() = openBoard?.view?.board?.items?.let { all -> tools.choice.items.any { all.find(it) is Footprint } } == true

/** Opens the panel that keeps what is chosen as a block. */
private fun DesignDocument.startSavingBlock() {
    val open = openBoard
    val job = if (side == DesignDocument.Side.SCHEMATIC) {
        val place = sheets.shown?.view?.place ?: return
        val schematic = project.loadSchematic() ?: return
        val chosen = sheetTools.choice.items
        BlockSaveJob(this, "") { BlockSource.ofSheet(schematic, place, chosen, open) }
    } else {
        val chosen = tools.choice.items
        val board = open?.view?.board ?: return
        // A group that was given a name says best what it is.
        val group = tools.several.group?.let { board.items.find(it) as? Group }
        BlockSaveJob(this, group?.name.orEmpty()) { BlockSource.ofBoard(open, chosen) }
    }
    tools.putAway()
    sheetTools.putAway()
    tools.jobs.now = job
}

/** The libraries that something new can be saved in: the design's own, and those on the computer. */
internal fun DesignDocument.homes(): List<PartHome> =
    listOf(home) + shelf.libraries.orEmpty().filter { it.kind == PartLibrary.Kind.COMPUTER && it.isFound }.map { it.home }
