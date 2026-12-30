package dittotrace.app

import dittotrace.board.sync.ChangeId.Kind
import dittotrace.board.sync.PadOfNet
import dittotrace.board.sync.Question
import kotlin.math.roundToLong

/** A question as it stands over the view. */
internal class Asked(val title: String, val about: String)

private val String.net: String get() = removePrefix("/")

private const val UNITS_IN_TENTH = 100_000.0
private const val TENTHS = 10

/** "13.9 mm of track, 1 via". */
private fun Copper.inWords(): String {
    val tenths = (length / UNITS_IN_TENTH).roundToLong()
    return listOfNotNull(
        "${tenths / TENTHS}.${tenths % TENTHS} mm of track".takeIf { tracks > 0 },
        many(vias, "via").takeIf { vias > 0 },
        many(areas, "area").takeIf { areas > 0 },
    ).joinToString(", ")
}

/** What the title of a question calls this: any track stands for all. */
private fun Copper.named(): String = when {
    tracks > 0 -> "tracks"
    vias > 0 && areas > 0 -> "vias and areas"
    vias > 0 -> "vias"
    areas == 1 -> "area"
    else -> "areas"
}

/** The two lines of the row of [one] among the problems. Where a design [hasSeveral] boards the second also names its board. */
internal fun rowOf(one: Leftover, hasSeveral: Boolean): Pair<String, String> {
    val (title, about) = one.question.inRow(one)
    return title to if (hasSeveral) "$about, ${one.board.name}" else about
}

private fun Question.inRow(one: Leftover): Pair<String, String> = when (this) {
    is Question.CopperLeft -> if (one.pins.isEmpty()) {
        "Not in the schematic" to "${net.net}, ${one.copper.inWords()}"
    } else {
        "Track to another net" to "${listed(one.pins.map { it.inWords })}, ${net.net}"
    }
    is Question.PartGone -> {
        (if (like.isEmpty()) "Not in the schematic" else "Part was drawn again") to named(reference, value)
    }
    is Question.Joined -> "Track to another net" to "${pin.inWords}, ${net.net}"
    is Question.AreaOnSeveral -> "Net was split" to "${net.net}, 1 area"
    is Question.Split -> "Net was split" to "${net.net}, ${one.copper.inWords()}"
    is Question.SameName -> "Two nets with one name" to net.net
    is Question.OwnName -> "Two nets with one name" to net.net
    is Question.BothChanged -> "Changed on both sides" to "$reference, $what"
    is Question.OtherFootprint -> "Another footprint in the schematic" to "$reference, $now"
    is Question.TakenOff -> "Not on the board" to named(reference, one.step.valueOf(this))
}

private fun named(reference: String, value: String) = if (value.isEmpty()) reference else "$reference, $value"

private fun BoardStep.valueOf(off: Question.TakenOff): String = parts.find { part ->
    (part.otherIds + part.id).any { part.sheet + it == off.part }
}?.value.orEmpty()

/** What was changed on both sides, as "value" or the name of a field. */
private val Question.BothChanged.what: String
    get() = when (change.kind) {
        Kind.VALUE -> "value"
        Kind.REFERENCE -> "name"
        Kind.FOOTPRINT -> "footprint"
        Kind.FIELD -> change.detail
        Kind.NET -> "net"
        else -> "change"
    }

/** What [all] of one case ask, where a net of the design is on [places] sheets of the same drawing. */
internal fun askedOf(all: List<Leftover>, places: Int = 1): Asked = when (all.first().case) {
    LeftoverCase.DRAWN_AGAIN -> drawnAgain(all.map { (it.question as Question.PartGone).reference })
    LeftoverCase.NAME_BACK -> nameBack(all.mapNotNull { it.net?.net })
    LeftoverCase.SPLIT -> split(all.first())
    LeftoverCase.BOTH_CHANGED -> bothChanged(all.map { it.question as Question.BothChanged }, places)
    LeftoverCase.TAKEN_OFF -> takenOff(all.map { (it.question as Question.TakenOff).reference })
    LeftoverCase.FOOTPRINT -> otherFootprint(all.map { it.question as Question.OtherFootprint })
    LeftoverCase.GONE -> gone(all)
    LeftoverCase.PIN_MOVED -> pinMoved(all)
}

internal val PadOfNet.inWords: String get() = "$reference pin $pad"

private fun pinMoved(all: List<Leftover>): Asked {
    val pins = all.flatMap { it.pins }.distinct()
    val pin = pins.singleOrNull()
        ?: return Asked("Remove the tracks to ${pins.size} pins?", "The pins changed nets, but the old tracks still join them")
    val question = all.first().question
    val net = (question as? Question.Joined)?.net ?: all.first().net.orEmpty()
    return Asked("Remove the track to ${pin.inWords}?", "The pin isn\u2019t on ${net.net} any more, but the track still joins them")
}

private fun drawnAgain(names: List<String>) = if (names.size == 1) {
    Asked("Is ${names[0]} the same part?", "It was deleted and drawn again. The same part keeps its place and tracks.")
} else {
    Asked("Are ${listed(names)} the same parts?", "They were deleted and drawn again. The same parts keep their places and tracks.")
}

private fun nameBack(names: List<String>) = if (names.size == 1) {
    Asked("Is ${names[0]} the same net?", "You kept a net of this name on the board, and now the schematic has one too.")
} else {
    Asked("Are ${listed(names)} the same nets?", "You kept nets of these names on the board, and now the schematic has them too.")
}

private fun takenOff(names: List<String>) = Asked(
    "Leave ${listed(names)} off this board?",
    if (names.size == 1) "It is still in the schematic." else "They are still in the schematic.",
)

private fun split(one: Leftover): Asked {
    val question = one.question
    val count = question.netsToBe().size
    val copper = if (question is Question.AreaOnSeveral) Copper(areas = 1) else one.copper
    val name = when (question) {
        is Question.AreaOnSeveral -> question.net.net
        else -> one.net.orEmpty().net
    }
    val what = copper.named()
    val touch = if (what == "area") "touches" else "touch"
    return Asked(
        "Which net keeps the $name $what?",
        "$name was split, and the $what $touch pads of ${if (count == 2) "both" else "$count"} nets.",
    )
}

private fun otherFootprint(all: List<Question.OtherFootprint>): Asked {
    val (missing, touching) = all.sumOf { it.missing } to all.sumOf { it.touching }
    val their = if (missing == 1) "its pad" else "their pads"
    val others = if (missing > 0) "$touching would touch another" else "${many(touching, "track")} would touch another pad"
    val what = listOfNotNull("${many(missing, "track")} would miss $their".takeIf { missing > 0 }, others.takeIf { touching > 0 })
        .joinToString(", ")
    val one = all.singleOrNull() ?: return Asked("Change the footprints of ${listed(all.map { it.reference })}?", what)
    return Asked("Change the footprint of ${one.reference}?", "${one.was} becomes ${one.now}. $what")
}

private fun gone(all: List<Leftover>): Asked {
    val parts = all.mapNotNull { (it.question as? Question.PartGone)?.reference }
    val nets = all.filter { it.question is Question.CopperLeft }
    val copper = nets.fold(Copper()) { sum, one -> sum + one.copper }
    val much = copper.inWords().let { if (it.isEmpty()) "" else " $it" }
    if (parts.isEmpty()) {
        val title = "Remove the ${copper.named()} of ${listed(nets.map { it.net.orEmpty().net })}?"
        return Asked(title, (if (nets.size == 1) "The net is" else "The nets are") + " gone from the schematic.$much")
    }
    val what = if (nets.isEmpty()) listed(parts) else listed(parts, many(nets.size, "net"))
    return Asked("Remove $what from the board?", (if (all.size == 1) "It is" else "They are") + " gone from the schematic.$much")
}

/** "U5, R38 and 5 nets", with [last] after the names. */
private fun listed(names: List<String>, last: String): String =
    if (names.size > MOST_BEFORE) "${listed(names)}, and $last" else "${names.joinToString(", ")} and $last"

private const val MOST_BEFORE = 4

private fun bothChanged(all: List<Question.BothChanged>, places: Int): Asked {
    val one = all.singleOrNull()
    if (one == null) {
        val what = if (all.all { it.change.kind == Kind.VALUE }) "values" else "changes"
        return Asked(
            "Which $what for ${listed(
                all.map {
                    it.reference
                }.distinct(),
            )}?",
            "They were changed in the schematic and on the board.",
        )
    }
    val of = if (one.change.kind == Kind.NET) "${one.reference} pin ${one.change.detail}" else one.reference
    val before = one.inWords(one.before).ifEmpty { "empty" }
    val sides = "Board: ${one.inWords(one.board)} Schematic: ${one.inWords(one.schematic)}".takeIf { one.isLong }
    val everywhere = "Changes all $places places of this sheet".takeIf { places > 1 && one.change.kind == Kind.VALUE }
    return Asked(
        "Which ${one.what} for $of?",
        listOfNotNull("It was $before, then changed in the schematic and on the board.", sides, everywhere).joinToString(" "),
    )
}

/** What the buttons say for the board and the schematic. */
internal fun sidesOf(all: List<Leftover>): Pair<String, String> {
    val one = (all.singleOrNull()?.question as? Question.BothChanged)?.takeIf { !it.isLong } ?: return "Board" to "Schematic"
    return "Board, ${one.inWords(one.board).ifEmpty { "empty" }}" to "Schematic, ${one.inWords(one.schematic).ifEmpty { "empty" }}"
}

/** A [text] of either side as a person knows it: a net without its sheet, and a footprint without its library. */
private fun Question.BothChanged.inWords(text: String): String = when (change.kind) {
    Kind.NET -> text.net
    Kind.FOOTPRINT -> text.substringAfter(':')
    else -> text
}

/** More than this doesn't go on a button. */
private const val MOST_LETTERS = 16

private val Question.BothChanged.isLong: Boolean get() = maxOf(inWords(board).length, inWords(schematic).length) > MOST_LETTERS
