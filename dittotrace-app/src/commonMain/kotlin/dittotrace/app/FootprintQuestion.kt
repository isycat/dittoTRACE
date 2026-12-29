package dittotrace.app

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Answer
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Prompt
import com.isycat.compose.ditto.ScrollColumn
import com.isycat.compose.ditto.SearchField
import dittotrace.model.LibraryId
import dittotrace.model.compareNatural
import dittotrace.netlist.NetlistPart
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Symbol
import dittotrace.schematic.editing.SymbolAttribute

/** Asks which footprints parts get that have none and so can't come onto a board of [document], one after the other. */
internal class FootprintQuestion(private val document: DesignDocument) {
    /** What still waits to be asked about, by the names of the parts. */
    private var waiting: List<String> by mutableStateOf(emptyList())

    /** The part that is to be put on the board as soon as it has a footprint. */
    private var toPlace: String? = null

    /** The part that is asked about, or null while none is. */
    val asked: NetlistPart?
        get() = waiting.firstNotNullOfOrNull { name -> document.toPlace.lacking().find { it.reference == name } }

    /** Asks about all [parts], and has a part that [isPlacing] hang on the pointer when it has a footprint. */
    fun ask(parts: List<NetlistPart>, isPlacing: Boolean = false) {
        waiting = parts.map { it.reference }
        toPlace = waiting.singleOrNull()?.takeIf { isPlacing }
    }

    /** The pins of [part], by their numbers. */
    private fun pinsOf(part: NetlistPart): Set<String> {
        val key = keyOf(part) ?: return emptySet()
        val schematic = document.project.loadSchematic() ?: return emptySet()
        val file = schematic.hierarchy[key.sheet]?.let(schematic::fileAt) ?: return emptySet()
        val symbol = file.items.find(key.item) as? Symbol ?: return emptySet()
        return file.librarySymbol(symbol)?.pins.orEmpty().mapTo(HashSet()) { it.number }
    }

    fun pinCount(part: NetlistPart): Int = pinsOf(part).size

    /** The footprints of the libraries that have a pad for every pin of [part] and none beside. */
    fun fitting(part: NetlistPart): List<LibraryId> {
        val pins = pinsOf(part)
        return document.shelf.all.footprints.filterValues {
            it.padNumbers == pins
        }.keys.sortedWith { a, b -> compareNatural(a.name, b.name) }
    }

    private fun keyOf(part: NetlistPart): PartKey? = document.project.loadSchematic()?.keyOf(part.sheet + part.id)

    fun leaveOff(part: NetlistPart) {
        keyOf(part)?.let {
            document.changePart(it, "Leave ${part.reference} off", attributes = mapOf(SymbolAttribute.NOT_ON_BOARD to true))
        }
        waiting = waiting - part.reference
    }

    fun choose(part: NetlistPart, footprint: LibraryId) {
        val field = FieldKind.FOOTPRINT.fixedName!!
        keyOf(part)?.let { document.changePart(it, "Choose a footprint", texts = mapOf(field to "$footprint")) }
        waiting = waiting - part.reference
        if (toPlace != part.reference) return
        toPlace = null
        document.toPlace.now(part.reference)?.let { document.toPlace.take(listOf(it)) }
    }

    fun open(part: NetlistPart) {
        document.tools.putAway()
        document.tools.jobs.now = FootprintJob(document, part)
    }

    /** Asks no more. */
    fun leave() {
        waiting = emptyList()
    }
}

/** The question itself, over the view. */
@Composable
internal fun FootprintAsked(document: DesignDocument, modifier: Modifier) {
    val question = document.footprintQuestion
    val part = question.asked?.takeIf { document.tools.job == null && document.boardJoins.asked == null } ?: return
    val fitting = remember(part, document.shelf.libraries) { question.fitting(part).size }
    val pins = remember(part) { question.pinCount(part) }
    Prompt(
        "Choose a footprint for ${part.reference}?",
        listOf(Answer("Leave it off") { question.leaveOff(part) }, Answer("Choose") { question.open(part) }),
        modifier,
        about = when (fitting) {
            0 -> "None of the libraries fits its ${many(pins, "pin")}"
            1 -> "One fits its ${many(pins, "pin")}"
            else -> "$fitting fit its ${many(pins, "pin")}"
        },
        icon = PartIcons.Part,
    )
}

/** Shows the footprints that fit [part], and gives it the one that is chosen. */
internal class FootprintJob(private val document: DesignDocument, private val part: NetlistPart) : BoardJob {
    private val question = document.footprintQuestion
    private var chosen: LibraryId? by mutableStateOf(null)
    private var search: String by mutableStateOf("")
    override val shown: OpenBoard? get() = null
    override val isOfDesign: Boolean get() = true
    override val status: List<String> get() = listOf(part.reference, part.value)

    override suspend fun work() = Unit

    override fun cancel() = document.tools.jobs.leave(this)

    private fun apply() {
        val footprint = chosen ?: return
        cancel()
        question.choose(part, footprint)
    }

    @Composable
    override fun Panel() {
        val fitting = remember(document.shelf.libraries) { question.fitting(part) }
        val found = fitting.filter { it.name.contains(search.trim(), ignoreCase = true) }
        OneOffPanel(
            "Footprint for ${part.reference}",
            ::apply,
            {
                question.leave()
                cancel()
            },
            main = "Choose",
            icon = PartIcons.Part,
            enabled = chosen != null,
            why = if (fitting.isEmpty()) "No library has one that fits" else "Choose a footprint first",
        ) {
            if (fitting.isEmpty()) {
                val add = NoticeAction("Libraries") { document.showRules(RulesPage.LIBRARIES) }
                return@OneOffPanel NoticeBar("No library has one with these pins", actions = listOf(add), inPanel = true)
            }
            FootprintPreview(chosen?.let(document.shelf.all.footprints::get), Modifier.fillMaxWidth(), part.reference)
            SearchField(
                search,
                { search = it },
                "Filter footprints",
                Modifier.fillMaxWidth(),
                onEnter = { if (chosen == null) chosen = found.firstOrNull() else apply() },
                onKey = { key -> key.stepIn { chosen = found.stepped(chosen, it) } },
                focused = true,
            )
            ScrollColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                ItemList(found.map { ListItem(it, it.name, about = it.library) }, chosen, { chosen = it })
            }
        }
    }

    /** What stands [by] places on from [now], or the first. */
    private fun List<LibraryId>.stepped(now: LibraryId?, by: Int): LibraryId? {
        val at = indexOf(now)
        return if (at < 0) firstOrNull() else this[(at + by).coerceIn(indices)]
    }
}
