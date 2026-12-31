package dittotrace.painting

import dittotrace.schematic.view.Layer

/** The colours of a sheet on the dark ground of its view. */
object SheetColours {
    const val GROUND: Rgb = 0x14131B

    /** What is chosen, over everything else. */
    const val CHOSEN: Rgb = 0xBCB1F1

    private const val INK: Rgb = 0xECEBF5
    private const val QUIET: Rgb = 0x8D8AA6
    private const val WIRE: Rgb = 0x9CCFDC
    private const val BUS: Rgb = 0x5AA2EE
    private const val LABEL: Rgb = 0xD9B35B
    private const val SYMBOL: Rgb = 0xA9A4BC
    private const val BODY: Rgb = 0x1D1B27
    private const val WARNING: Rgb = 0xE98F23

    operator fun get(layer: Layer): Rgb = when (layer) {
        Layer.NOTE_BACKGROUND, Layer.SHEET_BACKGROUND, Layer.SYMBOL_BACKGROUND -> BODY
        Layer.SYMBOL, Layer.PIN -> SYMBOL
        Layer.WIRE, Layer.JUNCTION -> WIRE
        Layer.BUS, Layer.SHEET, Layer.SHEET_PIN -> BUS
        Layer.LOCAL_LABEL, Layer.GLOBAL_LABEL, Layer.HIERARCHICAL_LABEL, Layer.DIRECTIVE_LABEL -> LABEL
        Layer.REFERENCE, Layer.VALUE, Layer.SHEET_NAME, Layer.PIN_NAME -> INK
        Layer.NOT_FITTED, Layer.NOT_SIMULATED, Layer.NO_CONNECT, Layer.RULE_AREA -> WARNING
        else -> QUIET
    }
}
