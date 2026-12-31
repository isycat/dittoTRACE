package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.BoardText
import dittotrace.board.Footprint
import dittotrace.board.ItemKey
import dittotrace.board.NetItem
import dittotrace.board.Nets
import dittotrace.board.Pad
import dittotrace.board.Track
import dittotrace.board.Via
import dittotrace.board.Zone
import dittotrace.board.checks.Violation
import dittotrace.board.find
import dittotrace.board.fixes.Fix
import dittotrace.board.rules.BoardCheck
import dittotrace.geometry.Point
import dittotrace.model.Layer
import kotlin.math.abs

/** What is wrong, in a few words. */
internal val BoardCheck.words: String get() = PROBLEM_WORDS[this] ?: title

private val PROBLEM_WORDS = mapOf(
    BoardCheck.CLEARANCE to "Too close",
    BoardCheck.UNCONNECTED to "Not connected",
    BoardCheck.SHORT to "Shorted",
    BoardCheck.TRACKS_CROSSING to "Tracks cross",
    BoardCheck.EDGE_CLEARANCE to "Too close to the edge",
    BoardCheck.COPPER_OUTSIDE_BOARD to "Copper outside the board",
    BoardCheck.HOLE_CLEARANCE to "Too close to a hole",
    BoardCheck.HOLE_TO_HOLE to "Holes too close",
    BoardCheck.HOLES_AT_ONE_PLACE to "Two holes at one place",
    BoardCheck.DANGLING_TRACK to "Loose end",
    BoardCheck.DANGLING_VIA to "Loose via",
    BoardCheck.ISOLATED_COPPER to "Copper that joins nothing",
    BoardCheck.CREEPAGE to "Creepage too short",
    BoardCheck.COURTYARDS_OVERLAP to "Parts overlap",
    BoardCheck.MISSING_COURTYARD to "No courtyard",
    BoardCheck.SILK_OVER_MASK to "Print over a pad",
    BoardCheck.SILK_CLEARANCE to "Print too close",
    BoardCheck.SILK_EDGE_CLEARANCE to "Print over the edge",
    BoardCheck.LINE_WIDTH to "Thin lines",
    BoardCheck.TEXT_HEIGHT to "Thin text",
    BoardCheck.STARVED_THERMAL to "Too few spokes",
    BoardCheck.NOT_IN_LIBRARY to "Not in the library",
    BoardCheck.DIFFERS_FROM_LIBRARY to "Other than in the library",
    BoardCheck.LENGTH to "Length",
    BoardCheck.SKEW to "Lengths not equal",
    BoardCheck.PAIR_GAP to "Pair gap",
)

/** Whether its [words] leave out what the text of a report says. */
internal val BoardCheck.isUnnamed: Boolean get() = this !in PROBLEM_WORDS

/** What is at fault, as "Via on GND, track on +3V3" or "J3 and J2". */
internal fun Violation.where(board: Board): String {
    unequal?.let { return "${it.group}, ${it.apartInWords}" }
    val shown = items.distinct().take(2)
    val names = shown.map { board.nameOf(it, " on ") }.distinct()
    val areParts = shown.size == 2 && shown.all { board.items.find(it) is Footprint }
    return when {
        areParts -> names.joinToString(" and ")
        else -> names.mapIndexed { i, name ->
            if (i > 0 &&
                !name.first().isPartName(name)
            ) {
                name.lowercaseFirst()
            } else {
                name
            }
        }.joinToString(", ")
    }
}

private fun Char.isPartName(name: String) = isLetter() && (name.substringBefore(' ').any(Char::isDigit))

private fun String.lowercaseFirst() = replaceFirstChar { it.lowercaseChar() }

/** What [key] names, with its net after [link] where it has one. */
internal fun Board.nameOf(key: ItemKey, link: String): String {
    val item = items.find(key)
    val part = (items.find(key.handle) as? Footprint)?.name
    val net = (item as? NetItem)?.net?.takeIf { it != Nets.NONE }?.let { nets.name(it).removePrefix("/") }
    val name = when (item) {
        is Footprint -> return item.name
        is Pad -> return "$part, pad ${item.number}"
        is Via -> "Via"
        is Track -> "Track"
        is Zone -> "Area"
        is BoardText -> item.layer.printName ?: "Text"
        is BoardShape -> item.layer.printName ?: "Line"
        else -> "Line"
    }
    return when {
        part != null -> "$part, ${name.lowercaseFirst()}"
        net != null -> "$name$link$net"
        else -> name
    }
}

/** What a limit is and what there is in its place, in millimetres, with the rule that sets it. */
internal class Shortfall(val rule: String, val needs: String, val has: String)

/** The limit that is not kept, or null where it is not about one that is a length. */
internal val Violation.shortfall: Shortfall? get() = LIMIT.find(text)?.destructured?.let { (rule, needs, has) ->
    Shortfall(rule.replace(NAMED, "$1,").trim(), needs.shortened(), has.shortened())
}

/** The words that stand on the board beside the chosen problem. */
internal val Violation.label: String get() = unequal?.apartInWords ?: shortfall?.let { "${it.has} mm, needs ${it.needs}" } ?: check.words

/** A limit in the text of a report, as `(netclass 'Power' clearance 0.2000 mm; actual 0.1200 mm)`. */
private val LIMIT = Regex("""\(([^()]*?)(?: minimum| min| maximum| max)? ([\d.]+) mm; actual (-?[\d.]+) mm\)""")
private val NAMED = Regex("""^\w* ?'([^']*)'""")

private fun String.shortened() = if ('.' in this) trimEnd('0').trimEnd('.') else this

/** What a fix does, as "Via 0.08 mm up", and the words for doing it. */
internal fun Fix.inWords(before: Board, violation: Violation): Pair<String, String> {
    val moved = violation.items.firstNotNullOfOrNull { key ->
        val old = before.items.find(key.handle)
        val way = old?.let { board.items.find(key.handle)?.let { new -> placeOf(new)?.minus(placeOf(old) ?: return@let null) } }
        way?.takeIf { it != Point.ZERO }?.let { nameOfKind(before, key) to it }
    } ?: return kind.text to "Do it"
    return "${moved.first} ${moved.second.inWords()}" to "Move it"
}

private fun nameOfKind(board: Board, key: ItemKey) = board.nameOf(ItemKey(key.handle), ",").substringBefore(',')

private fun placeOf(item: Any): Point? = when (item) {
    is Via -> item.at
    is Footprint -> item.at
    is Track -> item.start
    is BoardText -> item.at
    else -> null
}

private fun Point.inWords(): String = listOfNotNull(
    x.takeIf { it != 0 }?.let { "${shortMillimetres(abs(it))} ${if (it > 0) "right" else "left"}" },
    y.takeIf { it != 0 }?.let { "${shortMillimetres(abs(it))} ${if (it > 0) "down" else "up"}" },
).joinToString(", ")

private val Layer.printName
    get() = when (this) {
        Layer.FRONT_SILK -> "Front print"
        Layer.BACK_SILK -> "Back print"
        Layer.EDGE_CUTS -> "Board outline"
        else -> null
    }

private val Footprint.name get() = reference.ifEmpty { "Part" }
