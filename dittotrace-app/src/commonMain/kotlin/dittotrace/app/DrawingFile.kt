package dittotrace.app

import com.isycat.editormodule.host.HostDocuments
import dittotrace.drawing.files.DrawingUse
import dittotrace.drawing.files.ReadDrawing
import dittotrace.drawing.files.readDxf
import dittotrace.drawing.files.readSvg
import toolkit.files.FilePath

/** A drawing of another program: what its file is called, and how what stands in that is read. */
internal class DrawingFile(val file: String, private val read: suspend () -> ByteArray) {
    private val path = FilePath.of("/").resolve(file)
    val name: String get() = path.nameWithoutExtension

    /** Whether it is of the kind that lines are cut or milled by, and not one of pictures. */
    val isOfLines: Boolean get() = path.extension.equals("dxf", ignoreCase = true)

    suspend fun text(): String = read().decodeToString()

    /** The shapes that [text] says, taken over as [use] says. What makes no sense throws an [IllegalArgumentException]. */
    fun shapes(text: String, use: DrawingUse): ReadDrawing = if (isOfLines) readDxf(text, use) else readSvg(text, use)

    companion object {
        const val TITLE = "Import a drawing"
        const val KINDS = "DXF and SVG drawings"
        val PATTERNS = listOf("*.dxf", "*.svg")
    }
}

/** Asks which drawing is brought in, and gives that to [take]. */
internal expect fun HostDocuments.askDrawing(take: (DrawingFile) -> Unit)

/** Brings a drawing into the board or the sheet that is in front. */
internal fun HostDocuments.bringInDrawing() {
    val design = front as? DesignDocument ?: return
    askDrawing { file ->
        design.tools.putAway()
        design.tools.jobs.now = DrawingJob(design, file)
    }
}

/** Why no drawing can be brought in now, or null where one can. */
internal fun HostDocuments.drawingRefusal(): String? {
    val design = front as? DesignDocument ?: return "Open a design first"
    return when {
        design.side == DesignDocument.Side.SCHEMATIC -> null
        design.board == null -> "Add a board first"
        design.board?.isLocked == true -> IS_LOCKED
        design.openBoard == null -> "The board is still being read"
        else -> null
    }
}
