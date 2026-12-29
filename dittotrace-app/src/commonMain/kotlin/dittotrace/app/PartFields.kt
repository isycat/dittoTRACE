package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.ReadValue
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.Text
import dittotrace.model.LibraryId
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.project.withSchematic
import dittotrace.schematic.LibrarySymbol
import dittotrace.schematic.editing.UpdateSymbols

/** The choice of one of the footprints on the [shelf], of which [footprint] is chosen, or of none. */
@Composable
internal fun FootprintField(
    footprint: String?,
    change: (String) -> Unit,
    shelf: PartShelf,
    modifier: Modifier,
    enabled: Boolean = true,
    placeholder: String = "",
) {
    val libraries = shelf.libraries
    val known = remember(libraries, footprint) { choices(shelf.all.footprints.keys, footprint.orEmpty()) + Option("", "None", line = true) }
    SelectField(known, footprint, change, "Footprint", modifier, enabled = enabled, placeholder = placeholder)
}

/** The choice of the symbol that [part] is drawn as, among those that have all of its units. */
@Composable
internal fun SymbolField(part: ChosenPart, document: DesignDocument, modifier: Modifier) {
    val libraries = document.shelf.libraries
    val units = part.drawn?.unitCount ?: 1
    val known = remember(libraries, part.symbol, units) {
        choices(document.shelf.all.symbols.filterValues { !it.isPower && it.unitCount >= units }.keys, "${part.symbol}")
    }
    SelectField(known, "${part.symbol}", { chosen ->
        document.shelf.all.symbols.entries.find { "${it.key}" == chosen }?.let { document.drawPart(part, it.value, "Change symbol") }
    }, "Symbol", modifier, enabled = !part.isLocked)
}

/** An option for each of the [ids], and for the one that is [chosen] also where no library has it. */
private fun choices(ids: Collection<LibraryId>, chosen: String): List<Option<String>> {
    val known = ids.map { Option("$it", it.name, detail = it.library) }
    return if (chosen.isEmpty() ||
        known.any { it.value == chosen }
    ) {
        known
    } else {
        listOf(Option(chosen, chosen.substringAfter(':'), detail = chosen.substringBefore(':', ""))) +
            known
    }
}

/** Where the symbol of [part] comes from, or that it is another there by now. */
@Composable
internal fun LibraryRow(part: ChosenPart, document: DesignDocument) = PropertyRow("Library") {
    val libraries = document.shelf.libraries
    val newer = remember(libraries, part) { document.newerSymbol(part) }
    ReadValue(if (newer == null) part.symbol.library else "Newer there", Modifier.weight(1f))
    if (newer != null) {
        Button("Compare", { document.tools.jobs.now = SymbolJob(document, part, newer) }, kind = ButtonKind.Text)
    }
}

/** The symbol of [part] as its library has it, or null where it is the same there or the library isn't known. */
internal fun DesignDocument.newerSymbol(part: ChosenPart): LibrarySymbol? {
    val drawn = part.drawn ?: return null
    return shelf.newest.symbols[part.symbol]?.takeIf { it.unitCount >= drawn.unitCount && NewerPart.changeOf(drawn, it) != null }
}

/** Draws all units of [part] as [symbol], in one step by that [name]. Its texts stay. */
internal fun DesignDocument.drawPart(part: ChosenPart, symbol: LibrarySymbol, name: String) {
    val schematic = project.loadSchematic() ?: return
    val symbols = schematic.unitsOf(part.key).mapValues { (_, handles) -> handles.associateWith { symbol } }
    when (val outcome = UpdateSymbols(symbols, Uuid.random(), KEEPS_OWN).applyTo(schematic)) {
        is Outcome.Done -> change(name, project.withSchematic(outcome.design))
        is Outcome.Refused -> sheetTools.choice.refusal = outcome.reason
    }
}

/** Shows the symbol of [part] beside that of its [library], and takes that one on. */
internal class SymbolJob(private val document: DesignDocument, private val part: ChosenPart, private val library: LibrarySymbol) :
    BoardJob {
    private val changes = part.drawn?.let { NewerPart.changeOf(it, library) }
    override val shown: OpenBoard? get() = null
    override val isOfDesign: Boolean get() = true
    override val status: List<String> get() = listOfNotNull(part.reference, changes)

    override suspend fun work() = Unit

    fun apply() {
        cancel()
        document.drawPart(part, library, "Update ${part.reference}")
    }

    override fun cancel() = document.tools.jobs.leave(this)

    @Composable
    override fun Panel() = OneOffPanel(
        "${part.reference} and its library",
        ::apply,
        ::cancel,
        main = "Update ${part.reference}",
        icon = RulesIcons.Compare,
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Side("On the sheet", part.drawn)
            Side("In the library", library)
        }
        changes?.let { ItemList(listOf(ListItem(it, it)), null, {}) }
    }

    @Composable
    private fun RowScope.Side(name: String, symbol: LibrarySymbol?) = Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        SymbolPreview(symbol, Modifier.fillMaxWidth())
        Text(name, color = Ditto.quietInk)
    }
}
