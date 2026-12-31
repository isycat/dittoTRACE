package dittotrace.app

import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.FloatingMenu
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.MenuEntry
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.MenuLine
import com.isycat.compose.ditto.MenuSetting
import com.isycat.compose.ditto.NumberField
import dittotrace.board.NetItem
import dittotrace.board.Track
import dittotrace.board.editing.Edge
import dittotrace.board.editing.Trait
import dittotrace.board.view.FootprintItem
import dittotrace.board.view.PlacedItem
import dittotrace.model.Layer
import dittotrace.painting.BoardType
import kotlin.math.roundToInt
import kotlin.reflect.KMutableProperty0

/** The menus over the board of [document], and those that a right press opens on it. */
internal class BoardMenus(private val document: DesignDocument) {
    private val tools get() = document.tools
    private val choice get() = tools.choice
    private val edits get() = tools.edits
    private val trackEdits get() = tools.trackEdits

    /** What stands beside the choice of the side: each menu with its name and icon. */
    fun overView(): List<FloatingMenu> = listOf(
        FloatingMenu("Add", ToolIcons.Add, entries = ::add),
        FloatingMenu("Tracks", TraceIcons.Tracks, entries = ::tracks),
        FloatingMenu("Arrange", DittoIcons.GridView, entries = ::arrange),
        FloatingMenu("Check", PartIcons.Check, entries = ::check),
    )

    private fun check(): List<MenuEntry> = listOf(
        MenuItem(if (document.problems.asked == 0) "Check the board" else "Check again", DittoIcons.Refresh) { document.problems.check() },
        MenuItem("Match schematic and board", RulesIcons.Update) { document.inStep.open() },
        MenuItem("Why this gap?", DittoIcons.Help, checked = tools.asksGap) {
            tools.putAway()
            tools.asksGap = !tools.asksGap
        },
    )

    private fun add(): List<MenuEntry> = listOf(
        MenuItem(BlockJob.TITLE, ToolIcons.Block) {
            tools.putAway()
            tools.jobs.now = document.openBoard?.let { BlockJob(document, it) }
        },
        put(PutKind.BARCODE),
        MenuItem("Table", ToolIcons.Table, submenu = {
            listOf(PutKind.HOLE_TABLE, PutKind.LAYER_TABLE).map { kind -> MenuItem(kind.title) { tools.take(kind) } }
        }),
        put(PutKind.HOLE),
    )

    private fun put(kind: PutKind) = MenuItem(kind.title, kind.icon) { tools.take(kind) }

    private fun tracks(): List<MenuEntry> {
        val route = tools.route
        val chosen = edits.tracks
        return listOf(
            MenuItem(
                "Finish this track",
                TraceIcons.Tracks,
                tools.keysOf("finish"),
                enabled = route?.sketch != null,
                why = "No track is being routed",
            ) { tools.finish() },
            MenuItem("Tidy tracks", TraceIcons.Tidy) { trackEdits.tidy() },
            MenuItem("Spread tracks", DittoIcons.Spacer, enabled = chosen.size > 1, why = BoardJobs.TWO_TRACKS) { tools.jobs.spread() },
            MenuItem(
                "Width",
                TraceIcons.Width,
                enabled = chosen.isNotEmpty(),
                why = "Select a track first",
                submenu = { widths(chosen) },
            ),
            MenuItem("Push tracks aside", DittoIcons.SwapVert, tools.keysOf("push"), checked = tools.routing.pushes) {
                tools.togglePush()
            },
            MenuLine,
            MenuItem("Remove all tracks", DittoIcons.Delete, deletes = true, submenu = ::takeOut),
        )
    }

    private fun widths(tracks: Set<Int>): List<MenuEntry> {
        val board = document.openBoard?.view?.board ?: return emptyList()
        val own = tracks.mapNotNullTo(HashSet()) { (board.items.find(it) as? Track)?.width }
        return trackEdits.widths().map { width ->
            MenuItem(shortMillimetres(width), checked = own.singleOrNull() == width) { trackEdits.setWidth(width) }
        }
    }

    private fun takeOut(): List<MenuEntry> {
        val nets = edits.nets
        return listOf(
            MenuItem("Of the selected nets", enabled = nets.isNotEmpty(), why = "Select something of a net first", deletes = true) {
                trackEdits.takeOut(nets)
            },
            MenuItem("All tracks and vias", deletes = true) { trackEdits.takeOut(null) },
            // Auto trace joins its tracks to the vias that are there, so they show it the way.
            MenuItem("All tracks, keep vias", deletes = true) { trackEdits.takeOut(null, keepsVias = true) },
        )
    }

    private fun arrange(): List<MenuEntry> {
        val several = choice.items.size > 1
        return listOf(
            MenuItem("Align", DittoIcons.AlignHorizontalLeft, enabled = several, why = "Select two or more things first", submenu = {
                EDGES.map { (edge, name) -> MenuItem(name) { edits.lineUp(edge) } }
            }),
            MenuItem(
                "Distribute",
                TraceIcons.Space,
                enabled = choice.items.size > 2,
                why = "Select three or more things first",
                submenu = {
                    listOf(
                        MenuItem("Across") { edits.space(isAcross = true) },
                        MenuItem("Down") { edits.space(isAcross = false) },
                    )
                },
            ),
            MenuItem(
                "Repeat a layout",
                DittoIcons.GridView,
                enabled = several && document.openBoard?.placed(choice.items).orEmpty().any { it is FootprintItem },
                why = "Select parts with their tracks, or several parts, first",
            ) { trackEdits.repeatLayout() },
            MenuItem("Swap pins and gates", DittoIcons.SwapHoriz) { tools.jobs.swap() },
            MenuItem("Number the parts", TraceIcons.Number) { document.numberParts() },
            turnToBack(),
        )
    }

    private fun turnToBack() = MenuItem(
        if (edits.isOnBack) "Flip to the front" else "Flip to the back",
        TraceIcons.Flip,
        tools.keysOf("flip"),
        enabled = choice.items.isNotEmpty(),
        why = "Select something first",
    ) { edits.flip() }

    /** What a right press offers for what is chosen, which is what it was on. */
    fun onChosen(): List<MenuEntry> {
        val item = document.openBoard?.placed(choice.items)?.firstOrNull() ?: return emptyList()
        val first = when {
            item is FootprintItem -> onPart()
            item.item.isTrackOrVia -> onTrack(item)
            else -> listOf(turnToBack())
        }
        return first + MenuLine + tools.copying.onChosen(tools::keysOf) + listOf(
            MenuLine,
            MenuItem("Delete", DittoIcons.Delete, tools.keysOf("delete"), deletes = true) { edits.delete() },
        )
    }

    /** What a right press on the part [handle] offers in space or in a list. That is chosen first, unless it is already. */
    fun onPart(handle: Int): List<MenuEntry> {
        if (handle !in choice.items) choice.choose(setOf(handle))
        return onChosen()
    }

    /** What a right press on the list of nets offers for those that are chosen in it. */
    fun onNets(): List<MenuEntry> {
        val count = choice.nets.size
        if (count == 0) return emptyList()
        return listOf(
            MenuItem("Auto trace ${many(count, "net")}", PartIcons.AutoTrace, tools.keysOf("auto")) { tools.jobs.auto() },
            MenuItem("Route by hand", TraceIcons.Tracks, tools.keysOf("route")) {
                tools.takeRoute(if (count == 1) RouteWay.SINGLE else RouteWay.SEVERAL)
            },
            MenuItem(
                "Match lengths",
                PartIcons.Lengths,
                enabled = count > 1 || document.openBoard?.equalGroupOf(choice.nets) != null,
                why = "Select two or more nets first",
            ) {
                tools.jobs.matchLengths()
            },
        ) + tools.grouping.menu(tools.keysOf("nets.group"), tools.keysOf("nets.ungroup")) + listOf(
            MenuItem(if (count == 1) "Rules for this net" else "Rules for these nets", TraceIcons.Rules) {
                document.showRules(RulesPage.NET_GROUPS)
            },
        )
    }

    private fun onPart(): List<MenuEntry> {
        val locked = edits.isLocked
        val move = MenuItem("Move", TraceIcons.Move, tools.keysOf("drag")) { choice.takeInHand() }
        return listOfNotNull(
            move.takeIf { document.side == DesignDocument.Side.BOARD },
            MenuItem("Rotate", TraceIcons.Turn, tools.keysOf("turn")) { edits.turn() },
            turnToBack(),
            MenuItem("Auto trace its nets", PartIcons.AutoTrace, tools.keysOf("auto")) { tools.jobs.auto() },
            MenuItem("Fan out its pins", TraceIcons.FanOut) { trackEdits.fanOut() },
            MenuItem("Select all like this", TraceIcons.Alike, submenu = ::alike),
            MenuItem(EDIT_PART, DittoIcons.Edit, tools.keysOf("footprint.open"), enabled = edits.part != null, why = "Select one part") {
                document.openChosenFootprint()
            }.takeUnless { edits.part?.isHole == true },
            MenuItem(LibraryJob.UPDATE, RulesIcons.Update) { tools.jobs.library(isUpdate = true) },
            MenuItem(LibraryJob.COMPARE, RulesIcons.Compare, enabled = choice.items.size == 1, why = "Select one part") {
                tools.jobs.library(isUpdate = false)
            },
            saveBlock(document),
            MenuItem(if (locked) "Unlock" else "Lock", DittoIcons.Lock, tools.keysOf("lock")) { edits.lock(!locked) },
        )
    }

    private fun onTrack(item: PlacedItem): List<MenuEntry> {
        val copper = document.openBoard?.painting?.copper.orEmpty()
        val on = (item.item as? Track)?.layer
        val other = if (on == Layer.BACK_COPPER) Layer.FRONT_COPPER else Layer.BACK_COPPER
        val name = if (other == Layer.BACK_COPPER) "back" else "front"
        val move = MenuItem("Move to $name copper", DittoIcons.SwapVert) { trackEdits.moveTo(other) }
        val net = (item.item as? NetItem)?.net?.let { document.openBoard?.view?.board?.nets?.name(it) }
        val leftover = document.leftovers.all.find { it.board.file == document.board?.file && it.net == net }
        return listOfNotNull(
            MenuItem("Drag", TraceIcons.Move, tools.keysOf("drag")) { choice.takeInHand() },
            move.takeIf { on != null && copper.size > 1 },
            document.leftovers.menuOf(leftover).singleOrNull(),
            MenuItem("Select the whole net", TraceIcons.Net, tools.keysOf("net")) { trackEdits.chooseNets() },
            MenuItem("Select all like this", TraceIcons.Alike, submenu = ::alike),
            MenuItem("Rules for this net", TraceIcons.Rules) { document.showRules(RulesPage.NET_GROUPS) },
        )
    }

    private fun alike(): List<MenuEntry> = edits.traits.mapNotNull { trait ->
        ALIKE[trait]?.let { MenuItem(it) { edits.chooseAlike(trait) } }
    }

    private companion object {
        val EDGES = listOf(
            Edge.LEFT to "Left edges",
            Edge.CENTER to "Horizontal centres",
            Edge.RIGHT to "Right edges",
            Edge.TOP to "Top edges",
            Edge.MIDDLE to "Vertical centres",
            Edge.BOTTOM to "Bottom edges",
        )
        val ALIKE = mapOf(
            Trait.VALUE to "Same value",
            Trait.LIBRARY_FOOTPRINT to "Same footprint",
            Trait.SHEET to "Same sheet",
            Trait.NET to "Same net",
            Trait.NET_GROUP to "Same net group",
            Trait.SIZE to "Same size",
            Trait.LAYERS to "Same layer",
        )
    }
}

/** The types of things that are shown or not, in the order of their rows. */
private val TYPES = listOf(
    BoardType.TRACKS to "Tracks",
    BoardType.VIAS to "Vias",
    BoardType.PADS to "Pads",
    BoardType.COPPER_AREAS to "Copper areas",
    BoardType.PART_OUTLINES to "Part outlines",
    BoardType.PART_NAMES to "Part names",
    BoardType.COURTYARDS to "Courtyards",
    BoardType.DRAWINGS to "Drawings",
)

/** What the eye of a flat board opens. */
internal fun viewMenu(document: DesignDocument): List<MenuEntry> = document.sight.run {
    val tools = document.tools
    fun switch(name: String, isOn: Boolean, change: (Boolean) -> Unit) = MenuItem(name, checked = isOn) { change(!isOn) }
    listOf(
        MenuItem("Lines still to route", submenu = {
            listOf(
                strength("Signals", this::signalLinks),
                strength("Ground and power", this::powerLinks),
                switch("All nets", hasAllLinks) { hasAllLinks = it },
                switch("Net groups\u2019 colours", hasGroupColours) { hasGroupColours = it },
            )
        }),
        MenuItem("Objects", submenu = {
            TYPES.map { (type, name) -> switch(name, showing.shows(type)) { show(type, it) } }
        }),
        switch("Net names on tracks", hasNetNames) { hasNetNames = it },
        switch("Dim what isn\u2019t selected", showing.dims) { change(showing.copy(dims = it)) },
        strength("Other side\u2019s copper", this::otherCopper),
        switch("Selection filter", !tools.choice.picker.kinds.isEverything || tools.choice.picker.kinds.isAsked) {
            tools.choice.picker.kinds.isAsked = it
            if (!it) tools.choice.picker.kinds.chooseEverything()
        },
        switch("Drawings", document.drawings.isShown) { document.drawings.isAsked = it },
        switch("Variants", document.variants.isShown) { document.variants.isAsked = it },
        switch("Second view", document.small.isOpen) { document.small.isOpen = it },
        MenuLine,
        MenuItem("Grid", detail = shortMillimetres(snaps.pitch), submenu = {
            Snaps.GRIDS.map { MenuItem(shortMillimetres(it), checked = it == snaps.pitch) { snaps = snaps.copy(pitch = it) } }
        }),
        backgroundItem(document.wishes),
        MenuItem("Snap to", submenu = {
            listOf(
                switch("Grid", snaps.grid) { snaps = snaps.copy(grid = it) },
                switch("Pads and vias", snaps.pads) { snaps = snaps.copy(pads = it) },
                switch("Tracks", snaps.tracks) { snaps = snaps.copy(tracks = it) },
                switch("Lines and middles", snaps.lines) { snaps = snaps.copy(lines = it) },
                switch("Equal gaps", snaps.gaps) { snaps = snaps.copy(gaps = it) },
            )
        }),
        MenuItem(turnOver.title, TraceIcons.TurnOver, checked = showing.isFromBack, onClick = ::seeOtherSide),
    )
}

/** A row for how strongly something is drawn, in hundredths, which leaves the menu open. */
private fun strength(name: String, of: KMutableProperty0<Int>) = MenuSetting(name) {
    val set = { value: Double -> of.set(value.roundToInt()) }
    NumberField(of.get().toDouble(), set, name, unit = Measure.Percent, onLive = set, limits = Limits(0.0, WHOLE), decimals = 0)
}

private const val WHOLE = 100.0

/** The menu of the eye of a view in space: from where [sight] shows the board, and what of it. */
internal fun solidViewMenu(document: DesignDocument, sight: SolidSight): List<MenuEntry> =
    document.solidKeys.menu(sight) + MenuLine + viewMenu(document)
