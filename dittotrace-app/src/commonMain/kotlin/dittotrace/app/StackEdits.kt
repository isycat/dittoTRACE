package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.StackLayer
import dittotrace.board.StackSheet
import dittotrace.board.Stackup
import dittotrace.board.editing.StackDielectric
import dittotrace.board.editing.StackSettings
import dittotrace.model.Layer
import dittotrace.model.copperStack
import kotlin.math.roundToLong

/** What a person calls [layer] of the stack of this board. */
internal fun Board.nameOf(layer: StackLayer): String = when {
    layer.layer.isCopper -> layers.names[layer.layer]?.takeIf { it != layer.layer.fileName } ?: nameOf(layer.layer)
    layer.layer in SIDES -> nameOf(layer.layer)
    else -> layer.typeName.ifEmpty { "core" }.replaceFirstChar(Char::uppercase)
}

/** This board with [layer] called what was [typed]. Its usual name is none of its own. */
internal fun Board.withName(layer: Layer, typed: String): Board {
    val name = typed.trim()
    if (nameProblem(layer, name) != null) return this
    val names = if (name == nameOf(layer)) layers.names - layer else layers.names + (layer to name)
    return if (names == layers.names) this else copy(layers = layers.copy(names = names))
}

/** Why [layer] can't be called what was [typed], or null where it can. Files know layers by their names. */
internal fun Board.nameProblem(layer: Layer, typed: String): String? {
    val name = typed.trim()
    val others = layers.enabled.copperStack().filter { it != layer }
    return when {
        name.isEmpty() -> "The layer needs a name"
        others.any { other ->
            listOf(nameOf(other), layers.name(other)).any { it.equals(name, ignoreCase = true) }
        } -> "There is one with this name"
        else -> null
    }
}

internal val StackLayer.isInsulation: Boolean get() = kind == StackLayer.Kind.DIELECTRIC

/**
 * This board [wanted] thick. Core and prepreg share the change by how thick they are, but for the sheets that keep their thickness. Null
 * where that leaves nothing of them.
 */
internal fun Board.withThickness(wanted: Int): Board? {
    val free = stackup.layers.flatMap { layer -> if (layer.isInsulation) layer.sheets.filter { !it.isThicknessLocked } else emptyList() }
    val before = free.sumOf { it.thickness.toLong() }
    val after = wanted - (stackup.thickness - before)
    if (free.isEmpty() || after < free.size.toLong() * FINEST) return null
    // Each ends where all up to it end, so that what is rounded away of one is not lost to the whole.
    var upTo = 0L
    var end = 0L
    var count = 0

    fun next(sheet: StackSheet): StackSheet {
        count++
        upTo += sheet.thickness
        val to = when {
            count == free.size -> after
            before == 0L -> after * count / free.size
            else -> (after.toDouble() * upTo / before / FINEST).roundToLong() * FINEST
        }
        val thickness = (to - end).coerceAtLeast(FINEST.toLong())
        end += thickness
        return sheet.copy(thickness = thickness.toInt())
    }
    val layers = stackup.layers.map { layer ->
        if (layer.isInsulation) layer.copy(sheets = layer.sheets.map { if (it.isThicknessLocked) it else next(it) }) else layer
    }
    return withStack(stackup.copy(layers = layers))
}

/** This board made as [stack] says, and as thick. */
private fun Board.withStack(stack: Stackup): Board = copy(setup = setup.copy(stackup = stack, thickness = stack.thickness))

/** This with two more copper layers in its middle, which share the place of what is between those there. */
internal fun StackSettings.withTwoMore(): StackSettings {
    val middle = dielectrics.size / 2
    val split = dielectrics[middle]
    val inner = StackLayer.COPPER_THICKNESS
    val left = split.sheets.sumOf { it.thickness } - 2 * inner
    val sheet = split.sheets.first()
    val thin = StackDielectric("prepreg", listOf(sheet.copy(thickness = left / SHARES)))
    val core = StackDielectric("core", listOf(sheet.copy(thickness = left - 2 * (left / SHARES))))
    return copy(
        copper = copper.take(middle + 1) + listOf(inner, inner) + copper.drop(middle + 1),
        dielectrics = dielectrics.take(middle) + listOf(thin, core, thin) + dielectrics.drop(middle + 1),
    )
}

/** One of so many shares of what is there goes to each side of the new core. */
private const val SHARES = 5

/** This board with the layer at [index] of its stack as [change] makes it. */
internal fun Board.withLayer(index: Int, change: (StackLayer) -> StackLayer): Board =
    withStack(stackup.copy(layers = stackup.layers.mapIndexed { at, layer -> if (at == index) change(layer) else layer }))

/** This board with [sheet] in the place of the one that is number [at] in the layer at [index] of its stack. */
internal fun Board.withSheet(index: Int, sheet: StackSheet, at: Int = 0): Board =
    withLayer(index) { layer -> layer.copy(sheets = layer.sheets.mapIndexed { each, old -> if (each == at) sheet else old }) }

/** Thicknesses are told to a tenth of a micrometre. */
private const val FINEST = 100

private val SIDES = setOf(Layer.FRONT_SILK, Layer.BACK_SILK, Layer.FRONT_MASK, Layer.BACK_MASK)
