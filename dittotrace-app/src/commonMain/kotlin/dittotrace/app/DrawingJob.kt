package dittotrace.app

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.LoadingMark
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NoticeBar
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.ScrollColumn
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import dittotrace.board.BoardShape
import dittotrace.drawing.files.ReadDrawing
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.painting.FlatEye
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Brings the drawing in [file] onto the board of [document], or onto the sheet that is in the view. It is seen there before. */
internal class DrawingJob(private val document: DesignDocument, private val file: DrawingFile) : BoardJob {
    private val open: OpenBoard? = document.openBoard.takeIf { document.side.showsBoard }

    /** Whether it comes onto a sheet, whose drawings are on no layer. */
    val isOnSheet: Boolean = !document.side.showsBoard
    private val path: String? = document.sheets.shown?.view?.place?.file

    var wish: DrawingWish by mutableStateOf(usual())

    /** The layers that the drawing has. */
    var layers: List<String> by mutableStateOf(emptyList())
        private set

    /** What of the drawing would come, or null while it is read. */
    var taken: DrawingTaken? by mutableStateOf(null)
        private set

    /** What is said of it: what could not be read, or why nothing could. */
    var notices: List<String> by mutableStateOf(emptyList())
        private set
    private var placed: PlacedBlock? by mutableStateOf(null)

    private val middle: Point = if (isOnSheet) {
        val eye = document.sheets.shown?.let { document.sheets[it.view.path].eye }
        SHEET_GRID.nearest(eye?.middle ?: Point.ZERO)
    } else {
        document.sight.eye?.middle ?: Point.ZERO
    }

    override val shown: OpenBoard? get() = placed?.open
    override val isOfDesign: Boolean get() = isOnSheet
    override val outlines: List<Box> get() = listOfNotNull(taken?.box?.takeIf { !isOnSheet && !it.isEmpty })
    override val status: List<String> get() = listOf(file.file)

    val canApply: Boolean get() = taken?.graphics?.isNotEmpty() == true && (placed != null || isOnSheet)

    /** Lines for cutting are the outline of a board that has none. A picture comes onto the print. */
    private fun usual(): DrawingWish {
        val hasOutline = open?.view?.board?.all<BoardShape>()?.any { it.layer == Layer.EDGE_CUTS } == true
        val layer = when {
            !file.isOfLines -> if (document.sight.layer.isBack) Layer.BACK_SILK else Layer.FRONT_SILK
            hasOutline -> Layer.DRAWINGS
            else -> Layer.EDGE_CUTS
        }
        return DrawingWish(layer, isOutline = file.isOfLines, lineWidth = LINE, isMirrored = layer.isBack)
    }

    /** Has it on [layer], turned over where that is seen from the back. */
    fun put(layer: Layer) {
        wish = wish.copy(layer = layer, isMirrored = if (layer.isBack != wish.layer.isBack) layer.isBack else wish.isMirrored)
    }

    /** What stands in the file, once it was read. */
    private var text: String? = null

    override suspend fun work() = snapshotFlow { wish }.collectLatest(::take)

    /** Takes from the drawing what the person [wish]es. */
    suspend fun take(wish: DrawingWish) {
        val text = text ?: attemptReading { file.text() }?.also { text = it } ?: return
        val read = attemptReading { withContext(Dispatchers.Default) { file.shapes(text, onSheet(wish)) } } ?: return
        layers = read.layers
        val now = withContext(Dispatchers.Default) { DrawingTaken(file.name, read, wish, middle) }
        show(now)
        notices = read.notices.map(::inWords) + listOfNotNull(NOTHING.takeIf { now.graphics.isEmpty() })
    }

    private fun onSheet(wish: DrawingWish) = if (!isOnSheet) {
        wish.use
    } else {
        // An outline of a sheet is as wide as the lines of its symbols.
        wish.use.copy(unitsPerMillimetre = SHEET_UNITS, isOutline = wish.isOutline, lineWidth = 0)
    }

    private suspend fun show(now: DrawingTaken) {
        val board = open
        if (board != null) {
            placed = withContext(Dispatchers.Default) { now.on(board) }
        } else {
            val with = withContext(Dispatchers.Default) { schematicWith(now) }
            document.sheets.trial = with?.let { document.sheets.read?.with(it) }
        }
        taken = now
    }

    private fun schematicWith(now: DrawingTaken) = path?.let { path -> document.project.loadSchematic()?.let { now.on(it, path) } }

    /** What [read] gives, or null after it was said why that is nothing. */
    private suspend fun <T : Any> attemptReading(read: suspend () -> T): T? = try {
        read()
    } catch (stopped: CancellationException) {
        throw stopped
    } catch (@Suppress("TooGenericExceptionCaught") problem: Exception) {
        // A file of another program can be wrong in any way.
        taken = null
        placed = null
        notices = listOf("${file.file} could not be read", problem.message.orEmpty()).filter { it.isNotEmpty() }
        null
    }

    fun apply() {
        val now = taken ?: return
        val name = "Import ${file.name}"
        val board = placed
        val schematic = if (isOnSheet) schematicWith(now) else null
        cancel()
        if (schematic != null) {
            document.sheetTools.choice.run { choose(keep(name, schematic)) }
        } else if (board != null) {
            document.change(name, board.open)
            document.tools.choice.choose(board.items)
            if (wish.byHand) document.tools.choice.takeNew(name, middle)
        }
    }

    override fun cancel() {
        if (isOnSheet) document.sheets.trial = null
        document.tools.jobs.leave(this)
    }

    @Composable
    override fun Panel() = OneOffPanel(
        DrawingFile.TITLE,
        ::apply,
        ::cancel,
        main = "Add drawing",
        icon = DittoIcons.Image,
        enabled = canApply,
        why = notices.firstOrNull() ?: "The drawing is still being read",
    ) {
        if (taken == null && notices.isEmpty()) LoadingMark(Modifier.align(Alignment.CenterHorizontally))
        if (taken != null) DrawingRows(this@DrawingJob, open?.view?.board?.layers?.enabled?.toList().orEmpty())
        if (notices.isNotEmpty()) NoticeBar(notices.first(), about = notices.drop(1).joinToString(" "), inPanel = true)
    }

    private companion object {
        const val NOTHING = "Nothing of it is taken"

        /** Lines that have no width are 0.1 mm wide, as those of an outline. */
        const val LINE = 100_000

        /** Ten thousand in each millimetre of a sheet. */
        const val SHEET_UNITS = 10_000
    }
}

private val FlatEye.middle: Point get() = Point((x * units).roundToInt(), (y * units).roundToInt())

/** How the drawing of [job] comes in, onto one of the [layers] of the board. */
@Composable
private fun DrawingRows(job: DrawingJob, layers: List<Layer>) {
    val wish = job.wish
    PropertyRows {
        if (!job.isOnSheet) {
            PropertyRow("Layer") {
                SelectField(layers.map { Option(it, nameOf(it)) }, wish.layer, job::put, "Layer", Modifier.weight(1f))
            }
        }
        if (job.isOnSheet || wish.layer != Layer.EDGE_CUTS) {
            PropertyRow("Take") {
                PanelChoice(listOf(Choice(true, "Lines"), Choice(false, "Filled")), wish.isOutline, {
                    job.wish = wish.copy(isOutline = it)
                })
            }
        }
        if (!job.isOnSheet) {
            PropertyRow("Line width") {
                NumberField(wish.lineWidth / FlatEye.BOARD_UNITS, {
                    job.wish = wish.copy(lineWidth = (it * FlatEye.BOARD_UNITS).roundToInt())
                }, "Line width", Modifier.weight(1f), unit = Measure.Millimetres, step = WIDTH_STEP, limits = Limits(0.0, WIDEST))
            }
        }
        PropertyRow("Scale", about = job.sizeInWords()) {
            NumberField(wish.scale * PERCENT, {
                job.wish = wish.copy(scale = it / PERCENT)
            }, "Scale", Modifier.weight(1f), unit = Measure.Percent, limits = Limits(LEAST, MOST))
        }
        PropertyRow("Place") {
            PanelChoice(listOf(Choice(true, "By hand"), Choice(false, "As in the file")), wish.byHand, {
                job.wish = wish.copy(byHand = it)
            })
        }
        SwitchRow("Mirrored", wish.isMirrored, { job.wish = wish.copy(isMirrored = it) })
    }
    if (job.layers.size > 1) DrawingLayers(job)
}

/** Which layers of the drawing come along. */
@Composable
private fun DrawingLayers(job: DrawingJob) = ScrollColumn(Modifier.fillMaxWidth().heightIn(max = 184.dp)) {
    PropertyRows {
        for (layer in job.layers) {
            SwitchRow(layer.ifEmpty { "Without a layer" }, layer !in job.wish.without, { on ->
                job.wish = job.wish.run { copy(without = if (on) without - layer else without + layer) }
            })
        }
    }
}

/** What a reader told in the names of its format, as a person says it. */
private fun inWords(notice: String): String =
    if (TEXTS.any(notice::startsWith)) "Texts were left out. Turn them into paths in the drawing first." else notice

/** What texts are called in SVG and DXF files. */
private val TEXTS = listOf("<text>", "TEXT", "MTEXT")

/** How large the drawing comes out, as `52.4 × 30 mm`. */
private fun DrawingJob.sizeInWords(): String {
    val box = taken?.box?.takeIf { !it.isEmpty } ?: return ""
    val unit = if (isOnSheet) FlatEye.SHEET_UNITS else FlatEye.BOARD_UNITS
    fun shown(length: Long) = shortMillimetres((length / unit * FlatEye.BOARD_UNITS).roundToInt()).removeSuffix(" mm")
    return "${shown(box.width)} × ${shown(box.height)} mm"
}

private const val PERCENT = 100.0
private const val LEAST = 0.1
private const val MOST = 100_000.0
private const val WIDTH_STEP = 0.05
private const val WIDEST = 10.0
