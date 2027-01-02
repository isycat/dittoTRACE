package dittotrace.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.CountBadge
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Icon
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.ViewLabel
import com.isycat.compose.ditto.ViewLabelKind
import dittotrace.board.checks.Violation
import dittotrace.board.rules.BoardCheck
import dittotrace.geometry.Point
import dittotrace.model.Severity
import dittotrace.painting.FlatEye
import dittotrace.painting.Kept

/** The list of problems and what is known of the chosen one. There is neither while there are none. */
internal fun problemPanels(document: DesignDocument, open: OpenBoard): List<PanelSpec> {
    val problems = document.problems
    val waiting = document.leftovers.all.size
    if (problems.all.size + waiting == 0) return emptyList()
    val list = PanelSpec(
        PROBLEMS,
        "Problems",
        onRename = null,
        actions = {
            CountBadge(problems.all.size + waiting, asks = problems.errors > 0)
            IconButton(DittoIcons.Refresh, "Check again", problems::check, enabled = !problems.isChecking, why = "it is being checked")
        },
    ) {
        LeftoverRows(document)
        if (problems.all.isNotEmpty()) ProblemList(problems, open, document.sight)
    }
    val chosen = problems.chosen ?: return listOf(list)
    val one = PanelSpec(PROBLEM, chosen.check.words, onRename = null, icon = chosen.icon) { ProblemPanel(chosen, document, open) }
    return listOf(list, one)
}

/** The things that this is about, as the board knows them. */
internal val Violation.handles: List<Int> get() = items.map { it.handle }

private val Violation.icon get() = if (severity == Severity.ERROR) DittoIcons.Error else DittoIcons.Warning

@Composable
private fun ProblemList(problems: BoardProblems, open: OpenBoard, sight: BoardSight) {
    val board = open.view.board
    val rows =
        remember(problems.all, board) { problems.all.map { ProblemRow(it.check.words, it.where(board), it.severity == Severity.ERROR) } }
    ProblemRows(
        rows,
        problems.all.indexOfFirst {
            it === problems.chosen
        }.takeIf { it >= 0 },
        onLight = { places -> sight.pointed = Kept(places.flatMapTo(HashSet()) { problems.all.getOrNull(it)?.handles.orEmpty() }) },
    ) { problems.choose(it?.let(problems.all::getOrNull)) }
}

@Composable
private fun ProblemPanel(problem: Violation, document: DesignDocument, open: OpenBoard) {
    val problems = document.problems
    LaunchedEffect(problem) { problems.findFix() }
    val board = open.view.board
    Column {
        PropertyRows {
            problem.unequal?.let { return@PropertyRows UnequalRows(it, document) }
            val shortfall = problem.shortfall
            if (shortfall == null) {
                if (problem.check.isUnnamed || problem.check == BoardCheck.SKEW) Text(problem.text, Modifier.padding(bottom = 4.dp))
            } else {
                PropertyRow("Gap".takeIf { problem.span != null } ?: "Now") {
                    MeasuredText(
                        "${shortfall.has} mm",
                        style = Ditto.type.body.copy(fontWeight = FontWeight.SemiBold),
                        color = Ditto.colors.error,
                    )
                }
                PropertyRow("Needs") { MeasuredText("${shortfall.needs} mm") }
                PropertyRow("Rule") { Text(shortfall.rule, Modifier.weight(1f)) }
            }
            problem.items.distinct().take(2).forEachIndexed { i, key ->
                PropertyRow(if (i == 0) "First" else "Second") {
                    Text(board.nameOf(key, ", "), Modifier.weight(1f))
                    Button("Select", { document.tools.choice.choose(setOf(key.handle)) }, kind = ButtonKind.Text)
                }
            }
            problems.fix?.let { fix ->
                val (what, act) = fix.inWords(board, problem)
                PropertyRow("Fix") {
                    Text(what, Modifier.weight(1f))
                    Button(act, problems::mend, kind = ButtonKind.Text)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.End) { Button("Allow this one", problems::allow) }
    }
}

/** What stands on the board as words: the chosen problem, or what a job there adds. */
@Composable
internal fun BoxScope.OnTheBoard(document: DesignDocument) {
    val job = document.tools.job?.takeIf { document.tools.isBusy }
    val eye = document.sight.eye ?: return
    if (job == null) {
        ProblemMark(document)
        SketchOnView(document.tools.sketcher, eye, document.panelsShown)
        return
    }
    if (job is SwapJob) for ((at, text) in job.labels()) LabelAt(at, eye, text, ViewLabelKind.Name)
    if (job is StepJob) {
        for ((at, text, isOn) in job.labels()) LabelAt(at, eye, text, if (isOn) ViewLabelKind.Target else ViewLabelKind.Name, 0.dp)
    }
    if (job is LengthJob) for ((at, text) in job.labels()) LabelAt(at, eye, text, ViewLabelKind.Target, OVER_WAVES)
    if (job is EqualJob) for ((at, text) in job.labels()) LabelAt(at, eye, text, ViewLabelKind.Target, OVER_WAVES)
}

/** The ring around the chosen problem on the board, with what is wrong above it. */
@Composable
private fun BoxScope.ProblemMark(document: DesignDocument) {
    val problem = document.problems.chosen ?: return
    val eye = document.sight.eye ?: return
    val colour = Ditto.colors.error
    Canvas(Modifier.fillMaxSize()) { drawCircle(colour, RING.toPx(), at(problem.at, eye), style = Stroke(2.dp.toPx())) }
    LabelAt(problem.at, eye, problem.label, ViewLabelKind.Fault)
}

/** A label over [at] as [eye] sees it. */
@Composable
private fun BoxScope.LabelAt(at: Point, eye: FlatEye, text: String, kind: ViewLabelKind, above: Dp = OVER_THE_RING) {
    val (x, y) = eye.placeOf(at)
    val density = LocalDensity.current
    ViewLabel(
        text,
        Modifier.align(Alignment.Center).offset(with(density) { x.toFloat().toDp() }, with(density) { y.toFloat().toDp() } - above),
        kind,
    )
}

/** How many there are, as "2 errors, 2 warnings", or null where there are none. */
internal fun BoardProblems.inWords(): String? = listOf(errors to "error", all.size - errors to "warning").filter {
    it.first > 0
}.joinToString(", ") { many(it.first, it.second) }.ifEmpty { null }

private val RING = 46.dp
private val OVER_THE_RING = 63.dp
private val OVER_WAVES = 32.dp
