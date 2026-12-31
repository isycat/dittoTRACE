package dittotrace.app

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.ButtonGroup
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.PropertyRow
import dittotrace.files.KicadFormat
import kotlinx.coroutines.launch

/** Where the projects for KiCad go and for which version, then what they are and what they lose. */
@Composable
internal fun ColumnScope.KicadRows(asked: Exporting) {
    val kicad = asked.kicad
    if (kicad.isPacked) FileRow(asked) else DirectoryRow(kicad.place)
    PropertyRow("Version") {
        val versions = listOf(Choice(KicadFormat.KICAD_11, "KiCad 11"), Choice(KicadFormat.KICAD_10, "KiCad 10"))
        ButtonGroup(versions, kicad.format, kicad::choose, Modifier.weight(1f), fill = true)
    }
    val plan = kicad.plan ?: return
    RowsSection("KiCad projects") { Told(plan.projects.map { ListItem(it.about, it.name, about = it.about, tip = it.about) }) }
    if (plan.lost.isEmpty()) return
    RowsSection("Not in KiCad") { Told(plan.lost.map { ListItem(it, it, tip = it) }) }
}

@Composable
private fun DirectoryRow(place: KicadPlace) {
    val scope = rememberCoroutineScope()
    val askForDirectory = directoryAsked()
    LaunchedEffect(place.path) { place.check() }
    PropertyRow("Directory", tip = place.path) {
        Field(place.path, place::moveTo, "Directory", Modifier.weight(1f), error = place.problem)
        IconButton(DittoIcons.FolderOpen, KicadPlace.CHOOSE, {
            scope.launch { askForDirectory(KicadPlace.CHOOSE)?.let(place::choose) }
        })
    }
}

/** A list that is only read. */
@Composable
private fun Told(items: List<ListItem<String>>) = ItemList(items, null, {}, oneColumn = true)
