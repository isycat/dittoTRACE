package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Preferences
import com.isycat.compose.ditto.SettingsPage
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import toolkit.files.FilePath
import toolkit.ui.model.UndoStack

/** The rules of a [design] in a tab of their own: what it is checked against, and where its parts come from. They are saved and undone with it. */
internal class RulesDocument(private val design: DesignDocument) : EditorDocument {
    var page: RulesPage by mutableStateOf(RulesPage.COPPER)

    /** The name of the net group whose settings are open. */
    var group: String? by mutableStateOf(null)

    /** Whether the lengths among the settings of a group are unfolded. */
    var showsLengths: Boolean by mutableStateOf(false)

    /** What the page of libraries shows. */
    val libraries = LibrariesSight()

    /** What the page of checks shows. */
    val checks = ChecksSight()

    override val file: FilePath get() = design.file
    override val untitled: Boolean get() = design.untitled
    override val title: String get() = "${design.title} rules"
    override val icon: ImageVector get() = TraceIcons.Rules
    override val undo: UndoStack get() = design.undo

    /** The tab of the design asks about what is unsaved. */
    override val dirty: Boolean get() = false

    override fun snapshot(): DocumentSnapshot? = design.snapshot()

    @Composable
    override fun Content(modifier: Modifier) {
        val pages = RulesPage.entries.map { it to it.of(design) }
        Preferences(
            pages.map { it.second },
            page.name,
            { key -> page = RulesPage.valueOf(key) },
            modifier.background(Ditto.colors.surface),
        )
    }
}

/** The pages of the rules, in their order. */
internal enum class RulesPage(val title: String, val icon: () -> ImageVector) {
    COPPER("Copper", { ToolIcons.Area }),
    NET_GROUPS("Net groups", { PartIcons.NetGroup }),
    CHECKS("Checks", { TraceIcons.Rules }),
    LIBRARIES("Libraries", { RulesIcons.Libraries }),
    ;

    /** This page for [design]. */
    @Composable
    fun of(design: DesignDocument): SettingsPage = when (this) {
        COPPER -> copperPage(design)
        NET_GROUPS -> netGroupsPage(design)
        CHECKS -> checksPage(design)
        LIBRARIES -> librariesPage(design)
    }
}
