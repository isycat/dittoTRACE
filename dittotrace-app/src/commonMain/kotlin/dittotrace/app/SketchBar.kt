package dittotrace.app

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.Tool

/** A tool of the open sketch, as dittoCAD's bar has it: held, it offers the other [ways] to draw the same. */
private enum class SketchTool(val title: String, val icon: () -> ImageVector, vararg val ways: Pair<SketchKind?, String>) {
    SELECT("Select", { SketchToolIcons.Select }, null to "Select"),
    LINE("Line", { SketchToolIcons.Line }, SketchKind.LINE to "Line"),
    RECTANGLE(
        "Rectangle",
        { SketchToolIcons.Rectangle },
        SketchKind.RECTANGLE to "Rectangle from 2 corners",
        SketchKind.MIDDLE_RECTANGLE to "Centre rectangle",
    ),
    CIRCLE("Circle", { SketchToolIcons.Circle }, SketchKind.CIRCLE to "Circle"),
    ARC(
        "Arc",
        { SketchToolIcons.Arc },
        SketchKind.ARC to "Arc by centre",
        SketchKind.ARC_THROUGH to "Arc from 3 points",
        SketchKind.TANGENT_ARC to "Tangent arc",
    ),
    SLOT("Slot", { SketchToolIcons.Slot }, SketchKind.SLOT to "Slot"),
    TRIM("Trim", { SketchToolIcons.Trim }, SketchKind.TRIM to "Trim"),
    FILLET("Fillet or chamfer", { SketchToolIcons.Fillet }, SketchKind.FILLET to "Fillet", SketchKind.CHAMFER to "Chamfer"),
}

/**
 * What the bar offers while a sketch is open: its tools, which [take] one or none, the constraints for what is picked, of which the one
 * that waits is lit, and the way out.
 */
internal fun sketchBar(sketcher: Sketcher, take: (SketchKind?) -> Unit): List<List<Tool>> {
    val open = sketcher.open
    val drawing = SketchTool.entries.map { tool ->
        val family = tool.ways.map { (kind, way) ->
            Tool(
                way,
                if (kind ==
                    SketchKind.CHAMFER
                ) {
                    SketchToolIcons.Chamfer
                } else {
                    tool.icon()
                },
                sketchKeyOf(kind, isDrawn = true),
                sketcher.kind == kind,
            ) { take(kind) }
        }
        val first = family.first()
        Tool(
            tool.title,
            tool.icon(),
            first.keys,
            family.any {
                it.on
            },
            family = family.takeIf { it.size > 1 }.orEmpty(),
            onPick = first.onPick,
        )
    }
    val constraints = Hold.entries.map { hold ->
        val keys = if (hold == Hold.DIMENSION) listOf("D") else emptyList()
        Tool(hold.title, hold.sign?.icon ?: SketchToolIcons.Dimension, keys, open.holding.arming == hold) { sketcher.hold(hold, take) }
    }
    val construction = Tool("Construction", SketchToolIcons.Construction, listOf("X"), open.isConstruction) { open.toggleConstruction() }
    val offset = Tool("Offset", SketchToolIcons.Offset, on = sketcher.kind == SketchKind.OFFSET) { sketcher.offset(take) }
    val mirror = Tool("Mirror", SketchToolIcons.Mirror, enabled = open.copying.mirror != null) { open.copying.mirror() }
    val finish = Tool("Finish", SketchToolIcons.Finish) {
        take(null)
        open.close()
    }
    return listOf(drawing, constraints + construction + offset + mirror, listOf(finish))
}

/** Offsets what is picked, or takes the tool that does with what is pressed, or puts that away. */
internal fun Sketcher.offset(take: (SketchKind?) -> Unit) {
    if (open.offsetPicked.isNotEmpty()) open.copying.offset() else take(if (kind == SketchKind.OFFSET) null else SketchKind.OFFSET)
}

/** Puts [hold] on what is picked, or waits for that, with the tool in the hand put away by [take]. */
internal fun Sketcher.hold(hold: Hold, take: (SketchKind?) -> Unit) {
    if (kind != null) take(null)
    open.asked = null
    open.holding.hold(hold)
}
