package dittotrace.app

import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.Vec3
import dittotrace.painting.SolidPart
import toolkit.appshell.keys.KeyAction
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext

/** The keys of the views in space of [document], which are those of ditto3D, and the entries of menus that do the same. */
internal class SolidKeys(private val document: DesignDocument) {
    private val frame = action("frame", "Reset view", "Shows all of what is selected, or else of the board", KeyCodes.F, ::frame)
    private val front = side("front", "Front view", "Looks at the board from its front edge", KeyCodes.NUMPAD_1, Vec3.Z)
    private val right = side("right", "Right view", "Looks at the board from its right edge", KeyCodes.NUMPAD_3, Vec3.X)
    private val top = side("top", "Top view", "Looks straight down on the board", KeyCodes.NUMPAD_7, Vec3.Y)
    private val projection =
        action("projection", "Orthographic", "Shows the board without perspective, or with it again", KeyCodes.NUMPAD_5) { sight ->
            sight.eye = sight.eye?.let { it.copy(isOrthographic = !it.isOrthographic) }
        }

    val actions: List<KeyAction> get() = listOf(frame, front, right, top, projection).map { it.key }

    /** The view that the keys act on: the large one, and else the small one. Null where neither shows the board in space. */
    private val seen: SolidSight?
        get() {
            val small = document.small
            val isSmall = small.isOpen && small.size.width.value > 0 && small.shownBeside(document.side) == DesignDocument.Side.SOLID
            return if (document.side == DesignDocument.Side.SOLID) document.solidSight else small.solid.takeIf { isSmall }
        }

    /** What can be done to the view of [sight], with the keys for it. */
    fun menu(sight: SolidSight): List<MenuEntry> = listOf(
        // Beside a flat view its key is that of the flat one.
        frame.item(sight, hasKey = document.side == DesignDocument.Side.SOLID),
        MenuItem("Look from", submenu = { listOf(front, right, top).map { it.item(sight) } }),
        projection.item(sight, isOn = sight.eye?.isOrthographic == true),
    )

    private fun frame(sight: SolidSight) {
        val painting = sight.painting ?: return
        val chosen = painting.parts.filter { it.handle in document.tools.choice.items }
        val corners = chosen.flatMap { listOf(it.low.toVec3(), it.high.toVec3()) }.ifEmpty {
            val half = Vec3(painting.width / 2, 0.0, painting.depth / 2)
            listOf(-half, half + Vec3.Y * painting.thickness)
        }
        fun corner(pick: (List<Double>) -> Double) =
            Vec3(pick(corners.map { it.x }), pick(corners.map { it.y }), pick(corners.map { it.z }))
        sight.eye = sight.eye?.framing(corner { it.min() }, corner { it.max() })
    }

    private fun side(id: String, title: String, explains: String, key: Int, side: Vec3) =
        action(id, title, explains, key) { sight -> sight.eye = sight.eye?.lookingFrom(side) }

    private fun action(id: String, title: String, explains: String, key: Int, run: (SolidSight) -> Unit) = Action(
        KeyAction(
            id = "dittotrace.solid.$id",
            title = title,
            explains = explains,
            context = CONTEXT,
            defaults = listOf(KeyChord(key)),
            enabled = { seen?.eye != null },
            run = { seen?.let(run) },
        ),
        run,
    )

    private class Action(val key: KeyAction, private val run: (SolidSight) -> Unit) {
        fun item(sight: SolidSight, isOn: Boolean = false, hasKey: Boolean = true) =
            MenuItem(key.title, keys = if (hasKey) key.defaults.first().text() else "", checked = isOn) { run(sight) }
    }

    private companion object {
        val CONTEXT = KeyContext("dittotrace.solid", "3D view")
    }
}

private fun SolidPart.Corner.toVec3() = Vec3(x, y, z)
