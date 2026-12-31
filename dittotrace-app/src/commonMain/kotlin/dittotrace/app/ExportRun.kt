package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.NoticeAction
import com.isycat.compose.ditto.Progress
import com.isycat.compose.ditto.Tone
import com.isycat.editormodule.host.systemHost
import dittotrace.board.fabrication.ExportedFile
import dittotrace.board.fabrication.step.StepProblem
import dittotrace.export.ExportResult
import dittotrace.export.ExportSet
import dittotrace.export.ExportStep
import dittotrace.export.zipped
import dittotrace.work.StopSign
import dittotrace.work.Stopped
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import toolkit.files.FilePath
import toolkit.files.FileStore
import toolkit.ui.Notice

/** Where files go that are made of a design, and what a person reads of that. */
internal interface ExportGoal {
    val doing: String
    val failed: String
    val again: String

    /** Shows what came of it, or null where nothing can be shown. It is told what to do with a reason why it did not work. */
    val show: ((onFailure: (String) -> Unit) -> Unit)? get() = null

    /** Opens what came of it, or null where that can't be done. */
    val open: ((onFailure: (String) -> Unit) -> Unit)? get() = null

    fun done(count: Int): String

    /** Takes what was [made]. Where it shows only later that this did not work, [onFailure] hears why. */
    suspend fun take(made: List<ExportedFile>, onFailure: (String) -> Unit)
}

/** To the file [target] in [files], or a download in a page: a ZIP file with all where it [isPacked]. */
internal class ToFile(private val files: FileStore, private val target: FilePath, private val isPacked: Boolean) : ExportGoal {
    override val doing get() = "Exporting ${target.name}"
    override val failed get() = "The export did not finish"
    override val again get() = "Export again"
    override val show: ((onFailure: (String) -> Unit) -> Unit)?
        get() = { onFailure: (String) -> Unit -> systemHost.reveal(target, onFailure) }.takeIf { systemHost.hasFileManager }

    override val open: ((onFailure: (String) -> Unit) -> Unit)?
        get() = openOutside?.let { open -> { onFailure: (String) -> Unit -> open(target, onFailure) } }

    override fun done(count: Int) = "Exported ${many(count, "file")}"

    override suspend fun take(made: List<ExportedFile>, onFailure: (String) -> Unit) {
        val content = if (isPacked) zipped(made) else made.single().content
        if (systemHost.downloads) systemHost.download(target.name, content) else files.write(target, content)
    }
}

/** The [count] files that are to be made, and what makes them. */
internal class Making(val count: Int, val make: suspend (stop: StopSign, hears: (ExportStep) -> Unit) -> ExportResult) {
    constructor(set: ExportSet) : this(set.files.size, { stop, hears -> set.makeWhileDrawing(stop, hears) })
}

private suspend fun ExportSet.makeWhileDrawing(stop: StopSign, hears: (ExportStep) -> Unit): ExportResult {
    if (!systemHost.downloads) return make(stop) { if (it.done < it.count) hears(it) }
    // A page has one thread, which has to draw between two files.
    val made = files.mapIndexed { i, file ->
        hears(ExportStep(file, i, files.size))
        delay(A_FRAME)
        make(file, stop)
    }
    return ExportResult(made.flatMap { it.files }, made.flatMap { it.problems })
}

private const val A_FRAME = 20L

/** Makes files as [making] says while the person works on, and tells of it in a notice over the window that shows [design]. */
internal class ExportRun(private val design: DesignDocument, private val making: Making, private val goal: ExportGoal) : Notice {
    private enum class State { WORKING, DONE, FAILED }

    private var state: State by mutableStateOf(State.WORKING)
    private var step: ExportStep? by mutableStateOf(null)

    /** What went wrong, or what is not as it should be in the files. */
    private var trouble: String by mutableStateOf("")
    private var job: Job? = null

    override val text: String
        get() = when (state) {
            State.WORKING -> goal.doing
            State.DONE -> goal.done(making.count)
            State.FAILED -> goal.failed
        }
    override val about: String
        get() = when (state) {
            State.WORKING -> step?.run {
                "${file.layer?.let(::nameOf) ?: file.path.substringAfterLast('/')}, ${done + 1} of $count files"
            }.orEmpty()
            else -> trouble
        }
    override val tone: Tone
        get() = when (state) {
            State.WORKING -> Tone.Quiet
            State.DONE -> if (trouble.isEmpty()) Tone.Good else Tone.Warning
            State.FAILED -> Tone.Failed
        }
    override val progress: Progress?
        get() = if (state == State.WORKING) Progress(step?.run { done.toFloat() / count }) else null
    override val actions: List<NoticeAction>
        get() = when (state) {
            State.WORKING -> listOf(NoticeAction("Cancel", onClick = ::cancel))
            State.DONE -> listOfNotNull(
                goal.open?.let { open -> NoticeAction("Open") { open { trouble = it } } },
                goal.show?.let { show -> NoticeAction("Show", ButtonKind.Main) { show { trouble = it } } },
            )
            State.FAILED -> listOf(NoticeAction(goal.again, ButtonKind.Main, ::start))
        }

    fun start() {
        state = State.WORKING
        step = null
        trouble = ""
        design.context?.tell(this, design)
        job = SCOPE.launch {
            attempt {
                val made = making.make(StopSign { !isActive }) { step = it }
                trouble = made.problems.inWords()
                goal.take(made.files) { reason ->
                    trouble = reason
                    state = State.FAILED
                }
            }.onSuccess { if (state == State.WORKING) state = State.DONE }.onFailure {
                // One that was stopped is put away already.
                if (it is Stopped) return@launch
                trouble = systemHost.reason(it) ?: it.message.orEmpty()
                state = State.FAILED
            }
        }
    }

    private fun cancel() {
        job?.cancel()
        design.context?.putAway(this)
    }

    private companion object {
        /** Exports go on while another tab is in front. */
        val SCOPE = CoroutineScope(SupervisorJob() + Background)
    }
}

/** What a STEP file does not show, in one line. */
private fun List<StepProblem>.inWords(): String {
    val without = filter { it.kind in NO_MODEL }.map { it.reference }.distinct().size
    return listOfNotNull(
        "The board has no closed outline, a rectangle stands for it".takeIf { any { it.kind == StepProblem.Kind.NO_OUTLINE } },
        "${many(without, "part")} without a 3D model".takeIf { without > 0 },
    ).joinToString(". ")
}

private val NO_MODEL = setOf(
    StepProblem.Kind.MODEL_MISSING,
    StepProblem.Kind.MODEL_UNREADABLE,
    StepProblem.Kind.MODEL_NOT_SOLID,
    StepProblem.Kind.MODEL_STRETCHED,
)
