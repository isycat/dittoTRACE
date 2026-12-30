package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import dittotrace.project.Project
import dittotrace.project.ProjectBoard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dittotrace.board.sync.Answer as Reply

/** Asks what becomes of things on the boards of [document] that a change of the schematic left there or broke. */
internal class LeftoverQuestions(private val document: DesignDocument) {
    /** All that waits for an answer. */
    val all: List<Leftover> get() = leftoversOf(document.project.head.boards, document.inStep.steps)

    /** The one whose row was pressed. */
    var picked: Pair<String, QuestionId>? by mutableStateOf(null)
        private set

    /** What was put off. It is asked again when its board is opened. */
    private var putOff: Set<Pair<String, QuestionId>> by mutableStateOf(emptySet())

    /** What was answered and is being done, with the name of the step that it is. */
    private var given: Given? by mutableStateOf(null)

    private class Given(val name: String, val of: Project, val make: (Follower) -> Project)

    /** Those that are asked about now, all in one question, or none. */
    val asked: List<Leftover>
        get() {
            // What the person is doing now is asked about first, and one thing at a time.
            val isOther = document.boardJoins.asked != null || document.footprintQuestion.asked != null || document.sheetJoins.drag != null
            if (isOther || !document.isAtRest || given != null) return emptyList()
            val all = all
            all.find { it.key == picked }?.let { return listOf(it) }
            return if (OPENS_BY_ITSELF) askedFirst(all.filter { it.key !in putOff }) else emptyList()
        }

    /** Asks about [one], and shows where it is. */
    fun pick(one: Leftover?) {
        picked = one?.key
        if (one == null) return
        if (one.board.file != document.board?.file) document.show(one.board)
        val open = document.openBoard?.takeIf { it.board.file == one.board.file } ?: return
        val place = one.on(open).firstOrNull()?.let { open.view.boxOf(it).center } ?: return
        document.sight.lookAt(place)
        document.small.board.lookAt(place)
    }

    /** What stands out on [open] while it is asked about. */
    fun litOn(open: OpenBoard): Set<Int> = asked.filter { it.board.file == open.board.file }.flatMapTo(HashSet()) { it.on(open) }

    fun putOff(these: List<Leftover>) {
        picked = null
        putOff = putOff + these.map { it.key }
    }

    /** Leaves the copper and parts as they are for now. A net whose name is used by another gets a free one, so that this can have its own. */
    fun keep(these: List<Leftover>) {
        putOff(these)
        val inUse = these.filter { (it.question as? Question.CopperLeft)?.isNameUsed == true }
        if (inUse.isNotEmpty()) say("Keep ${listed(inUse.mapNotNull { it.net?.removePrefix("/") })}", inUse) { Reply.IsAnother }
    }

    /** Does what [reply] says to each of [these], as one step called [name], with what it needs to be [made] for it. */
    fun say(name: String, these: List<Leftover>, made: (Leftover) -> Set<ChangeId> = { emptySet() }, reply: (Leftover) -> Reply?) {
        val said = these.groupBy { it.board }.mapValues { (_, ofBoard) ->
            val answers = ofBoard.mapNotNull { one -> reply(one)?.let { one.question.id to it } }
            Said(answers.toMap(), ofBoard.flatMapTo(HashSet(), made))
        }
        give(name) { it.followed(said) }
    }

    fun give(name: String, make: (Follower) -> Project) {
        picked = null
        given = Given(name, document.project, make)
    }

    /** Works on what was answered. */
    @Composable
    fun Worked() {
        val board = document.board?.file
        // What was put off comes up again as its board is opened.
        LaunchedEffect(board) { putOff = putOff.filterTo(HashSet()) { it.first != board } }
        val now = given ?: return
        LaunchedEffect(now) { work() }
    }

    suspend fun work() {
        val now = given ?: return
        try {
            val source = document.toPlace.source() ?: return
            val made = withContext(Dispatchers.Default) { now.make(Follower(now.of, source, document.inStep.libraries())) }
            if (document.project === now.of) document.change(now.name, made)
            document.inStep.look()
        } finally {
            given = null
        }
    }

    /** Puts what is left of a net on [net]. */
    fun putOn(one: Leftover, net: String) = say("Put on ${net.removePrefix("/")}", listOf(one), {
        if (it.question is Question.AreaOnSeveral) it.question.holds else emptySet()
    }) { Reply.IsNet(net) }

    /** Opens a panel to choose which of [nets] [one] goes on, or of all in the schematic. */
    fun choose(one: Leftover, nets: List<String> = one.step.nets) {
        document.tools.putAway()
        document.tools.jobs.now = OtherNetJob(document, one, nets)
    }
    companion object {
        /**
         * Whether a question comes up without anybody pressing its row. It has to wait until the shared `Prompt` can leave the keyboard
         * where it is: an Enter meant for something else would remove tracks.
         */
        const val OPENS_BY_ITSELF = false
    }
}

/** The entry that puts the copper of [one] on another net, where that is a net that is gone. */
internal fun LeftoverQuestions.menuOf(one: Leftover?): List<MenuEntry> = if (one?.question is Question.CopperLeft) {
    listOf(MenuItem("Put on another net\u2026", TraceIcons.Tracks) { choose(one) })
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
            LeftoverCase.SPLIT -> toSplit(these.first(), later)
            LeftoverCase.BOTH_CHANGED -> toBothChanged(these, names, later)
            LeftoverCase.TAKEN_OFF -> listOf(
                Answer(if (isOne) "Put it back" else "Put them back") {
                    leftovers.say("Put $names back", these, made = ::partsToPutBack) { Reply.PutBack }
                },
                Answer(if (isOne) "Leave it off" else "Leave them off") { leftovers.say("Leave $names off", these) { Reply.LeaveOut } },
            )
            LeftoverCase.FOOTPRINT -> listOf(
                keep,
                Answer("Change") { leftovers.say("Change the footprint of $names", these, made = { it.question.holds }) { null } },
            )
        }
    }

    private fun toSplit(one: Leftover, later: Answer): List<Answer> {
        val nets = one.question.netsToBe()
        fun isNet(net: String) = Answer(net.removePrefix("/")) { leftovers.putOn(one, net) }
        val other = when (nets.size) {
            2 -> isNet(nets.last())
            else -> Answer("Other net") { leftovers.choose(one, nets) }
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
    val words = askedOf(these, these.singleOrNull()?.let(document::placesOf) ?: 1)
    Prompt(words.title, LeftoverAnswers(leftovers).to(these), modifier, about = words.about, icon = DittoIcons.Warning)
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
