package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.ScrollColumn
import com.isycat.compose.ditto.SearchField
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import dittotrace.board.Footprint

/** Finds a part by its name or what it is, and says how it is added. */
@Composable
internal fun AddPartPanel(document: DesignDocument) {
    val tools = document.sheetTools
    val adder = tools.adder
    document.shelf.Kept()
    LaunchedEffect(document.shelf.libraries) { adder.libraries = document.shelf.all }
    OneOffPanel(
        SheetKind.PART.title,
        onMain = adder::start,
        onCancel = tools::putAway,
        main = "Add part",
        icon = SheetIcons.Part,
        enabled = adder.symbol != null,
        why = "Choose a part first",
    ) {
        val libraries = adder.libraries
        val focus = LocalFocusManager.current
        SearchField(
            adder.search,
            { adder.search = it },
            "Search parts",
            onEnter = {
                adder.startFound()
                if (adder.hangs) focus.clearFocus()
            },
            onKey = { it.stepIn(adder::step) },
            focused = true,
        )
        if (libraries == null) {
            LoadingMark(Modifier.align(Alignment.CenterHorizontally))
            return@OneOffPanel
        }
        Results(adder)
        val symbol = adder.symbol?.let(libraries.symbols::get) ?: return@OneOffPanel
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            SymbolPreview(symbol, Modifier.weight(1f))
            FootprintPreview(adder.footprint?.let(libraries.footprints::get), Modifier.weight(1f))
        }
        PropertyRows {
            PropertyRow("Footprint") {
                val fitting = remember(libraries, symbol) { libraries.footprintsFor(symbol.id) }
                SelectField(
                    fitting.map {
                        Option(it, it.name)
                    },
                    adder.footprint,
                    { adder.footprint = it },
                    "Footprint",
                    Modifier.weight(1f),
                )
            }
            PropertyRow("Name") {
                Field(adder.shownName, { adder.name = it.trim().takeIf(String::isNotEmpty) }, "Name", Modifier.weight(1f))
            }
            SwitchRow("Add another after", adder.addsAnother, { adder.addsAnother = it })
        }
    }
}

@Composable
private fun Results(adder: PartAdder) {
    val found = adder.found
    if (found.isEmpty()) {
        EmptyState("Nothing found", Modifier.fillMaxWidth().padding(vertical = 12.dp))
    } else {
        ScrollColumn(Modifier.fillMaxWidth().heightIn(max = RESULTS)) {
            ItemList(
                found.map { ListItem(it.id, it.id.name, icon = SheetIcons.Part, about = it.inWords()) },
                adder.symbol,
                { id -> id?.let(adder::choose) },
            )
        }
    }
}

/** Has the arrows [step] through the results under a search while it has the keyboard. */
internal fun KeyEvent.stepIn(step: (Int) -> Unit): Boolean {
    val by = when (key) {
        Key.DirectionDown -> 1
        Key.DirectionUp -> -1
        else -> return false
    }
    if (type == KeyEventType.KeyDown) step(by)
    return true
}

/** Four results are seen at once. */
private val RESULTS = 184.dp
