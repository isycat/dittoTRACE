package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.editormodule.extension.SaveType
import toolkit.files.Preferences

/** What a design can be saved as, and what [about] it is worth knowing. */
internal enum class SaveKind(val title: String, val type: SaveType) {
    FILE(
        "One file (.$DESIGN_ENDING)",
        // The dialog adds the ending to the name by itself.
        SaveType("One file", listOf(DESIGN_ENDING), "One file with everything in it, easy to send and move"),
    ),
    PROJECT(
        AS_DIRECTORY,
        SaveType(
            AS_DIRECTORY,
            emptyList(),
            "A directory with a file for each sheet and board, so changes are easy to follow",
            intoEmpty = true,
        ),
    ),
}

private const val AS_DIRECTORY = "Project directory (for git)"

/** What new designs are saved as at first. It is asked once and kept in [store] on this computer, or nowhere where that is null. */
internal class SaveWish(private val store: Preferences? = null) {
    /** What was answered, or null while nothing was. */
    var answer: SaveKind? by mutableStateOf(store?.read(FILE)?.trim()?.let { kept -> SaveKind.entries.find { it.name == kept } })
        private set

    /** Whether the question was put away for now. It comes again when the program next starts. */
    var isPutAway: Boolean by mutableStateOf(false)

    /** Until there is an answer, a design is one file. */
    val kind: SaveKind get() = answer ?: SaveKind.FILE

    /** What a design can be saved as, the usual one first, which is what a new one starts on. */
    val types: List<SaveType> get() = SaveKind.entries.sortedBy { it != kind }.map { it.type }

    fun choose(kind: SaveKind) {
        answer = kind
        store?.write(FILE, kind.name)
    }

    companion object {
        private const val FILE = "dittotrace-saving"

        /** That of who works on this computer. */
        val OF_COMPUTER: SaveWish by lazy { SaveWish(Preferences.shared()) }
    }
}
