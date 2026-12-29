package dittotrace.app

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.DittoIcons
import com.isycat.editormodule.extension.DocumentContext
import com.isycat.editormodule.extension.EditorDocument
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.FileDocumentType
import com.isycat.editormodule.host.systemHost
import dittotrace.project.Project
import dittotrace.project.withSchematic
import toolkit.files.FilePath

/** dittoTRACE as a module of any program on the shared host: its own, and dittoCAD. */
class TraceModule : EditorExtension {
    override val id = "dittotrace"
    override val name = "dittoTRACE"
    override val apiVersion = EditorModuleApi.VERSION

    override fun install(host: EditorExtensionHost) {
        host.files(DesignType)
        host.preferences(wishesPage(Wishes.OF_COMPUTER))
        host.preferences(layerColoursPage(LayerTints.OF_COMPUTER))
        // The keys are those of every design, so an empty one tells them.
        host.keys(DesignType.untitled().keyActions + BRING_IN)
    }
}

/** Designs of circuits and their boards. */
object DesignType : FileDocumentType {
    override val id = "dittotrace.design"
    override val name = "designs"
    override val icon: ImageVector get() = DittoIcons.Description
    override val extensions = listOf(DESIGN_ENDING)
    override val imports = listOf(KICAD_ENDING)

    /** A KiCad project is brought in as a new design, and its own files stay as they are. */
    override suspend fun open(context: DocumentContext, file: FilePath): EditorDocument = if (file.extension == KICAD_ENDING) {
        val read = readKicad(context.files, file)
        DesignDocument(file.sibling("${file.nameWithoutExtension}.$DESIGN_ENDING"), read.project, untitled = true, context).also {
            it.leftBehind = LeftBehind.by(read, context.files)
        }
    } else {
        DesignDocument(file, readDesign(context.files, file), untitled = false, context)
    }

    override fun new(context: DocumentContext): EditorDocument = untitled(context)

    internal fun untitled(context: DocumentContext? = null): DesignDocument = DesignDocument(
        placeOfNew(UNTITLED),
        Project.empty(UNTITLED).withSchematic(emptySchematic()),
        untitled = true,
        context,
    )

    override suspend fun recover(context: DocumentContext, copy: FilePath, file: FilePath?): EditorDocument =
        DesignDocument(file ?: copy.sibling("$UNTITLED.$DESIGN_ENDING"), readDesign(context.files, copy), untitled = true, context)

    private const val UNTITLED = "Untitled"
}

/** Where a design called [title] would go that was never saved: among the documents of the person. */
internal fun placeOfNew(title: String): FilePath = systemHost.documentsDirectory().resolve("$title.$DESIGN_ENDING")
