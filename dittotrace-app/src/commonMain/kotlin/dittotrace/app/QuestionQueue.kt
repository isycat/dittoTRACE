package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import toolkit.ui.TextFocus

/**
 * Has the questions over the view of [document] asked one at a time, in the order in which they came up. Each has the keyboard at once, so
 * none comes up while a field is typed in or a dialog is open: their Enter is not meant for it.
 */
internal class QuestionQueue(private val document: DesignDocument) {
    /** What waits to be asked, first what came up first. */
    private var order: List<Any> by mutableStateOf(emptyList())

    /** What is asked now, or null while nothing is. */
    var now: Any? by mutableStateOf(null)
        private set

    /** Whether something is asked, or will be as soon as that can be. */
    val isAsking: Boolean get() = now != null || waiting.any(::isFit)

    /** All that is open on the side in the view. */
    private val waiting: List<Any>
        get() = when (document.side) {
            DesignDocument.Side.SCHEMATIC -> listOfNotNull(document.sheetJoins.asked)
            DesignDocument.Side.BOARD -> listOfNotNull(
                Sketch.takeIf { document.tools.sketcher.open.holding.against != null },
                document.boardJoins.asked,
                Footprints.takeIf { document.footprintQuestion.asked != null },
            )
            DesignDocument.Side.SOLID -> emptyList()
        } + document.leftovers.waiting

    /** Whether [question] can be asked while the person does what they do now. */
    private fun isFit(question: Any): Boolean = when (question) {
        Footprints -> document.tools.job == null
        is LeftoverQuestions.Waiting -> document.side != DesignDocument.Side.SOLID && document.leftovers.canAsk
        else -> true
    }

    /** Looks what is to be asked. A question stays until it is answered, but one whose row was pressed comes before others of its kind. */
    fun look() {
        val waiting = waiting
        order = order.filter { it in waiting } + waiting.filter { it !in order }
        val pressed = waiting.find { it is LeftoverQuestions.Pressed }
        val asked = now?.takeIf { it in waiting && isFit(it) }?.takeIf { pressed == null || it !is LeftoverQuestions.Waiting }
        val isElsewhere = TextFocus.typing || document.hasDialog
        now = asked ?: (listOfNotNull(pressed) + order).firstOrNull(::isFit)?.takeUnless { isElsewhere }
    }

    /** Keeps [now] as the design is. */
    @Composable
    fun KeptUp() {
        val waiting = waiting
        LaunchedEffect(waiting, waiting.filter(::isFit)) {
            look()
            // Nothing tells when a field is left.
            while (now == null && waiting.any(::isFit)) {
                delay(PAUSE)
                look()
            }
        }
    }

    /** Stands for the constraint that can't hold in the sketch that is open. */
    object Sketch

    /** Stands for the parts without footprints, which are asked about in an order of their own. */
    object Footprints

    private companion object {
        const val PAUSE = 100L
    }
}
