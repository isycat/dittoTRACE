package dittotrace.app

import dittotrace.board.sync.boardNetlist
import dittotrace.board.sync.withNetEntriesKeptFrom
import dittotrace.schematic.PlacedSymbols
import dittotrace.schematic.Schematic
import dittotrace.schematic.SchematicTexts
import dittotrace.schematic.SheetPlace

/** This, where the net groups go along with the nets on sheets that have another name than [before]. */
internal fun Schematic.withGroupsKeptFrom(before: Schematic): Schematic {
    if (settings.netClasses != before.settings.netClasses) return this
    val renamed = hierarchy.places.mapNotNull { now ->
        before.hierarchy[now.path]?.takeIf { it.sheet != null && it.name != now.name }?.let { it to now }
    }
    if (renamed.isEmpty()) return this
    val old = SchematicTexts(PlacedSymbols(before), ComputerClock)
    val new = SchematicTexts(PlacedSymbols(this), ComputerClock)
    val classes = renamed.fold(settings.netClasses) { classes, (was: SheetPlace, now: SheetPlace) ->
        classes.withRenamedPath(old.pathName(was, forNet = true), new.pathName(now, forNet = true))
    }
    return withSettings(settings.copy(netClasses = classes))
}

/** This, where all that the design says of nets by their names goes along with those that have another one than [before]. */
internal fun Schematic.withNetsKeptFrom(before: Schematic): Schematic =
    withGroupsKeptFrom(before).withNetEntriesKeptFrom(before) { sourceOf(it).boardNetlist() }
