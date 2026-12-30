package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.Footprint
import dittotrace.board.Track
import dittotrace.board.sync.BoardUpdate
import dittotrace.board.sync.ChangeId
import dittotrace.board.sync.ChangeId.Kind
import dittotrace.board.sync.SingleChange
import dittotrace.board.sync.changes
import dittotrace.geometry.Point
import dittotrace.model.compareNatural
import kotlin.math.abs

/** One line of what is other on the schematic than on a board: [title] says what is done about it and [about] why. It makes all of [ids]. */
internal data class StepRow(
    val title: String,
    val about: String,
    val ids: Set<ChangeId>,
    /** What stands beside it on the board. */
    val label: String = title,
    /** Where that is, or null for what is not on the board yet. */
    val at: Point? = null,
    /** Whether it makes one net of two, which is only done where it is asked for, too. */
    val joins: Boolean = false,
) {
    /** Whether something goes away with it, which is only done where it is asked for. */
    val takesOff: Boolean get() = ids.any { it.kind == Kind.REMOVE_PART }

    val isNew: Boolean get() = ids.any { it.kind == Kind.ADD_PART }
}

/** Puts in words how a board differs from what [update] makes of it, which is how it is [before]. By [joining] nets become one. */
internal class StepWords(private val before: Board, private val update: BoardUpdate, private val joining: Set<ChangeId>) {
    private val old = before.all<Footprint>().associateBy { "${it.id}" }
    private val new = update.board.all<Footprint>().associateBy { "${it.id}" }

    /**
     * What the board needs to be as the schematic says. What only simulations ask for changes nothing on a board, so nobody is asked
     * about it: it comes along with the next change.
     */
    val toBoard: List<StepRow> by lazy {
        val changes = update.notes.changes().filter { !it.isSilent }
        val (added, others) = changes.partition { it.id.kind == Kind.ADD_PART }
        addedRows(added) + others.map { row(it, old[it.id.of], new[it.id.of], before, update.board) }.sortedBy { it.takesOff }
    }

    /** What the schematic needs to be as the board is, where [changes] can be made to it. */
    fun toSchematic(changes: List<SingleChange>): List<StepRow> = changes.filter { it.id.kind != Kind.OTHER }
        .map { row(it, new[it.id.of], old[it.id.of], update.board, before) }

    /** The parts of one sheet are added together. */
    private fun addedRows(changes: List<SingleChange>): List<StepRow> {
        val parts = update.added.mapNotNull { new["$it"] }.associateBy { "${it.origin.path}" }
        return changes.groupBy { parts[it.id.of]?.origin?.sheetName.orEmpty() }.map { (sheet, ofSheet) ->
            val names = ofSheet.map { parts[it.id.of]?.reference ?: it.inWords }.distinct().sortedWith(::compareNatural)
            val place = sheet.trim('/').substringAfterLast('/')
            StepRow(
                "Add ${listed(names)}",
                if (place.isEmpty()) "New on the schematic" else "New on the $place sheet",
                ofSheet.mapTo(HashSet()) { it.id },
                "${listed(names)}, to place",
            )
        }
    }

    private fun row(change: SingleChange, was: Footprint?, now: Footprint?, from: Board, to: Board): StepRow {
        val part = was ?: now
        val place = (old[change.id.of] ?: part)?.at
        if (part == null) return netRow(change)
        val name = part.reference
        val ids = setOf(change.id)
        fun row(title: String, about: String, label: String = name) = StepRow(title, about, ids, label, place)
        return when (change.id.kind) {
            Kind.REMOVE_PART -> row("Take off $name", "No longer on the schematic" + tracksOf(part))
            Kind.VALUE -> row("$name becomes ${now?.value}", wasInWords(was?.value), "$name, ${now?.value}")
            Kind.REFERENCE -> row("$name becomes ${now?.reference}", "Another name for the same part", "${now?.reference}")
            Kind.FOOTPRINT -> {
                val isOfOtherLibrary = was?.source?.name == now?.source?.name
                fun inWords(part: Footprint?) = if (isOfOtherLibrary) "${part?.source}" else part?.source?.name
                row("$name gets ${inWords(now)}", wasInWords(inWords(was)))
            }
            Kind.FIELD -> {
                val field = change.id.detail
                row("$name, $field: ${now?.field(field)?.value.orEmpty().ifEmpty { "empty" }}", wasInWords(was?.field(field)?.value))
            }
            Kind.NET -> {
                val pin = change.id.detail
                val netWas = was?.netAt(pin, from).orEmpty()
                val netNow = now?.netAt(pin, to).orEmpty()
                row(
                    if (netNow.isEmpty()) "$name pin $pin is disconnected" else "$name pin $pin moves to $netNow",
                    if (netWas.isEmpty()) "Was not connected" else "Was on $netWas",
                    "$name, pin $pin",
                )
            }
            Kind.ATTRIBUTE -> row(attributeInWords(name, change), "")
            else -> row(change.inWords, "")
        }
    }

    private fun netRow(change: SingleChange): StepRow {
        val ids = setOf(change.id)
        if (change.id.kind != Kind.NET || change.id.detail.isEmpty()) return StepRow(change.inWords, "", ids)
        if (change.id in joining) {
            return StepRow("${change.id.of.shortNet} joins ${change.id.detail.shortNet}", "They have the same name now", ids, joins = true)
        }
        return StepRow("${change.id.of.shortNet} becomes ${change.id.detail.shortNet}", aboutNet(change.id.of), ids)
    }

    /** Why the net [name] is another one now. */
    private fun aboutNet(name: String): String {
        val net = before.nets.find(name)
        val now = HashSet<String?>()
        for ((id, part) in old) {
            val after = new[id] ?: continue
            part.pads.filter { it.net == net }.mapTo(now) { after.netAt(it.number, update.board) }
        }
        // A pin that is joined to nothing now has a net of its own only by name.
        return if (now.count { it != null && !it.startsWith(OPEN) } >
            1
        ) {
            "New, split from ${name.shortNet}"
        } else {
            "Another name for the same net"
        }
    }

    /** What stays behind of the tracks to [part], as an end of a sentence. */
    private fun tracksOf(part: Footprint): String {
        val places = part.pads.map { pad -> part.transform.apply(pad.at) to pad.net }
        val count = before.all<Track>().count { track ->
            places.any { (at, net) -> net == track.net && (track.start.isNear(at) || track.end.isNear(at)) }
        }
        return if (count == 0) "" else ", ${many(count, "track")} ${if (count == 1) "stays" else "stay"}"
    }
}

/** Whether nobody has to know of it: a board is no other for it. */
internal val SingleChange.isSilent: Boolean get() = id.kind == Kind.OTHER || isForSimulation

private val SingleChange.isForSimulation: Boolean get() = id.kind == Kind.ATTRIBUTE && id.detail.lowercase() == SIMULATION

private const val SIMULATION = "exclude from simulation"

/** What becomes of the part [name] by a [change] of what it takes part in. */
private fun attributeInWords(name: String, change: SingleChange): String {
    val words = ATTRIBUTES[change.id.detail.lowercase()] ?: return change.inWords
    val isGone = change.inWords.run { startsWith("Removed") || startsWith("Cleared") }
    return "$name ${if (isGone) words.second else words.first}"
}

/** What a part is said to be with each attribute, by the kernel's names for them in small letters, and without it. */
private val ATTRIBUTES = mapOf(
    "exclude from bom" to ("is left out of the parts list" to "goes into the parts list"),
    "exclude from bill of materials" to ("is left out of the parts list" to "goes into the parts list"),
    SIMULATION to ("is left out of simulation" to "takes part in simulation"),
    "exclude from position files" to ("is left out of placement files" to "goes into placement files"),
    "do not place" to ("is not fitted" to "is fitted"),
    "do not populate" to ("is not fitted" to "is fitted"),
)

private fun wasInWords(old: String?) = if (old.isNullOrEmpty()) "Was empty" else "Was $old"

private fun Footprint.netAt(pin: String, board: Board): String? =
    pads.find { it.number == pin && it.net != 0 }?.let { board.nets.name(it.net).shortNet }

private val String.shortNet: String get() = removePrefix("/")

/** The kernel's words for this, without the full stop. */
private val SingleChange.inWords: String get() = texts.firstOrNull().orEmpty().removeSuffix(".")

private fun Point.isNear(other: Point): Boolean = maxOf(abs(x - other.x), abs(y - other.y)) < NEAR

/** "D5 and R49", and only the first of many. */
internal fun listed(names: List<String>): String = when {
    names.size <= 1 -> names.firstOrNull().orEmpty()
    names.size <= MOST_NAMES -> names.dropLast(1).joinToString(", ") + " and " + names.last()
    else -> names.take(MOST_NAMES - 1).joinToString(", ") + " and ${names.size - MOST_NAMES + 1} more"
}

private const val MOST_NAMES = 4

/** How the net of a pin that is joined to nothing begins. */
private const val OPEN = "unconnected-"

/** A track that ends this close to the middle of a pad, in nanometres, goes to it. */
private const val NEAR = 300_000
