package dittotrace.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Dialog
import com.isycat.compose.ditto.DialogRow
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.PathField
import com.isycat.compose.ditto.ScrollColumn
import com.isycat.compose.ditto.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import toolkit.ui.OverWindow

/** The question for the directory of a new project, with the files it will hold. */
@Composable
internal fun SaveAsProject(asked: NewDirectory) {
    val scope = rememberCoroutineScope()
    val askForDirectory = directoryAsked()
    val design = asked.design
    val focus = remember { FocusRequester() }
    LaunchedEffect(asked.path) {
        delay(TYPING)
        asked.check()
    }
    OverWindow {
        Dialog(
            "Save as project",
            "Save as project",
            { scope.launch { asked.save() } },
            { design.newDirectory = null },
            width = WIDTH,
            enabled = asked.directory != null && asked.problem == null,
            why = asked.problem ?: "Choose where it goes first",
            busy = asked.isSaving,
        ) {
            LaunchedEffect(Unit) { focus.requestFocus() }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                Files("File", Modifier.width(FILE_WIDTH), listOf(NewDirectory.Content("${design.title}.$DESIGN_ENDING", "", depth = 0)))
                Icon(DittoIcons.ArrowForward, null, Modifier.padding(top = 38.dp), tint = Ditto.colors.onSurfaceVariant)
                val directory = NewDirectory.Content(asked.directory?.name.orEmpty(), "", isDirectory = true, depth = 0)
                Files("Project", Modifier.weight(1f), listOf(directory) + asked.contents)
            }
            DialogRow("Where") {
                PathField(
                    asked.path,
                    asked::moveTo,
                    { scope.launch { askForDirectory("Choose where the project goes")?.let(asked::moveInto) } },
                    "Where",
                    Modifier.weight(1f).focusRequester(focus).enterKey { scope.launch { asked.save() } },
                    missing = asked.problem,
                )
            }
        }
    }
}

/** Runs [onEnter] by Enter, though the field keeps that key to itself. What starts in a coroutine finds what was typed taken over. */
private fun Modifier.enterKey(onEnter: () -> Unit): Modifier = onPreviewKeyEvent { event ->
    if (event.type == KeyEventType.KeyDown && (event.key == Key.Enter || event.key == Key.NumPadEnter)) onEnter()
    false
}

@Composable
private fun Files(name: String, modifier: Modifier, files: List<NewDirectory.Content>) = Column(modifier, Arrangement.spacedBy(8.dp)) {
    Text(name, style = Ditto.type.title, color = Ditto.colors.onSurface)
    ScrollColumn(Modifier.fillMaxWidth().background(Ditto.colors.surfaceLowest, RoundedCornerShape(12.dp)).heightIn(max = LONGEST)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) { files.forEach { File(it) } }
    }
}

@Composable
private fun File(file: NewDirectory.Content) =
    Row(Modifier.fillMaxWidth().height(32.dp).padding(start = STEP * file.depth), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        val quiet = Ditto.colors.onSurfaceVariant
        Icon(if (file.isDirectory) DittoIcons.Folder else DittoIcons.Draft, null, size = Ditto.sizes.smallIcon, tint = quiet)
        Text(file.name, Modifier.weight(1f))
        Text(file.about, style = Ditto.type.caption, color = quiet)
    }

private val WIDTH = 620.dp
private val FILE_WIDTH = 220.dp

/** Longer lists scroll, so that the place below them stays in sight. */
private val LONGEST = 372.dp
private val STEP = 18.dp

/** How long typing rests before the place is looked at. */
private const val TYPING = 200L
