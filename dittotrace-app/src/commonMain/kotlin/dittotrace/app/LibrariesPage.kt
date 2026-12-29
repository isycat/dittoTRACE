package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Checkbox
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.SettingsAside
import com.isycat.compose.ditto.SettingsPage
import com.isycat.compose.ditto.SettingsSection
import com.isycat.compose.ditto.Tone
import com.isycat.compose.ditto.Tree
import com.isycat.compose.ditto.TreeItem
import dittotrace.library.search.LibraryEntry
import dittotrace.model.LibraryId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.ui.Notice

/** What the page of libraries shows: which library, and which part of it. */
internal class LibrariesSight {
    /** The key of the library whose parts are listed. */
    var library: String? by mutableStateOf(null)
    var part: LibraryId? by mutableStateOf(null)
    var search: String by mutableStateOf("")
    var filter: String by mutableStateOf("")

    /** The keys of what is newer in a library, but not to be taken over. */
    var left: Set<String> by mutableStateOf(emptySet())

    /** Shows the parts of the library [key], with [part] chosen. */
    fun open(key: String?, part: LibraryId? = null) {
        library = key
        this.part = part
        filter = ""
    }
}

/** Where the parts of the design come from. */
@Composable
internal fun librariesPage(design: DesignDocument): SettingsPage {
    val sight = design.rules.libraries
    val shelf = design.shelf
    val page = RulesPage.LIBRARIES
    val isOpen = design.rules.page == page
    LaunchedEffect(isOpen) { if (isOpen) shelf.look() }
    if (isOpen) shelf.Kept()
    val libraries = shelf.libraries
    val newer by produceState(emptyList<NewerPart>(), libraries, isOpen) {
        if (isOpen && libraries != null) value = withContext(Dispatchers.Default) { NewerPart.of(design.project, shelf.newest) }
    }
    val open = libraries?.find { it.key == sight.library }
    val finder = Finder(shelf, rememberCoroutineScope(), directoryAsked()) { design.context?.tell(Notice(it, tone = Tone.Warning)) }
    return SettingsPage(
        page.name,
        page.title,
        page.icon(),
        listOfNotNull(
            SettingsSection("Libraries", action = { Button("Add a library", finder::add, icon = DittoIcons.Add) }) {
                Libraries(sight, libraries, finder)
            },
            if (newer.isEmpty()) null else SettingsSection("Newer in the library") { NewerParts(design, newer) },
        ),
        aside = open?.let { library ->
            SettingsAside(library.name, { sight.open(null) }, actions = {
                IconButton(DittoIcons.Add, "New part", { PartDocument.new(design, library) }, size = IconSize.Small, bare = true)
            }) { Parts(design, library) }
        },
    )
}

/** Asks for directories with parts. What goes wrong is told by [tell]. */
private class Finder(val shelf: PartShelf, val scope: CoroutineScope, val choose: AskForDirectory, val tell: (String) -> Unit) {
    fun add() = ask("Add a library") { shelf.add(it) }

    fun find(library: PartLibrary) = ask("Find ${library.name}") { shelf.find(library, it) }

    private fun ask(title: String, take: suspend (FilePath) -> String?) {
        scope.launch {
            val problem = try {
                choose(title)?.let { take(it) }
            } catch (failed: FileProblem) {
                failed.message
            }
            problem?.let(tell)
        }
    }
}

@Composable
private fun ColumnScope.Libraries(sight: LibrariesSight, libraries: List<PartLibrary>?, finder: Finder) {
    SearchField(sight.search, { sight.search = it }, "Search every library", Modifier.fillMaxWidth().padding(bottom = 10.dp))
    if (libraries == null) {
        LoadingMark(Modifier.align(Alignment.CenterHorizontally))
    } else if (sight.search.isBlank()) {
        ItemList(
            libraries.map { ListItem(it.key, it.name, about = it.inWords(), icon = it.icon, color = it.color, trail = it.trail(finder)) },
            sight.library,
            { sight.open(it) },
            menu = { key -> libraries.first { it.key == key }.menu(finder) },
        )
    } else {
        val found = remember(libraries, sight.search) {
            libraries.flatMap { library ->
                library.parts.search(sight.search).map {
                    library to
                        it
                }
            }
        }
        if (found.isEmpty()) return EmptyState("Nothing found")
        ItemList(
            found.take(MOST).map { (library, part) ->
                ListItem(library.key to part.id, part.id.name, part.kindWord, SheetIcons.Part, about = "In ${library.name}")
            },
            sight.library?.let { library -> sight.part?.let { library to it } },
            { pick -> sight.open(pick?.first, pick?.second) },
        )
    }
}

private fun PartLibrary.inWords(): String = when {
    kind == PartLibrary.Kind.DESIGN -> "In this project, " + listOfNotNull(
        many(parts.symbols.size, "part"),
        parts.blocks.size.takeIf { it > 0 }?.let { many(it, "block") },
    ).joinToString(", ")
    kind == PartLibrary.Kind.APP -> "Comes with the app, kept up to date"
    isFound && parts.blocks.isNotEmpty() -> "${address.orEmpty()}, ${many(parts.blocks.size, "block")}"
    isFound -> address.orEmpty()
    else -> "Not found, $address"
}

private val PartLibrary.icon get() = if (isFound) RulesIcons.Libraries else DittoIcons.Warning

private val PartLibrary.color @Composable get() = if (isFound) androidx.compose.ui.graphics.Color.Unspecified else Ditto.colors.warning

private fun PartLibrary.trail(finder: Finder): (@Composable () -> Unit)? = if (isFound) {
    null
} else {
    (
        {
            Button("Find it", { finder.find(this) })
        }
        )
}

private fun PartLibrary.menu(finder: Finder): List<MenuEntry> = if (kind != PartLibrary.Kind.COMPUTER) {
    emptyList()
} else {
    listOf(
        MenuItem("Read it again", DittoIcons.Refresh) { finder.shelf.look() },
        MenuItem("Take it out", DittoIcons.Delete, deletes = true) { finder.shelf.remove(this) },
    )
}

/** What a library has newer than the design, to be taken over. */
@Composable
private fun ColumnScope.NewerParts(design: DesignDocument, newer: List<NewerPart>) {
    val sight = design.rules.libraries
    fun turn(key: String) {
        sight.left = if (key in sight.left) sight.left - key else sight.left + key
    }
    ItemList(
        newer.map { each ->
            val isTaken = each.key !in sight.left
            ListItem(each.key, each.title, about = each.about, picture = { Checkbox(isTaken, { turn(each.key) }, each.title) })
        },
        null,
        { key -> key?.let(::turn) },
    )
    val chosen = newer.filter { it.key !in sight.left }
    val name = updateInWords(chosen)
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.End) {
        Button(
            name,
            {
                design.change(name, NewerPart.update(design.project, chosen))
            },
            kind = ButtonKind.Main,
            enabled = chosen.isNotEmpty(),
            tip = if (chosen.isEmpty()) "Tick what to update first" else "",
        )
    }
}

private fun updateInWords(chosen: List<NewerPart>): String {
    val parts = chosen.flatMap { it.parts }.distinct().size
    val blocks = chosen.count { it.isBlock }
    val said = listOfNotNull(
        many(parts, "part").takeIf { parts > 0 || blocks == 0 },
        many(blocks, "block").takeIf { blocks > 0 },
    )
    return "Update ${said.joinToString(" and ")}"
}

/** The parts of [library], and what the chosen one looks like. */
@Composable
private fun ColumnScope.Parts(design: DesignDocument, library: PartLibrary) {
    val sight = design.rules.libraries
    SearchField(sight.filter, { sight.filter = it }, "Filter parts")
    val found = remember(library, sight.filter) { library.parts.search(sight.filter, Int.MAX_VALUE) }
    val blocks = remember(library, sight.filter) { PartBlock.search(library.parts.blocks.values, sight.filter) }
    if (found.isEmpty() && blocks.isEmpty()) {
        return EmptyState(
            if (library.parts.run {
                    symbols.isEmpty() && this.blocks.isEmpty()
                }
            ) {
                "There are no parts in it"
            } else {
                "Nothing found"
            },
        )
    }
    if (blocks.isNotEmpty()) {
        ItemList(blocks.map { ListItem(it.id, it.id.name, icon = ToolIcons.Block, about = it.inWords) }, null, {})
    }
    if (found.isEmpty()) return
    Tree(
        found.map { it.row() },
        setOfNotNull(sight.part),
        { chosen -> sight.part = chosen.firstOrNull() },
        Modifier.heightIn(max = LIST),
        onEnter = { PartDocument.open(design, library, it) },
        menu = { id -> listOf(MenuItem("Edit part", DittoIcons.Edit) { PartDocument.open(design, library, id) }) },
        ordered = false,
        lazy = rememberLazyListState(),
    )
    val part = sight.part?.let(library.parts.symbols::get) ?: return
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        SymbolPreview(part, Modifier.weight(1f))
        FootprintPreview(library.parts.footprintsFor(part.id).firstOrNull()?.let(library.parts.footprints::get), Modifier.weight(1f))
    }
    Button("Edit part", { PartDocument.open(design, library, part.id) }, Modifier.align(Alignment.End), icon = DittoIcons.Edit)
}

private fun LibraryEntry.row() = TreeItem(id, id.name, icon = SheetIcons.Part, detail = kindWord)

private val LIST = 420.dp

/** The most that a search over all libraries shows. */
private const val MOST = 60
