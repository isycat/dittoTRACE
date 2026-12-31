package dittotrace.app

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.ReadValue
import com.isycat.compose.ditto.Section
import dittotrace.board.ItemKey
import dittotrace.board.rules.ConstraintKind
import dittotrace.board.rules.Explanation
import dittotrace.board.rules.Judge
import dittotrace.board.rules.Reason
import dittotrace.board.rules.explain
import dittotrace.board.view.FootprintItem
import dittotrace.board.view.PlacedItem
import dittotrace.geometry.nearestPoints
import dittotrace.model.Layer
import kotlin.math.sqrt

/** What of the thing with this [handle] can be copper: the pads of a part, and else all of it. */
internal fun OpenBoard.copperOf(handle: Int): List<PlacedItem> {
    val item = view[ItemKey(handle)] ?: return emptyList()
    return if (item is FootprintItem) item.pads else listOf(item)
}

/** Two things on a layer, how far apart their copper is, and why it has to be so. */
internal class Gap(val now: Int, val why: Explanation) {
    /** One that has a say in it: what it is called, and what it asks for. [counts] is whether that is what holds. */
    class Voice(val name: String, val isGroup: Boolean, val least: Int, val counts: Boolean)

    val needed: Int? get() = why.verdict.run { if (hasLeast) least else null }

    val voices: List<Voice>
        get() {
            val verdict = why.verdict
            val asked = why.reasons.filter { it.part != Reason.Part.DOES_NOT_HOLD }.mapNotNull { reason ->
                val least = reason.limits.least ?: return@mapNotNull null
                val name = reason.rule.title
                Voice(spoken(name), name.startsWith(NET_CLASS), least, reason.part == Reason.Part.COUNTS)
            }
            val own = Voice(spoken(verdict.source), isGroup = false, needed ?: 0, counts = true)
            return (if (verdict.source.isEmpty()) asked else listOf(own) + asked).sortedByDescending { it.counts }.distinctBy { it.name }
        }

    companion object {
        private const val NET_CLASS = "netclass"

        /** The gap between the things with the handles [first] and [second], on the layer where they are nearest. Null where they share none. */
        fun between(open: OpenBoard, first: Int, second: Int): Gap? {
            val judge = Judge(open.rules)
            return open.copperOf(first).flatMap { a -> open.copperOf(second).mapNotNull { b -> nearest(a, b) } }
                .minByOrNull { it.now }
                ?.let { Gap(it.now, judge.explain(ConstraintKind.CLEARANCE, it.a, it.b, it.layer)) }
        }

        private class Near(val now: Int, val a: PlacedItem, val b: PlacedItem, val layer: Layer)

        private fun nearest(a: PlacedItem, b: PlacedItem): Near? = a.layers.filter { it.isCopper && it in b.layers }.mapNotNull { layer ->
            val pair = a.shape(layer)?.let { one -> b.shape(layer)?.let(one::nearestPoints) } ?: return@mapNotNull null
            Near(sqrt(pair.squaredDistance.toDouble()).toInt(), a, b, layer)
        }.minByOrNull { it.now }

        /** What the kernel calls the source of a limit, as the screens call it. */
        private fun spoken(name: String): String = when {
            name.startsWith(NET_CLASS) -> "Net group ${name.substringAfter('\'').substringBefore('\'')}"
            name.startsWith("rule") -> "Rule ${name.substringAfter('\'').substringBefore('\'')}"
            name.startsWith("board") -> "Smallest sizes"
            else -> name.replaceFirstChar { it.uppercase() }
        }
    }
}

/** Why the two things that were pressed on [open] have to be so far apart. */
@Composable
internal fun GapPanel(open: OpenBoard, document: DesignDocument) {
    val chosen = document.tools.choice.items.toList()
    val first = chosen.getOrNull(0)
    val second = chosen.getOrNull(1)
    val gap = remember(open, first, second) { if (first == null || second == null) null else Gap.between(open, first, second) }
    PropertyRows {
        PropertyRow("First") { Value(first?.let { open.inWords(document, it) } ?: "Press a thing on the board") }
        PropertyRow("Second") { Value(second?.let { open.inWords(document, it) } ?: "–") }
        PropertyRow("Needs") { Value(gap?.needed?.let(::shortMillimetres) ?: "–") }
        PropertyRow("Gap now") { Value(gap?.now?.toDouble()?.let(::millimetres) ?: if (second == null) "–" else "On no layer together") }
    }
    if (gap == null) return
    Section("Decided by") {
        val (deciding, others) = gap.voices.partition { it.counts }
        // An item of a list has no place for a small button, so that stands beside it.
        for (voice in deciding) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Voices(listOf(voice), Modifier.weight(1f))
                OpenRule(voice, document)
            }
        }
        if (others.isNotEmpty()) Voices(others)
    }
}

@Composable
private fun Voices(voices: List<Gap.Voice>, modifier: Modifier = Modifier) = ItemList(
    voices.mapIndexed { i, voice ->
        ListItem(
            i,
            voice.name,
            icon = if (voice.isGroup) PartIcons.NetGroup else TraceIcons.Rules,
            about = "Clearance ${shortMillimetres(voice.least)}" + if (voice.counts) "" else ", less strict",
        )
    },
    0.takeIf { voices.first().counts },
    {},
    modifier,
)

@Composable
private fun RowScope.Value(text: String) = ReadValue(text, Modifier.weight(1f))

@Composable
private fun OpenRule(voice: Gap.Voice, document: DesignDocument) = IconButton(
    DittoIcons.OpenInNew,
    "Open the rule",
    { document.showRules(if (voice.isGroup) RulesPage.NET_GROUPS else RulesPage.COPPER) },
    size = IconSize.Small,
    bare = true,
)

private fun OpenBoard.inWords(document: DesignDocument, handle: Int): String {
    val net = view[ItemKey(handle)]?.net ?: 0
    return listOfNotNull(nameOf(document, setOf(handle)), view.board.nets.name(net).removePrefix("/").takeIf { net > 0 }).joinToString(", ")
}
