package dittotrace.app

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.ItemList
import com.isycat.compose.ditto.ListItem
import com.isycat.compose.ditto.OneOffPanel
import com.isycat.compose.ditto.ScrollColumn
import com.isycat.compose.ditto.SearchField

/** Asks which of [nets] what [one] is about goes on. */
internal class OtherNetJob(private val document: DesignDocument, private val one: Leftover, private val nets: List<String>) : BoardJob {
    private var chosen: String? by mutableStateOf(null)
    private var search: String by mutableStateOf("")
    override val shown: OpenBoard? get() = null
    override val isOfDesign: Boolean get() = true
    override val status: List<String> get() = listOf(rowOf(one, hasSeveral = false).second)

    override suspend fun work() = Unit

    override fun cancel() = document.tools.jobs.leave(this)

    fun choose(net: String) {
        cancel()
        document.leftovers.putOn(one, net)
    }

    @Composable
    override fun Panel() {
        val found = nets.filter { it.contains(search.trim(), ignoreCase = true) }
        OneOffPanel(
            "Put on another net",
            { chosen?.let(::choose) },
            ::cancel,
            main = "Choose",
            icon = TraceIcons.Tracks,
            enabled = chosen != null,
            why = "Choose a net first",
        ) {
            SearchField(
                search,
                { search = it },
                "Filter nets",
                Modifier.fillMaxWidth(),
                onEnter = { if (chosen == null) chosen = found.firstOrNull() else chosen?.let(::choose) },
                focused = true,
            )
            ScrollColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                ItemList(found.map { ListItem(it, it.removePrefix("/")) }, chosen, { chosen = it })
            }
        }
    }
}
