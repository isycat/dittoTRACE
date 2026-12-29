package dittotrace.app

import androidx.compose.runtime.Composable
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

    /** Whether it asks over the view now, in the place of its panel. */
    val isPrompt: Boolean get() = false

    /** What stands under its panel. */
    fun panels(): List<PanelSpec> = emptyList()

    /** Its panel, on top of the others at the right, or what it asks. */
    @Composable
    fun Panel()

    /** Works on it as long as it is open. */
    suspend fun work()

    /** Lets go of it, which leaves no trace. */
    fun cancel()
}
