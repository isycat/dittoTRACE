package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Preset
import com.isycat.compose.ditto.PresetGroup
import com.isycat.compose.ditto.RecentDocument
import com.isycat.compose.ditto.StartAction
import com.isycat.ditto.github.ui.GitHubActions
import com.isycat.editormodule.Command
import com.isycat.editormodule.frame.HostStart
import com.isycat.editormodule.frame.recentMenu
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostMenu
import dittotrace.project.ProjectHead
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext
import toolkit.appshell.keys.KeyDeclaration
import toolkit.appshell.keys.chordOf
import toolkit.files.FilePath
import toolkit.files.shown
import toolkit.text.loc
import toolkit.ui.MenuItem
import toolkit.ui.keyCaps

/** The page without a design: what one begins with, those worked on lately, and samples. */
@Composable
internal fun StartScreen(state: HostDocuments, program: EditorProgram) {
    val keymap = state.settings.keymap
    val bringIn = KeyAction(BRING_IN) { state.askKicad() }
    val git = TraceProgram.git
    val fromGitHub = GitHubActions.Open.takeIf { it.available(git.controller) }?.let { action ->
        StartAction(action.title.loc, "A project in a repository", action.icon) { action.run(git.controller) }
    }
    val actions = listOfNotNull(
        StartAction("New design", "A schematic and a board", DittoIcons.Add, keyCaps(keymap.label(Command.NEW))) { state.newDocument() },
        StartAction("Open", "A design saved before", DittoIcons.FolderOpen, keyCaps(keymap.label(Command.OPEN))) { state.chooseFile() },
        fromGitHub,
        StartAction(BRING_IN_TITLE, "Schematic and board", ExportIcons.BringIn, keyCaps(keymap.label(BRING_IN))) { state.askKicad() },
    )
    val samples = Sample.entries.map { Preset(it.title, it.drawing, it.about) { state.show(it.open(state.moduleContext), DesignType) } }
    val modifier = Modifier.onKeyEvent { event ->
        val action = if (event.type == KeyEventType.KeyDown) chordOf(event)?.let { keymap.action(it, listOf(bringIn)) } else null
        action?.run?.invoke()
        action != null
    }
    Box(modifier) { HostStart(state, program, actions, recentDesigns(state), listOf(PresetGroup("Samples", samples))) }
}

/** Those worked on lately with what they look like. A project goes by its directory. */
private fun recentDesigns(state: HostDocuments): List<RecentDocument> = state.recentKept.distinctBy { placeOf(it.file) }.map { kept ->
    val file = kept.file
    val place = placeOf(file)
    RecentDocument(
        nameOf(file),
        place.shown,
        kept.missing,
        onFind = { state.findRecent(file) },
        onRemove = { state.recentKept.map { it.file }.filter { placeOf(it) == place }.forEach(state::forgetRecent) },
        onOpen = { state.open(file) },
        icon = DesignType.icon,
        line = place.parent?.shown.orEmpty(),
        menu = { recentMenu(state, place, kept.missing) },
    ) { DesignPicture(state.moduleContext.files, file, DesignType.icon) }
}

/** What a person sees as the design in [file]: a project's directory, or the file. */
internal fun placeOf(file: FilePath): FilePath = file.parent?.takeIf { file.name == ProjectHead.FILE } ?: file

internal fun nameOf(file: FilePath): String = placeOf(file).let { if (isProjectPlace(it)) it.name else it.nameWithoutExtension }

internal val BRING_IN = KeyDeclaration(
    id = "dittotrace.bring-in",
    title = BRING_IN_TITLE,
    explains = "Asks which KiCad project becomes a new design",
    context = KeyContext("dittotrace.start", "Start page"),
    defaults = listOf(KeyChord(KeyCodes.I, control = true)),
)

/** The menu of the program in the order of the designs, with what the design in front has. */
internal fun traceMenu(state: HostDocuments, rows: HostMenu): List<MenuItem> {
    val (saving, rest) = rows.document.partition { it.label in BESIDE_SAVE }
    val (printing, others) = rest.partition { it.label == PRINTING }
    val kicad = MenuItem("KiCad design", icon = ExportIcons.BringIn, searchAs = "Import a KiCad design") { state.askKicad() }
    val refusal = state.drawingRefusal()
    val drawing = MenuItem(
        "Drawing, DXF or SVG",
        icon = DittoIcons.Image,
        enabled = refusal == null,
        tip = refusal,
        searchAs = DrawingFile.TITLE,
    ) { state.bringInDrawing() }
    val git = TraceProgram.git
    return listOf(
        listOfNotNull(
            rows.new.shownAs("New", DittoIcons.NoteAdd),
            rows.open.shownAs(icon = DittoIcons.FolderOpen),
            git.entry(GitHubActions.Open),
            rows.recent.shownAs("Recent", DittoIcons.History),
        ),
        listOf(rows.save, rows.saveAs.shownAs(icon = ExportIcons.SaveAs)) + saving.filter { it.label == SAVE_AS_PROJECT } +
            listOfNotNull(git.entry(GitHubActions.Connect), git.entry(GitHubActions.Disconnect)) +
            saving.filter { it.label != SAVE_AS_PROJECT } +
            MenuItem("Import", icon = DittoIcons.Download, children = listOf(kicad, drawing)) + printing,
        others,
        listOfNotNull(rows.preferences, rows.about, rows.quit?.shownAs(icon = DittoIcons.Close)),
    ).filter { it.isNotEmpty() }.reduce { before, next -> before + MenuItem.SEPARATOR + next }
}

/** What of a design stands with Save. */
private val BESIDE_SAVE = setOf(SAVE_AS_PROJECT, EXPORT)
