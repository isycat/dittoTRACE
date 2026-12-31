package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.FootprintField
import dittotrace.board.FootprintVariant
import dittotrace.board.editing.variantName
import dittotrace.board.editing.withRenamedVariant
import dittotrace.board.editing.withVariant
import dittotrace.board.editing.withoutVariant
import dittotrace.model.Command
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import dittotrace.model.compareNatural
import dittotrace.project.withBoard
import dittotrace.project.withSchematic
import dittotrace.project.withVariantRenamed
import dittotrace.schematic.FieldKind
import dittotrace.schematic.Schematic
import dittotrace.schematic.Symbol
import dittotrace.schematic.editing.AddVariant
import dittotrace.schematic.editing.ChangeVariant
import dittotrace.schematic.editing.RemoveVariant
import dittotrace.schematic.editing.RenameVariant
import dittotrace.schematic.editing.SharedByUnits
import dittotrace.schematic.editing.SyncUnits
import dittotrace.schematic.editing.variant

/** The part with the [handle] as a variant has it, or the board itself where that is of no variant. */
internal class VariedPart(val handle: Int, val part: Footprint, private val own: FootprintVariant?) {
    val isFittedElse: Boolean = Footprint.Attribute.NOT_FITTED !in part
    val isFitted: Boolean = own?.isNotFitted?.not() ?: isFittedElse
    val value: String get() = own?.fields?.get(FootprintField.VALUE) ?: part.value

    val differs: Boolean get() = isFitted != isFittedElse || value != part.value

    /** What is said of it where it differs. */
    val inWords: String
        get() = when {
            !isFitted -> "not fitted"
            value != part.value -> value
            !isFittedElse -> "fitted"
            else -> ""
        }
}

/** The variants of the design of [document]: which parts each leaves off, and which have another value in it. */
internal class Variants(private val document: DesignDocument) {
    /** Whether the person asked for their panel, or null until then: it is there where the design has any. */
    var isAsked: Boolean? by mutableStateOf(null)
    val isShown: Boolean get() = isAsked ?: names.isNotEmpty()

    /** The one that is looked at, or none for the full board. A board that is for one variant begins with that. */
    var chosen: String
        get() = (picked ?: document.board?.scope?.variant.orEmpty()).let { name ->
            names.find { it.equals(name, ignoreCase = true) }.orEmpty()
        }
        set(name) {
            picked = name
            part = null
        }
    private var picked: String? by mutableStateOf(null)

    /** The part whose settings are open, by its handle. */
    var part: Int? by mutableStateOf(null)

    /** Whether the name of a new one is being typed. */
    var isNaming: Boolean by mutableStateOf(false)

    private val board get() = document.openBoard?.view?.board
    val names: List<String> get() = board?.variants?.keys.orEmpty().sortedWith(::compareNatural)

    /** The parts of the board as the variant called [name] has them. */
    fun parts(name: String = chosen): List<VariedPart> {
        val found = ArrayList<VariedPart>()
        board?.items?.forEach { handle, item -> if (item is Footprint) found += VariedPart(handle, item, item.variant(name)) }
        return found.sortedWith { a, b -> compareNatural(a.part.reference, b.part.reference) }
    }

    fun add(name: String) {
        val new = name.trim()
        isNaming = false
        if (new.isEmpty() || names.any { it.equals(new, ignoreCase = true) }) return
        change("Add the variant $new", listOf(AddVariant(new))) { it.withVariant(new) }
        chosen = new
    }

    /** A copy of the variant [name], or of the full board. */
    fun copy(name: String) {
        val new = generateSequence(2) { it + 1 }.map { "$name $it" }.first { it !in names }
        change("Copy the variant $name", listOf(AddVariant(new, like = name))) { board ->
            board.withVariant(new).withParts { part ->
                part.variant(name)?.let { part.copy(variants = part.variants + (new to it)) } ?: part
            }
        }
        chosen = new
    }

    fun rename(name: String, to: String) {
        val new = to.trim()
        if (new.isEmpty() || new == name) return
        val isChosen = chosen == name
        change("Rename the variant $name", listOf(RenameVariant(name, new)), renamed = name to new) {
            it.withRenamedVariant(name, new) ?: it
        }
        if (isChosen) chosen = new
    }

    fun remove(name: String) = change("Remove the variant $name", listOf(RemoveVariant(name))) { it.withoutVariant(name) }

    /** Why the variant [name] stays, or null where it can go. */
    fun reasonToKeep(name: String): String? =
        document.project.head.boards.find { it.scope.variant.equals(name, ignoreCase = true) }?.let { "The board ${it.name} is for it" }

    fun fit(part: VariedPart, isFitted: Boolean) = change("${part.part.reference}, ${if (isFitted) "fitted" else "not fitted"}", part) {
        it.copy(isNotFitted = (!isFitted).takeIf { isFitted != part.isFittedElse })
    }

    /** Gives [part] another [value] in this variant, or that of the full board where they are the same. */
    fun setValue(part: VariedPart, value: String) = change("Value of ${part.part.reference}", part) {
        it.copy(fields = it.fields - FootprintField.VALUE + listOf(FootprintField.VALUE to value).filter { value != part.part.value })
    }

    private fun change(name: String, part: VariedPart, change: (FootprintVariant) -> FootprintVariant) {
        val variant = chosen.ifEmpty { return }
        val id = part.part.id
        val new = change(part.part.variant(variant) ?: FootprintVariant())
        val isFitted = new.isNotFitted?.not() ?: part.isFittedElse
        val value = new.fields[FootprintField.VALUE]
        change(name, listOf(OnSheets(part.part, variant, isFitted, value))) { board ->
            val known = board.variantName(variant) ?: variant
            board.withParts { one ->
                val isSame = one.id == id || (one.origin.path == part.part.origin.path && one.origin.path.steps.isNotEmpty())
                if (!isSame) return@withParts one
                val others = one.variants.filterKeys { !it.equals(variant, ignoreCase = true) }
                one.copy(variants = if (new == FootprintVariant()) others else others + (known to new))
            }
        }
    }

    /** Does the same to the schematic and to all boards that are not locked, as one step. */
    private fun change(
        name: String,
        onSheets: List<Command<Schematic>>,
        renamed: Pair<String, String>? = null,
        onBoard: (Board) -> Board,
    ) {
        val open = document.openBoard ?: return
        var project = document.project
        val before = project.loadSchematic()
        val after = onSheets.fold(before) { now, step -> now?.let { (step.applyTo(it) as? Outcome.Done)?.design ?: it } }
        if (after != null && after !== before) project = project.withSchematic(after)
        for (board in project.head.boards.filter { !it.isLocked && it.file != open.board.file }) {
            val old = project.readBoard(board)
            val new = onBoard(old)
            if (new !== old) project = project.withBoard(board, new, project.hasCopper(board))
        }
        val hasCopper = project.hasCopper(open.board)
        val rules = open.rules.after(onBoard(open.view.board))
        val worked = open.inProject(project).run { if (hasCopper) withFilled(rules) else with(rules) }
        document.change(
            name,
            if (renamed ==
                null
            ) {
                worked
            } else {
                worked.inProject(worked.project.withVariantRenamed(renamed.first, renamed.second))
            },
        )
    }

    /** What [part] is in the variant called [variant], on the sheets. */
    private class OnSheets(
        private val part: Footprint,
        private val variant: String,
        private val isFitted: Boolean,
        private val value: String?,
    ) : Command<Schematic> {
        override val name get() = "Change Variant"

        override fun applyTo(design: Schematic): Outcome<Schematic> {
            val key = design.keyOf(part.origin.path) ?: return Outcome.Done(design)
            val place = design.hierarchy.places.find { it.path == key.sheet }
            val symbol = place?.let(design::fileAt)?.items?.find(key.item) as? Symbol ?: return Outcome.Done(design)
            val known = design.settings.variants.keys.find { it.equals(variant, ignoreCase = true) }
            val all = if (known != null) design else (AddVariant(variant).applyTo(design) as Outcome.Done).design
            val name = known ?: variant
            val own = symbol.variant(key.sheet, name)
            val field = checkNotNull(FieldKind.VALUE.fixedName)
            val new = own.copy(
                attributes = own.attributes.copy(isNotFitted = !isFitted),
                fields = own.fields - field + listOfNotNull(value?.let { field to it }),
            )
            val done = ChangeVariant(place.file.orEmpty(), key.item, key.sheet, name, new, Uuid.random()).applyTo(all)
            val changed = (done as? Outcome.Done)?.design ?: return done
            val shared = setOf(SharedByUnits.VALUE, SharedByUnits.ATTRIBUTES)
            return SyncUnits(key.sheet, symbol.id, name, shared).applyTo(changed)
        }
    }
}

private fun Board.withParts(change: (Footprint) -> Footprint): Board = edited {
    items.forEach { handle, item ->
        if (item !is Footprint) return@forEach
        val new = change(item)
        if (new != item) set(handle, new)
    }
}
