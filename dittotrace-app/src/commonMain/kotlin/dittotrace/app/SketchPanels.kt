package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.isycat.compose.ditto.Action
import com.isycat.compose.ditto.ActionRow
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NameLook
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.ReadValue
import com.isycat.compose.ditto.SwitchRow
import com.isycat.compose.ditto.Text
import dittotrace.app.sketch.SketchState
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Kind
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.painting.FlatEye

/** What is picked in the sketch of [open] and the constraints about that, or else all of them, as dittoCAD's panels have it. A curve by itself has [own] rows too. */
internal fun sketchPanels(open: OpenSketch, own: @Composable (BoardShape) -> Unit): List<PanelSpec> {
    val scene = open.scene ?: return emptyList()
    val picked = open.picks.all
    val names = SketchNames(scene)
    val about = if (picked.isEmpty()) names.told else names.told.filter { it.isAbout(picked, scene) }
    return listOfNotNull(
        PanelSpec(SKETCH, "Sketch", onRename = null, icon = ToolIcons.Draw) { SketchState(open, scene, names, isAlone = picked.isEmpty()) },
        PanelSpec(PICKED, names.title(picked), onRename = null) { Picks(open, scene, names, picked, own) }.takeIf { picked.isNotEmpty() },
        PanelSpec(
            CONSTRAINTS,
            "Constraints",
            onRename = null,
            actions = { Caption("${about.size}") },
        ) { Constraints(open, scene, names, about) }.takeIf { about.isNotEmpty() },
    )
}

/** Whether this is picked itself, or holds something that is, or an end of a curve that is. */
private fun Constraint.isAbout(picked: List<SketchPick>, scene: SketchScene): Boolean {
    val curves = picked.filterIsInstance<SketchPick.Curve>().map { it.id }
    val points = curves.flatMap(scene::pointsOf) + picked.filterIsInstance<SketchPick.End>().mapNotNull(scene::pointOf)
    return SketchPick.Tie(id) in picked || members.any { member -> member.id in curves || points.any { member in it.members } }
}

private fun SketchNames.title(picked: List<SketchPick>): String {
    picked.singleOrNull()?.let { return one(it) }
    val counts = listOf(
        "point" to picked.count { it is SketchPick.End || it == SketchPick.Origin },
        "curve" to picked.count { it is SketchPick.Curve },
        "constraint" to picked.count { it is SketchPick.Tie },
        "region" to picked.count { it is SketchPick.Region },
    )
    return counts.filter { it.second > 0 }.joinToString { (word, count) -> "$count $word${if (count > 1) "s" else ""}" }
}

@Composable
private fun Picks(
    open: OpenSketch,
    scene: SketchScene,
    names: SketchNames,
    picked: List<SketchPick>,
    own: @Composable (BoardShape) -> Unit,
) = Rows {
    if (picked.any { it !is SketchPick.Region && it != SketchPick.Origin }) {
        ActionRow(listOf(Action("Delete", DittoIcons.Delete, ButtonKind.Delete) { open.delete() }))
    }
    val curves = picked.mapNotNull { pick -> (pick as? SketchPick.Curve)?.let { scene.shape(it.id) } }
    if (curves.isNotEmpty()) SwitchRow("Construction", curves.all { it.isConstruction }, { open.toggleConstruction() })
    val regions = scene.regions.filter { SketchPick.Region(it.name) in picked }
    val alone = picked.singleOrNull()
    when {
        regions.isNotEmpty() && regions.size == picked.size -> Unit
        alone != null -> OnePick(open, scene, alone, own)
        else -> ItemList(
            picked.filter { it !is SketchPick.Tie && it !is SketchPick.Region }.map { pick ->
                ListItem(pick, names.one(pick), settings = { OnePick(open, scene, pick, null) }, open = true)
            },
            picked = null,
            onPick = {},
        )
    }
}

internal fun SketchNames.one(pick: SketchPick): String = when (pick) {
    is SketchPick.End -> scene.pointOf(pick)?.let { point(it.at) } ?: "Point"
    is SketchPick.Curve -> scene.shape(pick.id)?.let(::curve) ?: "Curve"
    is SketchPick.Tie -> scene.ties.find { it.id == pick.id }?.let(::constraint) ?: "Constraint"
    is SketchPick.Region -> "Region"
    SketchPick.Origin -> "Origin"
}

@Composable
private fun OnePick(open: OpenSketch, scene: SketchScene, pick: SketchPick, own: (@Composable (BoardShape) -> Unit)?) = Rows {
    when (pick) {
        is SketchPick.End -> scene.pointOf(pick)?.let { point ->
            OfPoint(scene, point.at, point.state, point.members.mapTo(HashSet()) { it.id }.size)
        }
        SketchPick.Origin -> OfPoint(scene, scene.board.origin, SketchState.DEFINED, 0)
        is SketchPick.Curve -> scene.shape(pick.id)?.let { shape ->
            OfCurve(open, scene, shape)
            own?.invoke(shape)
        }
        is SketchPick.Tie, is SketchPick.Region -> Unit
    }
}

@Composable
private fun OfPoint(scene: SketchScene, at: Point, state: SketchState, curves: Int) {
    Freedom(state)
    val (across, up) = scene.fromOrigin(at)
    Read("X", "${lengthWords(across)} mm")
    Read("Y", "${lengthWords(up)} mm")
    if (curves > 0) Read("Curves", "$curves")
}

@Composable
private fun OfCurve(open: OpenSketch, scene: SketchScene, shape: BoardShape) {
    Freedom(if (scene.canMove(shape.id)) SketchState.FREE else SketchState.DEFINED)
    fun at(point: Point) = scene.fromOrigin(point).let { (across, up) -> "${lengthWords(across)}, ${lengthWords(up)} mm" }
    val kind = if (shape.figure is Figure.Segment) Kind.FIXED_LENGTH else Kind.FIXED_RADIUS
    val held = scene.ties.find { tie -> tie.kind == kind && tie.members.size == 1 && tie.members[0].id == shape.id }
    val key = SizeKey(held?.id, shape.id.takeIf { held == null })
    when (val figure = shape.figure) {
        is Figure.Segment -> {
            SizeRow("Length", figure.start.distance(figure.end) / FlatEye.BOARD_UNITS, held?.sum) { value, sum ->
                open.answer(key, value, sum)
            }
            Read("Angle", angleWords(figure.start.degreesTo(figure.end)))
            Read("Start", at(figure.start))
            Read("End", at(figure.end))
        }
        is Figure.Circle, is Figure.Arc -> {
            val radius = figure.roundness / FlatEye.BOARD_UNITS
            SizeRow("Radius", radius, held?.sum) { value, sum -> open.answer(key, value, sum) }
            figure.middle?.let { Read("Centre", at(it)) }
            if (figure is Figure.Arc) {
                val sweep = figure.turn
                Read("Sweep", angleWords(sweep))
                Read("Length", "${lengthWords(sweep * DEGREE * radius)} mm")
            }
        }
        else -> Unit
    }
}

/** Each constraint of [about] by what it holds, its size to be typed. */
@Composable
private fun Constraints(open: OpenSketch, scene: SketchScene, names: SketchNames, about: List<Constraint>) = ItemList(
    about.map { tie ->
        val size = tie.value?.takeIf { tie.kind.hasLength || tie.kind.hasAngle }
        val word = when {
            tie.isGap -> "Distance"
            tie.kind == Kind.HORIZONTAL_DISTANCE -> "Across"
            tie.kind == Kind.VERTICAL_DISTANCE -> "Up"
            else -> Hold.entries.find { it.sign != null && it.sign == scene.signOf(tie) }?.title ?: tie.kind.words
        }
        ListItem(
            tie.id,
            word,
            value = names.subject(tie).takeIf { size == null }.orEmpty(),
            about = names.subject(tie).takeIf { size != null }.orEmpty(),
            icon = scene.signOf(tie)?.icon ?: SketchToolIcons.Dimension,
            color = if (tie.id in scene.conflicts) Ditto.colors.error else Color.Unspecified,
            wrong = if (tie.id in scene.repeating) "repeats others" else "",
            tip = names.constraint(tie),
            look = NameLook.Strong,
            field = size?.let {
                {
                    val value = if (tie.kind.hasLength) size / FlatEye.BOARD_UNITS else size
                    SizeField(word, value, tie.sum, tie.kind.hasAngle) { new, sum -> open.answer(SizeKey(tie.id, null), new, sum) }
                }
            },
            trail = {
                IconButton(
                    DittoIcons.Delete,
                    "Remove constraint ${names.told.indexOf(tie) + 1}",
                    { open.holding.remove(tie.id) },
                    size = IconSize.Small,
                )
            },
        )
    },
    picked = null,
    onPick = {},
)

@Composable
private fun SizeRow(name: String, value: Double, sum: String?, onSet: (Double, String?) -> Unit) =
    PropertyRow(name) { SizeField(name, value, sum, isAngle = false, onSet) }

@Composable
private fun RowScope.SizeField(name: String, value: Double, sum: String?, isAngle: Boolean, onSet: (Double, String?) -> Unit) {
    val unit = if (isAngle) Measure.Degrees else Measure.Millimetres
    // The field says the sum first, and then what that comes to.
    var typed = sum
    NumberField(
        value,
        { onSet(it, typed) },
        name,
        Modifier.weight(1f),
        unit,
        decimals = PLACES,
        sum = sum,
        onSum = { new -> typed = new?.let { keptSum(it, unit) } },
    )
}

@Composable
private fun Freedom(state: SketchState) = Caption(if (state == SketchState.FREE) "Free to move" else "Fully defined")

@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = Ditto.type.small, color = Ditto.colors.onSurfaceVariant)

@Composable
private fun Read(name: String, value: String) = PropertyRow(name) { ReadValue(value) }

@Composable
private fun Rows(content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(Ditto.sizes.gap)) { content() }

/** How far across and up [at] is from where the axes cross, in millimetres. */
internal fun SketchScene.fromOrigin(at: Point): Pair<Double, Double> =
    (at.x - board.origin.x) / FlatEye.BOARD_UNITS to (board.origin.y - at.y) / FlatEye.BOARD_UNITS

/** By how many degrees this goes round. */
private val Figure.Arc.turn: Double
    get() {
        val turn = (center.degreesTo(end) - center.degreesTo(start)).mod(WHOLE)
        val through = (center.degreesTo(mid) - center.degreesTo(start)).mod(WHOLE)
        return if (through <= turn) turn else WHOLE - turn
    }

private const val SKETCH = "sketch.itself"
private const val PICKED = "sketch.picked"
private const val CONSTRAINTS = "sketch.constraints"

/** The panels of an open sketch, from the top down. */
internal val SKETCH_PANELS = listOf(SKETCH, PICKED, CONSTRAINTS)
private const val WHOLE = 360.0
private const val DEGREE = kotlin.math.PI / 180
private const val PLACES = 4
