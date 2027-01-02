package dittotrace.app

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.Tooltip
import dittotrace.board.Track
import dittotrace.board.length

/** What the net of a track under way may come to, as [words], and how far the track will [miss] that where it does. */
internal class EqualSpan(val words: String, val miss: String?)

/** What the rule of its group allows for the net of [sketch], or null where that asks for nothing or there is nothing to measure against. */
internal fun EqualGroups.spanFor(sketch: RouteSketch, open: OpenBoard): EqualSpan? {
    val equal = ofNet(sketch.net) ?: return null
    val span = equal.spanFor(sketch.net) ?: return null
    val words = equal.words
    // How long a signal will take on the rest of the way isn't known.
    if (equal.rule.isInTime) return EqualSpan(words.span(span), null)
    val board = open.view.board
    val gone = sketch.away.mapNotNull { id -> board.handles[id]?.let { board.items[it] } as? Track }.filter { it.net == sketch.net }
    val there = equal.nets.first { it.net == sketch.net }.there - gone.sumOf { it.length }
    val will = there + sketch.length / sketch.count + (sketch.left ?: 0.0)
    val miss = when {
        words.tells(span.start - will) -> "${words(span.start - will)} short"
        words.tells(will - span.endInclusive) -> "${words(will - span.endInclusive)} long"
        else -> null
    }
    return EqualSpan(words.span(span), miss)
}

@Composable
internal fun EqualSpanRow(span: EqualSpan) = PropertyRow("Equal at") {
    MeasuredText(span.words)
    Spacer(Modifier.weight(1f))
    span.miss?.let { miss ->
        Tooltip(miss) { Icon(DittoIcons.Warning, miss, modifier = Modifier.padding(end = 4.dp), size = 16.dp, tint = Ditto.colors.warning) }
    }
}
