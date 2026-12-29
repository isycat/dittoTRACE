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
        /** The ring around a hole that goes through the board. */
        const val RING: Rgb = 0xC9A67A

        /** What shows through a hole, which is the ground behind the board. */
        const val HOLE: Rgb = 0x14131B

        private const val FRONT: Rgb = 0xE07A5F
        private const val BACK: Rgb = 0x5AA2EE
        private const val EDGE: Rgb = 0xECEBF5
        private const val FRONT_PRINT: Rgb = 0xD8D6EA
        private const val BACK_PRINT: Rgb = 0x8D8AA6
        private const val OTHER: Rgb = 0x878975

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
            else -> OTHER
        }
    }
}
