package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Answer
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.Prompt
import dittotrace.board.sync.ChangeId
import dittotrace.board.sync.Question
import dittotrace.board.sync.QuestionId
import dittotrace.geometry.Point
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dittotrace.board.sync.Answer as Reply

/** Asks what becomes of things on the boards of [document] that a change of the schematic left there or broke. */
internal class LeftoverQuestions(val document: DesignDocument) {
    /** All that waits for an answer. */
    val all: List<Leftover> get() = leftoversOf(document.project.head.boards, document.inStep.steps)

    /** The one whose row was pressed. */
    var picked: Pair<String, QuestionId>? by mutableStateOf(null)
        private set

    /** What was put off. It is asked again when its board is opened. */
    private var putOff: Set<Pair<String, QuestionId>> by mutableStateOf(emptySet())

    /** The design as it was when each of those was last there: undoing what took one away does not ask about it again. */
    private var lastPutOff: Map<Pair<String, QuestionId>, Project> = emptyMap()

    /** What was answered and is being done, with the name of the step that it is. */
    private var given: Given? by mutableStateOf(null)

    private class Given(
        val name: String,
        val of: Project,
        val answers: Map<String, Map<QuestionId, Reply>>,
        /** Whether what comes of it is put off as well. */
        val isPutOff: Boolean,
        val make: (Follower) -> Project,
    )

    /** What came up at once, by the [edit] that brought it, or for null as the design was opened. */
    private class Arrived(val edit: Any?)

    private var arrived: Map<Pair<String, QuestionId>, Arrived> by mutableStateOf(emptyMap())

    /** The nets that a person has said are to be one, in the edit that has joined them. */
    private var joined: Pair<Any?, Set<String>>? by mutableStateOf(null)
    val agreed: Set<String> get() = joined?.takeIf { it.first === document.lastEdit }?.second.orEmpty()

    /** Something of this that waits to be asked. */
    sealed interface Waiting

    /** What came up at once. */
    private data class Together(val arrived: Arrived) : Waiting

    /** The one whose row was pressed. */
    data class Pressed(val key: Pair<String, QuestionId>) : Waiting

    /** What there is to ask, in the order in which it came up. */
    val waiting: List<Waiting>
        get() {
            val all = all
            val pressed = all.find { it.key == picked }?.let { Pressed(it.key) }
            return listOfNotNull(pressed) + all.filter(::isOpen).mapNotNull { arrived[it.key] }.distinct().map(::Together)
        }

    /** Whether the person does nothing that a question would be in the way of. */
    val canAsk: Boolean get() = document.isFree && given == null

    /** Those that are asked about now, all in one question, or none. */
    val asked: List<Leftover>
        get() = when (val now = document.questions.now) {
            is Pressed -> all.filter { it.key == now.key }
            is Together -> askedFirst(all.filter { isOpen(it) && arrived[it.key] === now.arrived })
            else -> emptyList()
        }

    private fun isOpen(one: Leftover) = !isPutOff(one) && !(one.question is Question.Merged && one.net in agreed)

    /** Hears that the boards were compared. */
    fun heard() {
        val keys = all.map { it.key }
        val new = Arrived(document.lastEdit)
        arrived = keys.associateWith { arrived[it] ?: new }
        // What is gone and comes up again is news, unless it comes with an undo.
        val now = document.project
        putOff = keys.filterTo(HashSet()) { it in putOff || lastPutOff[it] === now }
        lastPutOff = lastPutOff + putOff.associateWith { now }
    }

    /** Hears that [nets] are to be one, as the last edit has made them. */
    fun agree(nets: List<String>) {
        joined = document.lastEdit to nets.toSet()
    }

    /** What was put off comes up again as its [board] is opened. */
    fun opened(board: ProjectBoard) {
        putOff = putOff.filterTo(HashSet()) { it.first != board.file }
        lastPutOff = lastPutOff.filterKeys { it.first != board.file }
    }

    /** Whether the last edit is what brought [these], so that they are gone when it is undone. */
    fun canUndo(these: List<Leftover>): Boolean =
        document.lastEdit.let { last -> last != null && these.all { arrived[it.key]?.edit === last } }

    /** Asks about [one], and shows where it is. */
    fun pick(one: Leftover?) {
        picked = one?.key
        if (one == null) return
        placeOf(one)?.let(document.sight::lookAt)
    }

    /** Whether [one] is not asked about for now. */
    fun isPutOff(one: Leftover): Boolean = one.key in putOff

    fun putOff(these: List<Leftover>) {
        picked = null
        putOff = putOff + these.map { it.key }
        lastPutOff = lastPutOff + putOff.associateWith { document.project }
    }

    fun give(
        name: String,
        answers: Map<String, Map<QuestionId, Reply>> = emptyMap(),
        isPutOff: Boolean = false,
        make: (Follower) -> Project,
    ) {
        picked = null
        given = Given(name, document.project, answers, isPutOff, make)
    }

    /** Works on what was answered. */
    @Composable
    fun Worked() {
        val now = given ?: return
        LaunchedEffect(now) { work() }
    }

    suspend fun work() {
        val now = given ?: return
        try {
            val source = document.toPlace.source() ?: return
            val made = withContext(Dispatchers.Default) { now.make(document.inStep.follower(now.of, source)) }
            if (document.project !== now.of) return
            val before = all.mapTo(HashSet()) { it.key }
            document.change(now.name, made)
            document.inStep.look()
            document.inStep.settle(now.of, now.answers)
            if (now.isPutOff) putOff = putOff + all.map { it.key }.filter { it !in before }
        } finally {
            given = null
        }
    }
}

/** Takes back the edit that brought [these]. */
internal fun LeftoverQuestions.undo(these: List<Leftover>) {
    putOff(these)
    document.undo.undo()
}

/** Where [one] is, on its board, which is in the view from now on. */
internal fun LeftoverQuestions.placeOf(one: Leftover): Point? {
    if (one.board.file != document.board?.file) document.show(one.board, onlySeen = true)
    val open = document.openBoard?.takeIf { it.board.file == one.board.file } ?: return null
    return one.on(open).firstOrNull()?.let { open.view.boxOf(it).center }
}

/** What stands out on [open] while it is asked about. */
internal fun LeftoverQuestions.litOn(open: OpenBoard): Set<Int> =
    asked.filter { it.board.file == open.board.file }.flatMapTo(HashSet()) { it.on(open) }

/** Leaves the copper and parts as they are for now. A net whose name is used by another gets a free one, so that this can have its own. */
internal fun LeftoverQuestions.keep(these: List<Leftover>) {
    putOff(these)
    val inUse = these.filter { (it.question as? Question.CopperLeft)?.isNameUsed == true }
    if (inUse.isEmpty()) return
    val names = listed(inUse.mapNotNull { it.net?.removePrefix("/") })
    say("Keep $names", inUse, isPutOff = true) { Reply.IsAnother }
}

/** Does what [reply] says to each of [these], as one step called [name], with what it needs to be [made] for it. */
internal fun LeftoverQuestions.say(
    name: String,
    these: List<Leftover>,
    made: (Leftover) -> Set<ChangeId> = { emptySet() },
    isPutOff: Boolean = false,
    reply: (Leftover) -> Reply?,
) {
    val said = these.groupBy { it.board }.mapValues { (_, ofBoard) ->
        val answers = ofBoard.mapNotNull { one -> reply(one)?.let { one.question.id to it } }
        Said(answers.toMap(), ofBoard.flatMapTo(HashSet(), made))
    }
    give(name, said.entries.associate { (board, of) -> board.file to of.answers }, isPutOff) { it.followed(said) }
}

/** Puts what is left of a net on [net]. */
internal fun LeftoverQuestions.putOn(these: List<Leftover>, net: String) = say("Put on ${net.removePrefix("/")}", these, {
    if (it.question is Question.AreaOnSeveral) it.question.holds else emptySet()
}) { Reply.IsNet(net) }

/** Opens a panel to choose which of [nets] [these] go on, or of all in the schematic. */
internal fun LeftoverQuestions.choose(these: List<Leftover>, nets: List<String> = these.first().step.nets) {
    document.tools.putAway()
    document.tools.jobs.now = OtherNetJob(document, these, nets)
}

/** The entry that puts the copper of [one] on another net, where that is a net that is gone. */
internal fun LeftoverQuestions.menuOf(one: Leftover?): List<MenuEntry> = if (one?.question is Question.CopperLeft) {
    listOf(MenuItem("Put on another net\u2026", TraceIcons.Tracks) { choose(listOf(one)) })
} else {
    emptyList()
}

/** The answers that a person can give, and what each does. */
internal class LeftoverAnswers(private val leftovers: LeftoverQuestions) {
    /** The answers to what is asked about [these], the likely one last. */
    fun to(these: List<Leftover>): List<Answer> {
        val isOne = these.size == 1
        val later = Answer("Later") { leftovers.putOff(these) }
        val keep = Answer("Keep") { leftovers.keep(these) }
        val names = listed(these.map { it.name }.distinct())
        fun removed() = Answer("Remove", deletes = true) {
            leftovers.say("Remove $names", these, made = {
                if (it.question is Question.Joined) it.question.holds else emptySet()
            }) { Reply.Remove }
        }
        return when (these.first().case) {
            LeftoverCase.GONE, LeftoverCase.PIN_MOVED -> listOf(keep, removed())
            LeftoverCase.DRAWN_AGAIN -> listOf(
                later,
                Answer(if (isOne) "New part" else "New parts") {
                    leftovers.say("Take $names as new", these, made = ::newParts) { Reply.IsAnother }
                },
                Answer(if (isOne) "Same part" else "Same parts") { leftovers.say("Keep $names", these) { it.question.same() } },
            )
            LeftoverCase.NAME_BACK -> listOf(
                later,
                Answer("Keep apart") { leftovers.say("Keep $names apart", these, reply = ::apart) },
                Answer(if (isOne) "Same net" else "Same nets") { leftovers.say("Keep $names", these) { it.question.same() } },
            )
            LeftoverCase.SPLIT -> toSplit(these, later)
            LeftoverCase.BOTH_CHANGED -> toBothChanged(these, names, later)
            LeftoverCase.TAKEN_OFF -> listOf(
                Answer(if (isOne) "Put it back" else "Put them back") {
                    leftovers.say("Put $names back", these, made = ::partsToPutBack) { Reply.PutBack }
                },
                Answer(if (isOne) "Leave it off" else "Leave them off") { leftovers.say("Leave $names off", these) { Reply.LeaveOut } },
            )
            LeftoverCase.MERGED -> listOf(
                if (leftovers.canUndo(these)) Answer("Undo") { leftovers.undo(these) } else later,
                Answer("Join them") {
                    leftovers.say("Join $names and ${these.first().into?.removePrefix("/")}", these, made = { it.question.holds }) { null }
                },
            )
            LeftoverCase.FOOTPRINT -> listOf(
                keep,
                Answer("Change") { leftovers.say("Change the footprint of $names", these, made = { it.question.holds }) { null } },
            )
        }
    }

    private fun toSplit(these: List<Leftover>, later: Answer): List<Answer> {
        val nets = these.first().question.netsToBe()
        fun isNet(net: String) = Answer(net.removePrefix("/")) { leftovers.putOn(these, net) }
        val other = when (nets.size) {
            2 -> isNet(nets.last())
            else -> Answer("Other net") { leftovers.choose(these, nets) }
        }
        return listOf(later, other, isNet(nets.first()))
    }

    private fun toBothChanged(these: List<Leftover>, names: String, later: Answer): List<Answer> {
        val (board, schematic) = sidesOf(these)
        val changes = { one: Leftover -> setOf((one.question as Question.BothChanged).change) }
        return listOf(
            later,
            Answer(board) {
                val taken = these.groupBy { it.board }.mapValues { (_, ofBoard) -> ofBoard.flatMapTo(HashSet(), changes) }
                leftovers.give("Take $names from the board") { follower ->
                    taken.entries.fold(follower) { now, (from, what) -> now.on(now.takenFrom(from, what)) }.project
                }
            },
            Answer(schematic) { leftovers.say("Take $names from the schematic", these, made = changes) { Reply.Schematic } },
        )
    }
}

/** The question over the view. */
@Composable
internal fun LeftoverQuestion(document: DesignDocument, modifier: Modifier) {
    val leftovers = document.leftovers
    val these = leftovers.asked.ifEmpty { return }
    val words = askedOf(these, these.singleOrNull()?.let(document::placesOf) ?: 1, document.project.head.boards.size > 1)
    // The next question takes the keyboard as this one did.
    key(these.map { it.key }) {
        Prompt(words.title, LeftoverAnswers(leftovers).to(these), modifier, about = words.about, icon = DittoIcons.Warning)
    }
}

/** The rows of the list of problems. They are never folded, as each is there to be pressed. */
@Composable
internal fun LeftoverRows(document: DesignDocument) {
    val leftovers = document.leftovers
    val all = leftovers.all.ifEmpty { return }
    val hasSeveral = document.project.head.boards.size > 1
    val items = all.map { one ->
        val (title, about) = rowOf(one, hasSeveral)
        ListItem(one.key, title, picture = { LevelIcon(isError = false) }, about = about)
    }
    ItemList(items, leftovers.picked, { key -> leftovers.pick(all.find { it.key == key }) }, menu = { key ->
        leftovers.menuOf(
            all.find {
                it.key ==
                    key
            },
        )
    })
}

/** On how many sheets of one drawing the part of [one] is. */
private fun DesignDocument.placesOf(one: Leftover): Int {
    val schematic = project.loadSchematic() ?: return 1
    val sheet = one.part?.let { schematic.keyOf(it.origin.path) }?.sheet ?: return 1
    val file = schematic.hierarchy[sheet]?.file ?: return 1
    return schematic.hierarchy.places.count { it.file == file }
}

/** What a step that can be undone calls this. */
internal val Leftover.name: String
    get() = when (val question = question) {
        is Question.Joined -> "tracks to ${question.pin.inWords}"
        is Question.PartGone -> question.reference
        is Question.BothChanged -> question.reference
        is Question.OtherFootprint -> question.reference
        is Question.TakenOff -> question.reference
        is Question.AreaOnSeveral -> question.net.removePrefix("/")
        else -> net.orEmpty().removePrefix("/")
    }

/** That the net of [one] is not the one of the same name in the schematic. */
private fun apart(one: Leftover): Reply? = when (val question = one.question) {
    is Question.OwnName -> {
        val used = one.step.nets.toHashSet()
        Reply.Keep(
            generateSequence(1) { it + 1 }.map { "${question.net}_$it" }.first {
                it !in used &&
                    one.step.content.nets.find(it) == null
            },
        )
    }
    else -> Reply.IsAnother
}

/** The changes that add the parts that are like the one that is gone. */
private fun newParts(one: Leftover): Set<ChangeId> {
    val question = one.question as Question.PartGone
    return question.like.mapNotNullTo(HashSet()) { like -> one.step.addingOf { "$it" == "${like.path}" } }
}

private fun partsToPutBack(one: Leftover): Set<ChangeId> =
    setOfNotNull(one.step.addingOf { "$it" == "${(one.question as Question.TakenOff).part}" })

/** The handles are only known where the design is read, so this looks through the parts of the schematic. */
private fun BoardStep.addingOf(isIt: (dittotrace.model.UuidPath) -> Boolean): ChangeId? = parts
    .find { part -> (part.otherIds + part.id).any { isIt(part.sheet + it) } }
    ?.let { ChangeId(ChangeId.Kind.ADD_PART, "${it.sheet + it.id}", it.footprint) }
