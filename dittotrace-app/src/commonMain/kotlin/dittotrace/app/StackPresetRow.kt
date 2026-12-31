package dittotrace.app

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Dialog
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.Text
import dittotrace.board.Board
import dittotrace.board.Track
import dittotrace.board.Via
import dittotrace.board.Zone
import dittotrace.board.editing.ChangeStack
import dittotrace.board.editing.StackPresets
import dittotrace.board.editing.StackSettings
import dittotrace.board.editing.lossWith
import dittotrace.files.Json
import dittotrace.files.Presets
import dittotrace.model.Layer
import dittotrace.model.Outcome
import toolkit.ui.OverWindow

/** The preset that the stack of a [board] is of, and what is done with it. Presets of one's own are kept with the design. */
internal class StackChoice(private val design: DesignDocument, private val edits: RulesEdits, private val board: Board) {
    val presets: Presets<StackSettings> = edits.settings.text(OWN)?.let(StackPresets::read) ?: StackPresets.none()
    private val now = StackSettings.of(board)

    /** The name of the preset that was chosen last, or of the one that the stack is like. */
    val name: String? = presets.all.find { it.settings == now }?.name ?: edits.settings.text(CHOSEN)?.takeIf { presets[it] != null }
    val isChanged: Boolean = name != null && presets[name]?.settings != now

    /** The preset that waits for an answer, as layers go with it that something is on. */
    var asked: String? by mutableStateOf(null)
    var isNaming: Boolean by mutableStateOf(false)

    fun choose(name: String) {
        val settings = presets[name]?.settings ?: return
        if (board.lossWith(settings).isEmpty) apply(name, settings) else asked = name
    }

    fun remove() {
        val name = asked ?: return
        asked = null
        presets[name]?.let { apply(name, it.settings) }
    }

    fun addLayers() {
        if (now.copper.size in 2..<Layer.MAX_COPPER) apply(null, now.withTwoMore())
    }

    /** One step: the stack, and the name of the preset it is of. */
    private fun apply(name: String?, settings: StackSettings) {
        val changed = ChangeStack(settings, removesItems = true).applyTo(board) as? Outcome.Done ?: return
        val named = name?.let { edits.settings.with(CHOSEN, Json.Text(it)) } ?: edits.settings
        edits.change(if (name == null) "Add layers" else "Choose $name", changed.design, named)
    }

    fun copy() {
        val name = presets.nameForCopy(name ?: "Stack")
        keep("Save $name", presets.withNew(name, now), name)
    }

    fun rename(to: String) = name?.let { keep("Rename $it", presets.withRenamed(it, to), to.trim()) }

    fun delete() = name?.let { keep("Remove $it", presets.without(it), null) }

    private fun keep(step: String, changed: Presets<StackSettings>, chosen: String?) {
        val kept = edits.settings.with(OWN, Json.Text(changed.write()))
        edits.change(step, if (chosen == null) kept.without(CHOSEN) else kept.with(CHOSEN, Json.Text(chosen)))
    }

    /** What the question before layers go is called, and what it says. */
    fun question(name: String): Pair<String, String> {
        val loss = board.lossWith(checkNotNull(presets[name]).settings)
        val layers = loss.layers.map(::nameOf)
        val title = if (layers.size > 2) "Remove ${layers.size} inner layers?" else "Remove ${layers.joinToString(" and ")}?"
        val lost = (loss.whole + loss.partly).map { board.items[it] }
        val zones = lost.filterIsInstance<Zone>()
        val has = if (presets[name]?.settings?.copper?.size == 2) "no inner layers" else "fewer inner layers"
        val what = if (zones.size == lost.size && zones.size <= 2) {
            zones.joinToString(" and ") { zone ->
                val on = loss.layers.filter { it in zone.layers }.joinToString(" and ", transform = ::nameOf)
                "the ${board.nets.name(zone.net).removePrefix("/")} area on $on"
            }.replaceFirstChar(Char::uppercase) + if (zones.size == 1) " is deleted with it." else " are deleted with them."
        } else {
            val tracks = lost.count { it is Track }
            val vias = lost.count { it is Via }
            val parts = listOf(
                tracks to "track",
                vias to "via",
                zones.size to "copper area",
                lost.size - tracks - vias - zones.size to "other thing",
            )
            val counted = parts.filter { it.first > 0 }.map { (count, word) -> if (count == 1) "1 $word" else "$count ${word}s" }
            counted.inOneLine() + if (lost.size == 1) " on them is deleted." else " on them are deleted."
        }
        return title to "$name has $has. $what"
    }

    private companion object {
        const val OWN = "dittotrace.stack_presets"
        const val CHOSEN = "dittotrace.stack_preset"
    }
}

private fun List<String>.inOneLine() = if (size < 2) joinToString() else dropLast(1).joinToString() + " and " + last()

@Composable
internal fun StackPresetRow(choice: StackChoice) {
    val name = choice.name
    val isShipped = name == null || choice.presets.isShipped(name)
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Preset", Modifier.padding(end = 13.dp), color = Ditto.colors.onSurfaceVariant)
        SelectField(
            options(choice),
            if (choice.isChanged) CHANGED else name,
            { if (it != CHANGED) choice.choose(it) },
            "Preset",
            Modifier.width(280.dp),
            placeholder = "None",
        )
        Spacer(Modifier.width(4.dp))
        IconButton(DittoIcons.ContentCopy, "Save this stack as a preset of your own", choice::copy)
        IconButton(DittoIcons.Edit, "Rename", {
            choice.isNaming = true
        }, enabled = !isShipped, why = "it is shipped and keeps its name")
        IconButton(DittoIcons.Delete, "Remove", { choice.delete() }, enabled = !isShipped, why = "it is shipped and stays")
    }
    choice.asked?.let { asked ->
        val (title, about) = remember(asked) { choice.question(asked) }
        OverWindow { Dialog(title, "Remove", choice::remove, { choice.asked = null }, about = about, deletes = true) }
    }
    if (choice.isNaming) PresetNaming(choice.presets, name.orEmpty(), choice::rename) { choice.isNaming = false }
}

private fun options(choice: StackChoice): List<Option<String>> {
    val changed = Option(CHANGED, "Changed from ${choice.name}").takeIf { choice.isChanged }
    var maker = ""
    return listOfNotNull(changed) + choice.presets.all.map {
        val group = if (choice.presets.isShipped(it.name)) it.name.substringBefore(',') else "own"
        Option(it.name, it.name, line = maker.isNotEmpty() && group != maker).also { maker = group }
    }
}

/** Asks for another [name] for one of [presets]. */
@Composable
internal fun PresetNaming(presets: Presets<*>, name: String, onRename: (String) -> Unit, onClose: () -> Unit) {
    var draft by remember { mutableStateOf(name) }
    val problem = presets.nameProblem(draft, name)

    fun rename() {
        if (problem != null) return
        onRename(draft)
        onClose()
    }
    OverWindow {
        Dialog(
            "Rename the preset",
            "Rename",
            { rename() },
            onClose,
            enabled = problem == null,
            why = if (problem ==
                Presets.NameProblem.TAKEN
            ) {
                "There is one with this name"
            } else {
                "The preset needs a name"
            },
        ) {
            NewName(draft, "There is one with this name".takeIf { problem == Presets.NameProblem.TAKEN }, { rename() }) { draft = it }
        }
    }
}

/** Stands for settings that were changed since their preset was chosen. */
internal const val CHANGED = "\u0000"
