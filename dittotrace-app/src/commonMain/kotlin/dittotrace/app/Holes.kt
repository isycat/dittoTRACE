package dittotrace.app

import androidx.compose.runtime.Composable
import com.isycat.compose.ditto.PropertyRow
import dittotrace.board.Footprint
import dittotrace.board.Pad
import dittotrace.geometry.Point

/** Whether it is nothing but one hole without copper. */
internal val Footprint.isHole: Boolean get() = pads.singleOrNull()?.kind == Pad.Kind.HOLE

/** What it is called: its reference, or what it is where it has none. */
internal val Footprint.title: String get() = reference.ifEmpty { if (isHole) "Hole" else "Part" }

/** This with a hole of that [width], as wide as the pad itself where that has no copper. */
internal fun Pad.drilled(width: Int): Pad {
    val now = stack.drill ?: return this
    val drill = now.copy(size = if (now.isSlot) Point(width, now.size.y) else Point(width, width))
    val wide = if (kind == Pad.Kind.HOLE) shaped { copy(size = Point(width, width)) } else this
    return wide.copy(stack = wide.stack.copy(drill = drill))
}

/** How wide the hole of the [pad] is, where it has one. */
@Composable
internal fun HoleRow(pad: Pad, onSet: (Int) -> Unit) {
    val drill = pad.stack.drill ?: return
    PropertyRow("Hole") { LengthField(drill.size.x, "Hole", onSet) }
}
