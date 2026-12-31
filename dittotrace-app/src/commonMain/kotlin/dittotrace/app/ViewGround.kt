package dittotrace.app

import androidx.compose.ui.graphics.Color
import com.isycat.compose.ditto.MenuItem
import com.isycat.ditto3d.renderer.Background
import com.isycat.ditto3d.renderer.Glow

/** What is behind all that a view shows: ditto3D's soft light where it is [lit], and else the plain ground. */
internal fun groundOf(lit: Boolean): Background {
    val ground = (if (lit) GLOW_GROUND else VIEW.surface).parts()
    return Background(ground, ground, if (lit) Glow(GLOW.parts(), floatArrayOf(CENTRE_X, CENTRE_Y), REACH) else null)
}

/** The switch for that in the menu of the eye. */
internal fun backgroundItem(wishes: Wishes) =
    MenuItem(BACKGROUND, checked = wishes.hasBackground) { wishes.hasBackground = !wishes.hasBackground }

internal const val BACKGROUND = "Background"

private fun Color.parts() = floatArrayOf(red, green, blue, 1f)

/** The light and what it fades to, its middle in shares of the view, and how far it reaches of the way to the farthest corner. */
private val GLOW = Color(0xFF211F2D)
private val GLOW_GROUND = Color(0xFF111017)
private const val CENTRE_X = 0.5f
private const val CENTRE_Y = 0.48f
private const val REACH = 0.62f
