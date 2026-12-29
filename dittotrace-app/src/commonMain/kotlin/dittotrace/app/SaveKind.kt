package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import toolkit.files.Preferences

/** What a design can be saved as, and what [about] it is worth knowing. */
internal enum class SaveKind(val title: String, val about: String) {
    FILE("One file (.$DESIGN_ENDING)", "One file with everything in it, easy to send and move"),
    PROJECT("Project directory (for git)", "A directory with a file for each sheet and board, so changes are easy to follow"),
}

/** What new designs are saved as at first. It is asked once and kept in [store] on this computer, or nowhere where that is null. */
internal class SaveWish(private val store: Preferences? = null) {
    /** What was answered, or null while nothing was. */
    var answer: SaveKind? by mutableStateOf(store?.read(FILE)?.trim()?.let { kept -> SaveKind.entries.find { it.name == kept } })
        private set

    /** Whether the question was put away for now. It comes again when the program next starts. */
    var isPutAway: Boolean by mutableStateOf(false)

    /** Until there is an answer, a design is one file. */
    val kind: SaveKind get() = answer ?: SaveKind.FILE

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
