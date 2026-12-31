package dittotrace.app

import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ViewGroundTest {
    private val document = SmallDesign.document()

    private fun List<MenuEntry>.background() = filterIsInstance<MenuItem>().single { it.text == BACKGROUND }

    @Test
    fun theLightIsThereUntilItIsSwitchedOffInAnyView() {
        assertTrue(sheetViewMenu(document).background().checked)
        viewMenu(document).background().onClick()
        assertFalse(document.wishes.hasBackground)
        listOf(viewMenu(document), sheetViewMenu(document), solidViewMenu(document, document.solidSight)).forEach {
            assertFalse(it.background().checked)
        }
        solidViewMenu(document, document.solidSight).background().onClick()
        assertTrue(document.wishes.hasBackground)
    }

    @Test
    fun onlyThenTheRendererDrawsIt() {
        assertNotNull(groundOf(lit = true).glow)
        assertNull(groundOf(lit = false).glow)
    }
}
