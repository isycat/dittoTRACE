package dittotrace.app

import com.isycat.editormodule.extension.DocumentContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import toolkit.files.FilePath

/** The designs that are open, so that none is open twice, by the name of its directory and by that of the file in it. */
internal class OpenDesigns {
    // Designs are read beside the window and closed in it.
    private val all = MutableStateFlow<List<DesignDocument>>(emptyList())

    fun find(place: FilePath): DesignDocument? = all.value.find { !it.untitled && it.file == place }

    fun add(design: DesignDocument) = all.update { it + design }

    fun remove(design: DesignDocument) = all.update { it - design }

    companion object {
        fun of(context: DocumentContext): OpenDesigns = context.shared(OpenDesigns::class) { OpenDesigns() }
    }
}
