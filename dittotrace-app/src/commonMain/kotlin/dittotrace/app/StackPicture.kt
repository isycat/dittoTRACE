package dittotrace.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Text
import dittotrace.board.Board
import dittotrace.board.StackLayer
import kotlin.math.roundToInt

/** The stack of the board from the side, with a via through it, beside the list of its layers. */
@Composable
internal fun StackBeside(design: DesignDocument, modifier: Modifier) = BoxWithConstraints(modifier) {
    val edits = remember(design.project, design.board) { RulesEdits(design) }
    val board = remember(edits) { edits.board } ?: return@BoxWithConstraints
    // In a narrower window the picture comes nearer to the list, and goes where it would cover that.
    val left = minOf(PICTURE_AT, maxWidth - SIDE_VIEW)
    if (left < LIST_END) return@BoxWithConstraints
    val via = remember(edits) { NetGroups.of(edits.classes, emptyList()).first().sizes.run { viaDiameter to viaDrill } }
    Box(Modifier.offset(x = left).verticalScroll(rememberScrollState())) { StackPicture(design, board, via) }
}

/** The layers that the picture shows, each with how far down it begins. How high one is tells what it is, and not how thick. */
internal class StackBands(layers: List<StackLayer>) {
    val all: List<Pair<StackLayer, Int>>
    val end: Int

    init {
        var top = TOP
        all = layers.filter { it.kind != StackLayer.Kind.SOLDER_PASTE }.map { layer -> (layer to top).also { top += layer.height } }
        end = top
    }

    val copper = all.filter { (layer, _) -> layer.kind == StackLayer.Kind.COPPER }

    /** From where to where what counts for the thickness goes, which print doesn't. */
    val measured: IntRange = all.filter { (layer, _) -> layer.hasThickness }.let { counted ->
        if (counted.isEmpty()) TOP..end else counted.first().second..counted.last().let { (layer, top) -> top + layer.height }
    }

    companion object {
        const val TOP = 96

        val StackLayer.height: Int
            get() = when (kind) {
                StackLayer.Kind.COPPER -> COPPER
                StackLayer.Kind.SOLDER_MASK -> MASK
                StackLayer.Kind.SILKSCREEN -> PRINT
                else -> if (typeName == "prepreg") PREPREG else CORE
            }

        const val COPPER = 14
        private const val MASK = 8
        private const val PRINT = 6
        private const val PREPREG = 30
        private const val CORE = 110
    }
}

@Composable
private fun StackPicture(design: DesignDocument, board: Board, via: Pair<Int?, Int?>) {
    val bands = remember(board) { StackBands(board.stackup.layers) }
    val thickness = shortMillimetres((board.stackup.thickness.toDouble() / SHOWN).roundToInt() * SHOWN)
    val colours = Ditto.colors
    Box(Modifier.size(SIDE_VIEW, (bands.end + BELOW).dp).semantics { contentDescription = "The stack from the side, $thickness thick" }) {
        Canvas(Modifier.matchParentSize()) {
            for ((layer, top) in bands.all) {
                val colour = if (layer.isInsulation) INSULATION else design.swatch(layer)
                band(LEFT, top, WIDTH, with(StackBands) { layer.height }, colour)
            }
            if (bands.copper.isNotEmpty()) via(bands.copper.first().second, bands.copper.last().second + VIA_END, colours.surface)
            thickness(bands.measured, colours.outline)
        }
        val middle = Alignment.CenterStart
        for ((layer, top) in bands.copper) {
            Words(board.nameOf(layer), NAMES..<NAMES_END, top + StackBands.COPPER / 2, middle, colours.onSurfaceVariant)
        }
        val (size, drill) = via
        if (size != null && drill != null) {
            val words = "Via, ${shortMillimetres(size)}, drill ${shortMillimetres(drill)}"
            Words(words, LEFT..<LEFT + WIDTH, bands.end + VIA_WORDS, Alignment.Center, colours.onSurfaceVariant)
        }
        val along = (bands.measured.first + bands.measured.last) / 2
        Words(thickness, -BEFORE..<-TO_TOTAL, along, Alignment.CenterEnd, colours.onSurface)
    }
}

/** Some [words] [from] where to where, their middle at [middle]. */
@Composable
private fun Words(words: String, from: IntRange, middle: Int, align: Alignment, colour: Color) =
    Box(Modifier.offset((from.first + BEFORE).dp, (middle - LINE / 2).dp).size(from.count().dp, LINE.dp), align) {
        Text(words, style = Ditto.type.small.copy(fontSize = 11.sp), color = colour)
    }

private fun DrawScope.band(left: Int, top: Int, width: Int, height: Int, colour: Color) =
    drawRect(colour, Offset((left + BEFORE).dp.toPx(), top.dp.toPx()), Size(width.dp.toPx(), height.dp.toPx()))

/** A via from [first] down to [last], through which the [ground] is seen. */
private fun DrawScope.via(first: Int, last: Int, ground: Color) {
    val high = last - first
    band(VIA_MIDDLE - HOLE / 2, first, HOLE, high, ground)
    band(VIA_MIDDLE - HOLE / 2 - WALL, first, WALL, high, PLATING)
    band(VIA_MIDDLE + HOLE / 2, first, WALL, high, PLATING)
    for (ring in listOf(first, last)) band(VIA_MIDDLE - RING / 2, ring - RING_HIGH / 2, RING, RING_HIGH, PLATING)
}

/** The line that measures from the first to the last of [ends], with an arrow at each. */
private fun DrawScope.thickness(ends: IntRange, colour: Color) {
    fun at(x: Int, y: Int) = Offset((x + BEFORE).dp.toPx(), y.dp.toPx())
    val thin = 1.dp.toPx()
    drawLine(colour, at(MEASURE, ends.first), at(MEASURE, ends.last), thin)
    for ((end, inward) in listOf(ends.first to ARROW, ends.last to -ARROW)) {
        drawLine(colour, at(MEASURE - TICK, end), at(MEASURE + TICK_TO_STACK, end), thin)
        val corners = listOf(at(MEASURE, end), at(MEASURE - ARROW_SIDE, end + inward), at(MEASURE + ARROW_SIDE, end + inward))
        val arrow = Path().apply {
            corners.forEachIndexed { i, corner -> if (i == 0) moveTo(corner.x, corner.y) else lineTo(corner.x, corner.y) }
            close()
        }
        drawPath(arrow, colour)
    }
}

private val INSULATION = Color(0xFF3B3930)
private val PLATING = Color(0xFFCDB98A)

/** Where the picture begins beside the page, and where the list of layers ends. */
private val PICTURE_AT = 916.dp
private val LIST_END = 888.dp
private val SIDE_VIEW = 360.dp

// The parts of the picture, in dp. The total stands before what the others are counted from.
private const val BEFORE = 60
private const val LEFT = 20
private const val WIDTH = 190
private const val NAMES = 222
private const val NAMES_END = 300
private const val LINE = 16
private const val BELOW = 56
private const val VIA_WORDS = 18
private const val VIA_MIDDLE = 115
private const val VIA_END = 8
private const val HOLE = 38
private const val WALL = 6
private const val RING = 78
private const val RING_HIGH = 4
private const val MEASURE = 4
private const val TICK = 8
private const val TICK_TO_STACK = 10
private const val ARROW = 8
private const val ARROW_SIDE = 3
private const val TO_TOTAL = 10

/** The whole thickness is shown to 0.01 mm. */
private const val SHOWN = 10_000
