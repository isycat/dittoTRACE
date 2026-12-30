package dittotrace.app

import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext

/** A key that changes to another tool while something is drawn, the same one as in a sketch of dittoCAD. */
private enum class SketchKey(val kind: SketchKind?, val title: String, val chord: KeyChord) {
    SELECT(null, "Select", KeyChord(KeyCodes.S)),
    LINE(SketchKind.LINE, "Line", KeyChord(KeyCodes.L)),
    RECTANGLE(SketchKind.RECTANGLE, "Rectangle", KeyChord(KeyCodes.R)),
    CIRCLE(SketchKind.CIRCLE, "Circle", KeyChord(KeyCodes.C)),
    ARC(SketchKind.ARC, "Arc", KeyChord(KeyCodes.A)),
    TANGENT_ARC(SketchKind.TANGENT_ARC, "Tangent arc", KeyChord(KeyCodes.A, shift = true)),
    TRIM(SketchKind.TRIM, "Trim", KeyChord(KeyCodes.T)),
}

/**
 * The keys of a sketch: those of the tools that draw, which [take] one while [isDrawing], or none, and those of the constraints for the
 * sketch of [sketcher]. They come before what else the same letters do.
 */
internal fun sketchKeys(tools: String, sketcher: Sketcher, isDrawing: () -> Boolean, take: (SketchKind?) -> Unit): List<KeyAction> =
    SketchKey.entries.map { key ->
        KeyAction(
            id = "$tools.sketch.${key.name.lowercase()}",
            title = key.title,
            explains = "Changes to this tool while you draw",
            context = SKETCH_KEYS,
            defaults = listOf(key.chord),
            enabled = isDrawing,
            run = { take(key.kind) },
        )
    } + KeyAction(
        id = "$tools.sketch.dimension",
        title = Hold.DIMENSION.title,
        explains = "Holds the size of what you pick in the sketch",
        context = SKETCH_KEYS,
        defaults = listOf(KeyChord(KeyCodes.D)),
        enabled = { isDrawing() && sketcher.open.ids != null },
        run = {
            if (sketcher.kind != null) take(null)
            sketcher.open.asked = null
            sketcher.open.holding.hold(Hold.DIMENSION)
        },
    ) + KeyAction(
        id = "$tools.sketch.construction",
        title = "Construction",
        explains = "Makes what you pick or draw in the sketch construction lines, or back",
        context = SKETCH_KEYS,
        defaults = listOf(KeyChord(KeyCodes.X)),
        enabled = { isDrawing() && sketcher.open.ids != null },
        run = { sketcher.open.toggleConstruction() },
    )

/** The key that changes to the tool for [kind], as a menu writes it; none unless something [isDrawn], as only then it does. */
internal fun sketchKeyOf(kind: SketchKind?, isDrawn: Boolean): List<String> =
    listOfNotNull(SketchKey.entries.find { it.kind == kind && isDrawn }?.chord?.text())

private val SKETCH_KEYS = KeyContext("dittotrace.sketch", "While drawing")
