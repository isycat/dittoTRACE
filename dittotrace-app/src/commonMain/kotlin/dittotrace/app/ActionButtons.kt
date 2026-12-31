package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.BarFill
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Tool

/** The buttons for what is chosen, which stand in the bar beside its tools where the person wants them there. */
internal object ActionButtons {
    var fill: BarFill by mutableStateOf(BarFill.Slick)

    /** The [tools] with buttons for what is chosen, of which there [isAny]. */
    fun beside(tools: List<List<Tool>>, isAny: Boolean, onDelete: () -> Unit, parts: PartButtons? = null): List<List<Tool>> =
        if (fill == BarFill.Slick) tools else tools + listOf(parts?.tools.orEmpty() + delete(isAny, onDelete))

    val example: List<Tool> get() = PartButtons(true, {}, {}).tools + delete(true) {}

    private fun delete(isAny: Boolean, onDelete: () -> Unit) = button("Delete", DittoIcons.Delete, isAny, onDelete)
}

/** The buttons that hide parts in 3D. */
internal class PartButtons(isAny: Boolean, onHide: () -> Unit, onIsolate: () -> Unit) {
    val tools = listOf(
        button("Hide", DittoIcons.VisibilityOff, isAny, onHide),
        button("Isolate", DittoIcons.FilterNone, isAny, onIsolate),
    )
}

private fun button(name: String, icon: ImageVector, isAny: Boolean, onPress: () -> Unit) =
    Tool(name, icon, enabled = isAny, why = if (isAny) "" else "Choose something first", onPick = onPress)
