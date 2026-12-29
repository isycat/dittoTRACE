package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.Answer
import com.isycat.compose.ditto.PanelSpec
import dittotrace.geometry.Box

/** Something that is done to a board once, in a panel of its own. Until it is applied the design stays as it was. */
internal interface BoardJob {
    /** The board that is shown in the place of the design's, as it would come out, or null while there is none. */
    val shown: OpenBoard?

    /** What the status text says of it. */
    val status: List<String>

    /** What is outlined on the board while it is open. */
    val outlines: List<Box> get() = emptyList()

    /** Whether it is about the whole design, so that its panel stands over the schematic too. */
    val isOfDesign: Boolean get() = false

    /** What it asks over the view now, in the place of its panel, or null while it asks nothing. */
    val asks: Question? get() = null

    /** Whether the board can't be worked on now. While something is only asked, it can, and to go on with other work answers it. */
    val isInTheWay: Boolean get() = asks == null

    /** What stands under its panel, or beside what it asks. */
    fun panels(): List<PanelSpec> = emptyList()

    /** Its panel, on top of the others at the right. */
    @Composable
    fun Panel()

    /** Works on it as long as it is open. */
    suspend fun work()

    /** Lets go of it, which leaves no trace of what the design does not have yet. */
    fun cancel()
}

/** What a job asks: a [text] with what there is to know [about] it, of which the last of [answers] is the likely one. */
internal class Question(val text: String, val about: String, val icon: ImageVector?, val answers: List<Answer>) {
    /** Gives the answer of Enter or of Escape. */
    fun answer(isLikely: Boolean) = (if (isLikely) answers.last() else answers.first()).onClick()
}
