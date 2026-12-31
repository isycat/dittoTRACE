package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Floating
import com.isycat.compose.ditto.FloatingContent
import com.isycat.compose.ditto.MenuButton
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.floating

/** A menu over a view, by its [name]. */
internal class ViewMenu(val name: String, val icon: ImageVector, val entries: () -> List<MenuEntry>)

/** The [menus] of a view on one bar, beside the choice of what is in it. */
@Composable
internal fun ViewMenus(menus: List<ViewMenu>, modifier: Modifier = Modifier) = Row(
    modifier.floating(Floating.Bar).height(34.dp).padding(horizontal = 4.dp),
    Arrangement.spacedBy(2.dp),
    Alignment.CenterVertically,
) {
    FloatingContent { menus.forEach { MenuButton(it.name, it.icon, entries = it.entries) } }
}
