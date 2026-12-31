package dittotrace.app

import com.isycat.compose.ditto.Diagram
import com.isycat.editormodule.extension.DocumentContext
import dittotrace.project.ProjectDirectory
import dittotrace.project.openProject
import toolkit.files.FilePath

/** A finished design to look around in and to start from. */
internal enum class Sample(
    val title: String,
    val about: String,
    private val files: () -> Map<String, String>,
    draw: Diagram.Pen.() -> Unit,
) {
    BLINKING_LIGHT(
        "Blinking light",
        "A timer that turns a light on and off once a second",
        { SampleFiles.BLINKING_LIGHT },
        {
            line("M15 36H31")
            line("M67 36H83")
            accent("M31 17V55L62 36Z")
            accent("M62 17V55")
        },
    ),
    SMALL_CONTROLLER(
        "Small controller",
        "A microcontroller with a light, its pins on a header, and one to program it",
        { SampleFiles.SMALL_CONTROLLER },
        {
            accent("M34 12H62Q67 12 67 17V55Q67 60 62 60H34Q29 60 29 55V17Q29 12 34 12Z")
            line("M17 24H29M17 36H29M17 48H29M67 24H79M67 36H79M67 48H79")
        },
    ),
    ;

    /** Made as it is first shown, since it can't be before a window opens. */
    val drawing: Diagram by lazy { Diagram(draw) }

    /** The design, not saved anywhere. */
    fun open(context: DocumentContext?): DesignDocument {
        val directory = Files(files().mapValues { it.value.encodeToByteArray() })
        return DesignDocument(FilePath.of("/").resolve("$title.$DESIGN_ENDING"), openProject(directory).project, untitled = true, context)
    }

    private class Files(private val contents: Map<String, ByteArray>) : ProjectDirectory {
        override fun read(path: String): ByteArray? = contents[path]

        override fun list(path: String): List<String> {
            val at = path.trimEnd('/').let { if (it.isEmpty()) "" else "$it/" }
            val inside = contents.keys.filter { it.startsWith(at) }.map { it.removePrefix(at) }
            return inside.map { if ('/' in it) it.substringBefore('/') + "/" else it }.distinct()
        }
    }
}
