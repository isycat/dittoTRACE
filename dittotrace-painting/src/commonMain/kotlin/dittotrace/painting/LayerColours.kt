package dittotrace.painting

import dittotrace.model.Layer

/** A colour as `0xRRGGBB`. */
typealias Rgb = Int

/** The colour of every layer. The person can choose others, which are kept on their computer and in no project. */
data class LayerColours(
    /** Those that are another than at first. */
    val chosen: Map<Layer, Rgb> = emptyMap(),
) {
    operator fun get(layer: Layer): Rgb = chosen[layer] ?: standard(layer)

    /** This with [colour] for [layer], or with its first one where that is null. */
    fun with(layer: Layer, colour: Rgb?): LayerColours =
        LayerColours(if (colour == null || colour == standard(layer)) chosen - layer else chosen + (layer to colour))

    companion object {
        /** The copper of a pad or via that goes through the board. */
        const val RING: Rgb = 0xCDB98A

        /** The edge of a hole that has no copper. */
        const val RIM: Rgb = 0x7E7C96

        /** The ground behind a board. */
        const val GROUND: Rgb = 0x14131B

        /** The dark of a hole. */
        const val HOLE: Rgb = 0x111118

        /** The shape and the name of a part on the side that is looked at, and on the other one. */
        const val BODY: Rgb = 0xB4B1CC
        const val NAME: Rgb = 0xECEBF5
        const val FAR_BODY: Rgb = 0xA3A0BE
        const val FAR_NAME: Rgb = 0xB4B1CC

        private const val FRONT: Rgb = 0xE07A5F
        private const val BACK: Rgb = 0x5AA2EE
        private const val EDGE: Rgb = 0xECEBF5
        private const val FRONT_PRINT: Rgb = 0xD8D6EA
        private const val BACK_PRINT: Rgb = 0x8D8AA6
        private const val FRONT_MASK: Rgb = 0xC74A9B
        private const val BACK_MASK: Rgb = 0x8E4A7E
        private const val FRONT_PASTE: Rgb = 0xB9CF5C
        private const val BACK_PASTE: Rgb = 0x7A8C2A
        private const val OTHER: Rgb = 0x878975
        private const val MASK_OPACITY = 0.7f
        private const val PASTE_OPACITY = 0.9f

        private val INNER = intArrayOf(
            0xD9B35B, 0x8BE3B0,
            0x8E5CAB, 0x87741C, 0x347AD4, 0xB9566C, 0x278A4D, 0xE98F23, 0x4FA3B8, 0xE8E18D,
            0xBA9A7D, 0x277D7B, 0xC1570A, 0xE874AB, 0x7F9143, 0x80F2F8, 0xBD7F92, 0x86BF8F, 0x605FC6, 0x878975,
            0x15CECA, 0xEE9D81, 0x6A7B9C, 0xA3A93D, 0xBF5EAA, 0x1C9C8E, 0xBE7F1B, 0xE4A4C8, 0x32AE62, 0xAB715C,
        )

        fun standard(layer: Layer): Rgb = when {
            layer == Layer.FRONT_COPPER -> FRONT
            layer == Layer.BACK_COPPER -> BACK
            layer.isInnerCopper -> INNER[layer.copperOrdinal - 1]
            layer == Layer.EDGE_CUTS -> EDGE
            layer == Layer.FRONT_SILK -> FRONT_PRINT
            layer == Layer.BACK_SILK -> BACK_PRINT
            layer == Layer.DRAWINGS -> FRONT_PRINT
            layer == Layer.FRONT_MASK -> FRONT_MASK
            layer == Layer.BACK_MASK -> BACK_MASK
            layer == Layer.FRONT_PASTE -> FRONT_PASTE
            layer == Layer.BACK_PASTE -> BACK_PASTE
            else -> OTHER
        }

        /** How much [layer] covers of what lies under it, from 0 to 1. */
        fun opacityOf(layer: Layer): Float = when (layer) {
            Layer.FRONT_MASK, Layer.BACK_MASK -> MASK_OPACITY
            Layer.FRONT_PASTE, Layer.BACK_PASTE -> PASTE_OPACITY
            else -> 1f
        }
    }
}
