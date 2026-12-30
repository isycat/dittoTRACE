package dittotrace.app

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.Popover
import com.isycat.compose.ditto.Text
import dittotrace.app.sketch.sizeWords
import dittotrace.board.Constraint
import dittotrace.model.Uuid

/** How defined a sketch is, in dittoCAD's words. */
internal fun SketchScene.freedomWords(): String = when {
    conflicts.isNotEmpty() -> "Over-constrained: ${told(conflicts).size} constraints cannot all hold"
    freedom == 0 -> "Fully defined"
    else -> "$freedom free"
}

/** What the curves of a sketch enclose, in dittoCAD's words. */
internal fun SketchScene.regionWords(): String = when {
    shapes.isEmpty() -> "Nothing drawn yet"
    regions.isEmpty() -> "Encloses no region yet"
    regions.size == 1 -> "Encloses one region"
    else -> "Encloses ${regions.size} regions"
}

/** How defined the sketch of [open] is, a press on which lists what can still move or what conflicts, and what it encloses where [isAlone]. */
@Composable
internal fun SketchState(open: OpenSketch, scene: SketchScene, names: SketchNames, isAlone: Boolean) {
    val free = scene.free
    val troubled = scene.told(scene.conflicts.ifEmpty { scene.repeating })
    val hasConflict = scene.conflicts.isNotEmpty()
    val colour = when {
        hasConflict -> Ditto.colors.error
        free.isEmpty() -> Ditto.colors.onSurfaceVariant
        else -> Ditto.colors.warning
    }
    val opens = free.isNotEmpty() || troubled.isNotEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(Ditto.sizes.gap)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.weight(1f).then(
                    if (opens) {
                        Modifier.pointerHoverIcon(PointerIcon.Hand).clickable {
                            open.defining.list(true)
                        }
                    } else {
                        Modifier
                    },
                ),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(RING).border(2.dp, colour, CircleShape))
                    Column {
                        Text(scene.freedomWords(), style = Ditto.type.body)
                        if (!hasConflict &&
                            scene.told(scene.repeating).isNotEmpty()
                        ) {
                            Caption(repeatsWords(scene.told(scene.repeating).size))
                        }
                    }
                }
                when {
                    !open.defining.isListed -> Unit
                    troubled.isNotEmpty() && (hasConflict || free.isEmpty()) -> Conflicts(open, names, troubled, hasConflict)
                    free.isNotEmpty() -> FreeList(open, scene, names, free)
                }
            }
            if (free.isNotEmpty() && !hasConflict) {
                Button(
                    "Fully define",
                    { open.defining.define() },
                    icon = DittoIcons.Straighten,
                    tip = "Dimension every free point from the origin and every free radius, as they are now",
                )
            }
        }
        if (isAlone) Caption(scene.regionWords())
    }
}

private fun repeatsWords(count: Int) = if (count == 1) "1 constraint repeats others" else "$count constraints repeat others"

/** Each thing that can still move and how, to pick, to be given a size or to be fixed. */
@Composable
private fun FreeList(open: OpenSketch, scene: SketchScene, names: SketchNames, free: List<SketchPick>) =
    Popover({ open.defining.list(false) }, Modifier.width(LIST)) {
        for (pick in free) {
            val point = (pick as? SketchPick.End)?.let(scene::pointOf)
            val round = (pick as? SketchPick.Curve)?.id?.takeIf { it in scene.rounds }
            val how = point?.let { motionWords(it.ways) } ?: if (round != null) "its radius can change" else "moves with its points"
            Row(Modifier.listed(open, pick), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(sizeWords(names.one(pick)), style = Ditto.type.body)
                    Caption(how)
                }
                if (point != null || round != null) {
                    val ties = { point?.let(scene::holding) ?: round?.let(scene::holdingRadius).orEmpty() }
                    Button("Dimension", { open.defining.hold(ties()) }, kind = ButtonKind.Text)
                }
                if (point != null) Button("Fix", { open.defining.hold(listOf(fixing(point))) }, kind = ButtonKind.Text)
            }
        }
    }

private fun fixing(point: ScenePoint) = Constraint(Uuid.random(), Constraint.Kind.FIXED_POSITION, listOf(point.members.first()))

/** The constraints that can't all hold, or else that repeat others, to pick or to delete. */
@Composable
private fun Conflicts(open: OpenSketch, names: SketchNames, ties: List<Constraint>, hasConflict: Boolean) =
    Popover({ open.defining.list(false) }, Modifier.width(LIST)) {
        Caption(
            if (hasConflict) "Delete one of these, or change a size" else "These hold already; deleting one changes nothing",
            Modifier.padding(vertical = 4.dp),
        )
        for (tie in ties) {
            Row(Modifier.listed(open, SketchPick.Tie(tie.id)), verticalAlignment = Alignment.CenterVertically) {
                Text(sizeWords(names.numbered(tie)), style = Ditto.type.body, modifier = Modifier.weight(1f))
                IconButton(DittoIcons.Delete, "Delete", {
                    open.defining.listed = null
                    open.holding.remove(tie.id)
                })
            }
        }
    }

/** A row about [pick]: lit in the drawing while the pointer is on it, and picked by a press that nothing on the row takes. */
@Composable
private fun Modifier.listed(open: OpenSketch, pick: SketchPick): Modifier {
    val now by rememberUpdatedState(pick)
    return fillMaxWidth().padding(vertical = 4.dp).pointerInput(open) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                val keys = event.keyboardModifiers
                when (event.type) {
                    PointerEventType.Enter -> open.defining.listed = now
                    PointerEventType.Exit -> if (open.defining.listed == now) open.defining.listed = null
                    PointerEventType.Press -> if (event.changes.none { it.isConsumed }) {
                        open.picks.pick(now, adds = keys.isShiftPressed || keys.isCtrlPressed || keys.isMetaPressed)
                    }
                }
            }
        }
    }
}

private val LIST = 340.dp
private val RING = 10.dp
