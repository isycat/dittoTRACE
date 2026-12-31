package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import dittotrace.board.Footprint
import dittotrace.geometry.Angle

/** What the things that are chosen together have in common. What is changed here changes for all of them. */
@Composable
internal fun SeveralPanel(document: DesignDocument) {
    document.shelf.Kept()
    val edits = document.tools.several
    val parts = edits.parts
    PropertyRows {
        if (parts.isNotEmpty()) OfParts(parts.values, edits, document)
        val locked = document.openBoard?.placed(document.tools.choice.items).orEmpty().map { it.item.isLocked }
        SwitchRow("Locked", locked.common(), { document.tools.edits.lock(it) })
        if (parts.isNotEmpty()) {
            SwitchRow("Fitted", parts.values.map { Footprint.Attribute.NOT_FITTED !in it }.common(), { edits.fit(it) })
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.End) {
        if (edits.group == null) {
            Button("Group", { edits.group() }, icon = SheetIcons.Group)
        } else {
            Button("Ungroup", { edits.ungroup() }, icon = SheetIcons.Group)
        }
    }
}

@Composable
private fun OfParts(parts: Collection<Footprint>, edits: SeveralEdits, document: DesignDocument) {
    val values = parts.map { it.value }.distinct()
    PropertyRow("Value") {
        Field(
            values.singleOrNull().orEmpty(),
            {
                edits.setValue(it)
            },
            "Value",
            Modifier.weight(1f),
            placeholder = many(values.size, "value").takeIf {
                values.size >
                    1
            }.orEmpty(),
        )
    }
    val used = parts.map { it.source }.distinct()
    val options = remember(document.shelf.libraries, used, document.openBoard) {
        edits.footprintsFor(parts).map { Option(it, it.name, detail = it.library) }
    }
    PropertyRow("Footprint") {
        SelectField(
            options,
            used.singleOrNull(),
            { edits.setFootprint(it) },
            "Footprint",
            Modifier.weight(1f),
            placeholder = many(used.size, "footprint"),
        )
    }
    PropertyRow("Side") {
        SegmentedChoice(
            listOf(Choice<Boolean?>(false, "Front"), Choice(true, "Back")),
            parts.map { it.isOnBack }.common(),
            { if (it != null) edits.bringTo(it) },
        )
    }
    val turns = parts.map { it.transform.rotation }.distinct()
    PropertyRow("Turn") {
        NumberField(
            turns.singleOrNull()?.degrees,
            { edits.turnTo(Angle(it)) },
            "Turn",
            Modifier.weight(1f),
            Measure.Degrees,
            placeholder = many(turns.size, "angle"),
        )
    }
}

/** What all of them say, or null where they differ. */
private fun List<Boolean>.common(): Boolean? = distinct().singleOrNull()
