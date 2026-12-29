package dittotrace.app

import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem

/** What a right press opens while a tool is in the hand, where [keys] gives the key of an action: it never stops the tool by itself. */
internal fun toolMenu(keys: (String) -> String, canFinish: Boolean, finish: () -> Unit, stop: () -> Unit): List<MenuEntry> = listOfNotNull(
    if (canFinish) MenuItem("Finish", keys = keys("finish")) { finish() } else null,
    MenuItem("Stop", keys = keys("drop")) { stop() },
)
