package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Preferences
import com.isycat.compose.ditto.SettingsPage
import com.isycat.editormodule.extension.DocumentSnapshot
import com.isycat.editormodule.extension.EditorDocument
import toolkit.files.FilePath
import toolkit.ui.model.UndoStack

/** What the board in the view of a [design] is itself, in a tab of its own. It is saved and undone with the design. */
internal class SetupDocument(private val design: DesignDocument) : EditorDocument {
    var page: SetupPage by mutableStateOf(SetupPage.STACK)

    /** Which layer of the stack has its settings open, from the top. */
    var layer: Int? by mutableStateOf(null)

    /** What is searched for on the pages. */
    private var query by mutableStateOf("")

    override val file: FilePath get() = design.file
    override val untitled: Boolean get() = design.untitled
    override val title: String get() = "${design.title} setup"
    override val icon: ImageVector get() = DittoIcons.Tune
    override val undo: UndoStack get() = design.undo

    /** The tab of the design asks about what is unsaved. */
    override val dirty: Boolean get() = false

    override fun snapshot(): DocumentSnapshot? = design.snapshot()

    /** Shows this tab, at [page] where one is given. */
    fun show(page: SetupPage = this.page) {
        this.page = page
        design.context?.show(this)
    }

    @Composable
    override fun Content(modifier: Modifier) = Box(modifier.background(Ditto.colors.surface)) {
        Preferences(
            SetupPage.entries.map { it.of(design) },
            page.name,
            { key -> page = SetupPage.valueOf(key) },
            query = query,
            onQuery = { query = it },
        )
        // The settings of a layer take its place.
        if (page == SetupPage.STACK && layer == null && query.isEmpty()) StackBeside(design, Modifier.fillMaxSize())
    }
}

/** The pages of the board's setup, in their order. */
internal enum class SetupPage(val title: String, val icon: () -> ImageVector) {
    STACK("Stack", { RulesIcons.Layers }),
    FINISH("Finish", { RulesIcons.Finish }),
    DEFAULTS("Defaults", { RulesIcons.Defaults }),
    ;

    /** This page for [design]. */
    @Composable
    fun of(design: DesignDocument): SettingsPage = when (this) {
        STACK -> stackPage(design)
        FINISH -> finishPage(design)
        DEFAULTS -> defaultsPage(design)
    }
}
