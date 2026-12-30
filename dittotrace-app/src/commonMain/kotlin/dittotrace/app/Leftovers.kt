package dittotrace.app

import dittotrace.board.Footprint
import dittotrace.board.NetItem
import dittotrace.board.Track
import dittotrace.board.Via
import dittotrace.board.Zone
import dittotrace.board.length
import dittotrace.board.sync.Answer
import dittotrace.board.sync.ChangeId
import dittotrace.board.sync.PadOfNet
import dittotrace.board.sync.Question
import dittotrace.board.sync.QuestionId
import dittotrace.board.sync.changeOf
import dittotrace.model.NATURAL_ORDER
import dittotrace.model.Uuid
import dittotrace.project.ProjectBoard

/** What a person can be asked about a board that follows its schematic, in the order in which it is asked. */
internal enum class LeftoverCase {
    DRAWN_AGAIN,
    NAME_BACK,
    SPLIT,
    BOTH_CHANGED,
    TAKEN_OFF,
    MERGED,
    FOOTPRINT,
    GONE,
    PIN_MOVED,
}

/** One thing on [board] that waits for an answer to its [question]. It has a row of its own among the problems. */
internal class Leftover(val board: ProjectBoard, val step: BoardStep, val question: Question) {
    /** Names it, the same after each comparison. */
    val key: Pair<String, QuestionId> = board.file to question.id

    /**
     * The pins that left their net while its tracks still join them. A net is not gone if the schematic still has one of its pins on a net
     * of its name: others went away from it then, as when two names were swapped.
     */
    val pins: List<PadOfNet> = when (question) {
        is Question.Joined -> listOf(question.pin)
        is Question.CopperLeft -> {
            val (stayed, left) = question.pads.partition { it.net == question.net }
            left.takeIf { question.isNameUsed && stayed.isNotEmpty() && question.copper.tracks > 0 }.orEmpty()
        }
        else -> emptyList()
    }

    val case: LeftoverCase = when (question) {
        is Question.PartGone -> if (question.like.isEmpty()) LeftoverCase.GONE else LeftoverCase.DRAWN_AGAIN
        is Question.CopperLeft -> if (pins.isEmpty()) LeftoverCase.GONE else LeftoverCase.PIN_MOVED
        is Question.SameName, is Question.OwnName -> LeftoverCase.NAME_BACK
        is Question.Split, is Question.AreaOnSeveral -> LeftoverCase.SPLIT
        is Question.BothChanged -> LeftoverCase.BOTH_CHANGED
        is Question.TakenOff -> LeftoverCase.TAKEN_OFF
        is Question.OtherFootprint -> LeftoverCase.FOOTPRINT
        is Question.Joined -> LeftoverCase.PIN_MOVED
        is Question.Merged -> LeftoverCase.MERGED
    }

    /** The net whose copper it is about, as the board calls it, or null where it is about something else. */
    val net: String? = when (question) {
        is Question.CopperLeft -> question.net
        is Question.Split -> question.net
        is Question.SameName -> question.net
        is Question.OwnName -> question.net
        is Question.AreaOnSeveral -> question.net
        is Question.Merged -> question.net
        else -> null
    }

    /** What alone it is about of the copper of its net, or null where that is all of it. */
    private val only: Set<Uuid>? = when (question) {
        is Question.Split -> question.loose.toSet()
        is Question.AreaOnSeveral -> setOf(question.area)
        else -> null
    }

    /** The part that it is about. */
    val part: Footprint? by lazy {
        val id = when (question) {
            is Question.PartGone -> "${question.footprint}"
            is Question.BothChanged -> question.change.of
            is Question.OtherFootprint -> question.change.of
            else -> return@lazy null
        }
        step.content.all<Footprint>().find { "${it.id}" == id }
    }

    /** How much copper it is about. */
    val copper: Copper by lazy {
        val found = net?.let(step.content.nets::find) ?: return@lazy Copper()
        var copper = Copper()
        step.content.items.forEach { _, item ->
            if (item is NetItem && item.net == found && only?.contains(item.id) != false) {
                copper += when (item) {
                    is Track -> Copper(length = item.length, tracks = 1)
                    is Via -> Copper(vias = 1)
                    is Zone -> Copper(areas = 1)
                    else -> Copper()
                }
            }
        }
        copper
    }

    /** The handles on [open] of what it is about. */
    fun on(open: OpenBoard): Set<Int> {
        val board = open.view.board
        val found = net?.let(board.nets::find)
        val ids = when (question) {
            is Question.Joined -> question.piece.toSet()
            else -> only ?: setOfNotNull(part?.id)
        }
        return buildSet {
            ids.mapNotNullTo(this) { board.handles[it] }
            if (found != null && only == null) {
                board.items.forEach { handle, item ->
                    val isCopper = item is Track || item is Via || item is Zone
                    if (isCopper && (item as NetItem).net == found) add(handle)
                }
            }
        }
    }
}

/** How much there is on a net. */
internal data class Copper(val length: Double = 0.0, val tracks: Int = 0, val vias: Int = 0, val areas: Int = 0) {
    operator fun plus(other: Copper) = Copper(length + other.length, tracks + other.tracks, vias + other.vias, areas + other.areas)
}

/** The changes that are not told of beside the question, as they are what it is about. */
internal val Question.about: Set<ChangeId>
    get() = holds + when (this) {
        is Question.CopperLeft -> pads.map { changeOf(it.footprint, it.pad) }
        is Question.BothChanged -> listOf(change)
        is Question.PartGone -> listOf(ChangeId(ChangeId.Kind.REMOVE_PART, "$footprint"))
        else -> emptyList()
    }

/** All that waits for an answer on [boards], in the order in which it is asked. */
internal fun leftoversOf(boards: List<ProjectBoard>, steps: Map<String, BoardStep>): List<Leftover> = boards.flatMap { board ->
    val step = steps[board.file] ?: return@flatMap emptyList()
    val all = step.questions.map { Leftover(board, step, it) }
    // Whether a part is the same settles what becomes of its nets.
    val settled = all.filter { it.case == LeftoverCase.DRAWN_AGAIN }
        .flatMapTo(HashSet()) { one -> one.part?.pads.orEmpty().map { step.content.nets.name(it.net) } }
    all.filter { (it.question !is Question.CopperLeft && it.question !is Question.SameName) || it.net !in settled }
}.sortedWith(compareBy<Leftover> { it.case }.thenBy { it.net != null }.thenBy(NATURAL_ORDER) { it.name })

/**
 * Those of [all] that one question is about: all of the first case, but one split net at a time, as each has other answers, and one net
 * that others join. The same net can be split on several boards.
 */
internal fun askedFirst(all: List<Leftover>): List<Leftover> {
    val case = all.minOfOrNull { it.case } ?: return emptyList()
    val alike = all.filter { it.case == case }
    val first = alike.first()
    return when (case) {
        LeftoverCase.SPLIT -> alike.filter { it.net == first.net && it.question.netsToBe() == first.question.netsToBe() }
        LeftoverCase.MERGED -> alike.filter { it.into == first.into }
        else -> alike
    }
}

/** The net that others join. */
internal val Leftover.into: String? get() = (question as? Question.Merged)?.into

/** The nets that a split one can be, the likely one first: that of most pads, and else the one that kept the name. */
internal fun Question.netsToBe(): List<String> = when (this) {
    is Question.AreaOnSeveral -> nets.sortedWith(
        compareByDescending<String> { net -> pads.count { it.net == net } }.thenByDescending { it == this.net },
    )
    is Question.Split -> successors
    else -> emptyList()
}

/** That the thing is as before: the net of that name, or the part that is most like it. */
internal fun Question.same(): Answer? = when (this) {
    is Question.SameName -> Answer.IsNet(net)
    is Question.OwnName -> Answer.IsNet(net)
    is Question.PartGone -> like.maxByOrNull { part ->
        listOf(part.sameReference, part.sameValue, part.sameFootprint).count { it }
    }?.let { Answer.IsPart(it.path) }
    else -> null
}
