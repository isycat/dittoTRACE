package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Dp
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsSection
import com.isycat.compose.ditto.Tool
import com.isycat.compose.ditto.asSettingWide
import com.isycat.ditto.github.ui.GitExtension
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.host.ActionBarPiece
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostMenu
import toolkit.appshell.InterfaceSettings
import toolkit.appshell.PreferencesPage
import toolkit.appshell.filesSection
import toolkit.appshell.interfaceSection
import toolkit.ui.Dropdown
import toolkit.ui.MenuItem
import toolkit.ui.SearchResult

/** What dittoTRACE shows as a program of its own, beside what its module brings. */
object TraceProgram {
    /** Git for the projects that are open. */
    internal val git = TraceGit(gitHere())

    /** What the program has beside its module. */
    val extensions: List<EditorExtension> = listOf(GitExtension(git.controller, "dittotrace.git"))

    /** A piece of the bar over a board, by which the person is asked how many buttons there should be. */
    val actionBar: ActionBarPiece
        get() {
            val tools = listOf(
                Tool("Select", TraceIcons.Select, on = true) {},
                Tool("Route a track", TraceIcons.Tracks) {},
                Tool("Distance", DittoIcons.Straighten) {},
            )
            return ActionBarPiece(listOf(tools), listOf(tools, ActionButtons.example))
        }

    /** What it is known by, in its own colours. */
    val mark: Painter = TraceMark()

    /** The same on its tile, as the icon of a window. */
    val icon: Painter = TraceMark(tile = true)

    /** Its name as it writes it, large. */
    @Composable
    fun Name() = TraceName()

    fun pages(state: HostDocuments): List<PreferencesPage> = listOf(generalPage(state.settings.interfaceSettings, SaveWish.OF_COMPUTER))

    /** The menu, in the order of every ditto app. */
    fun menu(state: HostDocuments, rows: HostMenu): List<MenuItem> = traceMenu(state, rows)

    /** What the search finds beside commands in the design in front. */
    fun searchables(state: HostDocuments): List<SearchResult> = designFinds(state)

    /** Where notices hang in the window. */
    fun noticeTop(state: HostDocuments): Dp = dittotrace.app.noticeTop(state)

    /** The page without a design. When it is first seen, it asks how new designs are saved, after how many buttons there should be. */
    @Composable
    fun Start(state: HostDocuments, program: EditorProgram) {
        StartScreen(state, program)
        if (!state.settings.interfaceSettings.asksActionBar) GitQuestion(SaveWish.OF_COMPUTER)
    }

    /** Has the bars filled as the person chose, and git at work. */
    @Composable
    fun KeepBars(state: HostDocuments) {
        val fill = state.settings.actionBar
        SideEffect { ActionButtons.fill = fill }
        git.Layer(state)
    }
}

/** What every ditto app has on its first page, and what new designs are saved as. */
internal fun generalPage(settings: InterfaceSettings, wish: SaveWish): PreferencesPage =
    PreferencesPage.of("General", DittoIcons.Settings, "The interface and files") {
        val files = filesSection(settings)
        listOf(interfaceSection(settings), SettingsSection(files.name, files.settings + savingOf(wish)))
    }

private fun savingOf(wish: SaveWish) = Setting(
    "Save new designs as",
    "What Save offers first. You can still choose the other one each time.",
    default = SaveKind.FILE.title.takeIf { wish.kind != SaveKind.FILE },
    onDefault = { wish.choose(SaveKind.FILE) },
) { Dropdown(wish.kind, SaveKind.entries, SaveKind::title, wish::choose, Modifier.asSettingWide()) }
