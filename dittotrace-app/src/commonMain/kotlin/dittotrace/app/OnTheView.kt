package dittotrace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.BesidePanels
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoColors
import com.isycat.compose.ditto.DittoTheme
import com.isycat.compose.ditto.Edge
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.Fact
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.LocalInk
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.PanelPlaces
import com.isycat.compose.ditto.Scheme
import com.isycat.compose.ditto.StatusLine
import com.isycat.compose.ditto.Tone
import com.isycat.compose.ditto.ViewEye
import toolkit.ui.interfaceFonts

/** The colours of a view, which is dark in every theme: copper, wires and print have theirs for a dark ground. */
internal val VIEW: DittoColors = Scheme.Dark.colors

/** What stands on the board, as the flip button and the eye: the standard's grey drowns on bright copper. */
internal val ON_COPPER = Color(0xFFD8D6EA)

/** Shows [content], which has nothing behind it but the view, in colours that can be read there. */
@Composable
private fun OnTheView(modifier: Modifier, content: @Composable () -> Unit) = Box(modifier) {
    DittoTheme(Scheme.Dark, Ditto.touch, interfaceFonts, reduceMotion = Ditto.motion.reduced, words = Ditto.words, content = content)
}

/**
 * The status text at the bottom left, [words] after a dot that says by its [state] whether anything is wrong. Where it would reach under the tools at the middle, it stands over
 * them.
 */
@Composable
internal fun ViewStatus(words: String, modifier: Modifier, state: Tone = Tone.Good) {
    val aboveTools = Modifier.layout { measurable, constraints ->
        val text = measurable.measure(constraints)
        val isLong = text.width > (constraints.maxWidth - TOOLS_WIDE.roundToPx()) / 2
        layout(text.width, text.height + if (isLong) TOOLS_HIGH.roundToPx() else 0) { text.place(0, 0) }
    }
    OnTheView(modifier.then(aboveTools)) { StatusLine(listOf(Fact(words, state = state)), emptyList(), onView = true) }
}

/** The room that the bar with the tools takes at the bottom of a view. */
internal val TOOLS_WIDE = 440.dp
internal val TOOLS_HIGH = 56.dp

@Composable
internal fun ViewLoading(modifier: Modifier) = OnTheView(modifier) { LoadingMark() }

/** Says why a view has nothing to show, and offers an [action] against that where there is one. */
@Composable
internal fun ViewEmpty(words: String, modifier: Modifier, action: String = "", onAction: () -> Unit = {}) =
    OnTheView(modifier) { EmptyState(words, action = action, onAction = onAction) }

/** The eye of a view with its menu of [entries], which is in the theme of all menus. */
@Composable
internal fun EyeOnView(modifier: Modifier, entries: () -> List<MenuEntry>) =
    CompositionLocalProvider(LocalInk provides ON_COPPER) { ViewEye(modifier, entries = entries) }

/** The eye at the bottom right of a view, beside the panels of [places] where they reach down to it. */
@Composable
internal fun EyeBeside(places: PanelPlaces, entries: () -> List<MenuEntry>) =
    BesidePanels(places, Edge.Right, low = true, margins = PaddingValues(end = 8.dp, bottom = 8.dp)) { EyeOnView(Modifier, entries) }
