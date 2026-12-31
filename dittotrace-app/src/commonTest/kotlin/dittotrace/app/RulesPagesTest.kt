package dittotrace.app

import dittotrace.board.TrackSegment
import dittotrace.board.Zone
import dittotrace.board.ZoneJoin
import dittotrace.board.ZoneStyle
import dittotrace.board.editing.StackPresets
import dittotrace.board.editing.StackSettings
import dittotrace.board.rules.LeastSizes
import dittotrace.files.Json
import dittotrace.geometry.Angle
import dittotrace.geometry.Point
import dittotrace.geometry.Polygon
import dittotrace.geometry.Polyline
import dittotrace.model.Layer
import dittotrace.model.LayerSet
import dittotrace.model.Uuid
import dittotrace.model.copperStack
import dittotrace.nets.NetClass
import dittotrace.nets.NetPattern
import dittotrace.project.Project
import dittotrace.routing.RouteMode
import dittotrace.routing.Router
import dittotrace.routing.RoutingSettings
import dittotrace.routing.SizeChoices
import dittotrace.routing.at
import dittotrace.routing.sizes
import dittotrace.routing.startTrack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RulesPagesTest {
    private val document = SmallDesign.document()
    private val edits get() = RulesEdits(document)
    private val stack get() = StackChoice(document, edits, assertNotNull(edits.board))
    private val copper get() = assertNotNull(edits.board).layers.copperCount

    @Test
    fun aPresetFillsTheStackInOneStep() {
        val name = StackPresets.shipped.first { it.settings.copper.size == 4 }.name
        stack.choose(name)
        assertEquals(4, copper)
        assertEquals(name, stack.name)
        document.undo.undo()
        assertEquals(2, copper)
    }

    @Test
    fun aStackThatWasChangedSaysOfWhichPreset() {
        val name = StackPresets.shipped.first { it.settings.copper.size == 4 }.name
        stack.choose(name)
        val board = assertNotNull(edits.board)
        val index = board.stackup.layers.indexOfFirst { it.layer.toString() == board.layers.enabled.copperStack().first().toString() }
        edits.change("Thicker", board.withSheet(index, board.stackup.layers[index].sheets.first().copy(thickness = 70_000)))
        assertEquals(name, stack.name)
        assertTrue(stack.isChanged)
    }

    @Test
    fun layersWithSomethingOnThemAreAskedAbout() {
        val (two, four) = listOf(2, 4).map { count -> StackPresets.shipped.first { it.settings.copper.size == count }.name }
        stack.choose(four)
        val board = assertNotNull(edits.board)
        val corners = listOf(Point(0, 0), Point(9_000_000, 0), Point(9_000_000, 9_000_000))
        val inner = board.layers.enabled.copperStack()[1]
        edits.change(
            "Area",
            board.edited {
                add(Zone(Uuid.random(), Polygon(Polyline(corners, closed = true)), LayerSet.of(inner), board.nets.find("/A")!!))
            },
        )
        val choice = stack
        choice.choose(two)
        assertEquals(two, choice.asked)
        assertEquals(4, copper)
        assertEquals(
            "Remove Inner 1 and Inner 2?" to "$two has no inner layers. The A area on Inner 1 is deleted with it.",
            choice.question(two),
        )
        choice.remove()
        assertEquals(2, copper)
        assertNull(choice.asked)
    }

    @Test
    fun theSmallestSizesGoBackToTheUsualOnes() {
        val usual = LeastSizes()
        edits.change("As usual", edits.settings.withUsualSizes())
        edits.set("Track", "${RulesEdits.DESIGN}.rules.min_track_width", 130_000)
        edits.set("Via", "${RulesEdits.DESIGN}.rules.min_via_diameter", 450_000)
        fun least() = OpenBoard.of(document.project, assertNotNull(document.board)).rules.settings.least
        assertEquals(usual.copy(trackWidth = 130_000, viaDiameter = 450_000), least())
        edits.change("Restore", edits.settings.withUsualSizes())
        assertEquals(usual, least())
    }

    @Test
    fun aGroupIsRenamedUnlessTheNameIsTaken() {
        edits.change("Add", edits.classes.with(NetClass("One")).with(NetClass("Two")))
        edits.rename(edits.classes.classes.getValue("One"), " Two ")
        assertEquals(setOf("One", "Two"), edits.classes.classes.keys)
        edits.rename(edits.classes.classes.getValue("One"), "Three")
        assertEquals(setOf("Three", "Two"), edits.classes.classes.keys)
        assertEquals("Three", document.rules.group)
    }

    @Test
    fun aGroupSaysWhetherTracksAreNarrowAtPads() {
        fun widths(isNarrow: Boolean?): Set<Int> {
            edits.change("Default", edits.classes.with(edits.classes.default.copy(trackWidth = 2_000_000, narrowsAtPads = isNarrow)))
            val rules = OpenBoard.of(document.project, assertNotNull(document.board)).rules
            val router = Router(rules, RoutingSettings(RouteMode.WALK_AROUND, narrowsAtPads = isNarrow == false))
            val (from, to) = listOf(SmallDesign.LEFT, SmallDesign.RIGHT).map { Point(it, SmallDesign.MIDDLE) }
            val pad = router.at(from).first { it.net > 0 }
            assertNull(router.startTrack(from, pad, Layer.FRONT_COPPER, router.sizes(SizeChoices(), pad, Layer.FRONT_COPPER, from)))
            router.move(to)
            router.fix(to, isLast = true)
            return router.commit().all<TrackSegment>().map { it.width }.toSet()
        }
        assertEquals(setOf(2_000_000), widths(isNarrow = false))
        assertEquals(setOf(1_000_000, 2_000_000), widths(isNarrow = true))
    }

    @Test
    fun aPresetOfOnesOwnCanBeRenamedAndRemoved() {
        stack.copy()
        val kept = stack.presets.own.single().name
        assertEquals(kept, stack.name)
        stack.rename("Mine")
        assertEquals("Mine", stack.name)
        stack.delete()
        assertTrue(stack.presets.own.isEmpty())
    }

    @Test
    fun twoMoreLayersLeaveTheBoardAsThick() {
        val before = StackSettings.of(assertNotNull(edits.board))
        val after = before.withTwoMore()
        fun StackSettings.thickness() = copper.sum() + dielectrics.sumOf { of -> of.sheets.sumOf { it.thickness } }
        assertEquals(before.thickness(), after.thickness())
        assertEquals(4, after.copper.size)
    }

    @Test
    fun aNetIsInTheGroupItsNameIsLike() {
        edits.change(
            "Add",
            edits.classes.with(NetClass("Group", trackWidth = 300_000)).run {
                copy(patterns = listOf(NetPattern("/A*", "Group")))
            },
        )
        val groups = NetGroups.of(edits.classes, listOf("", "/A", "/B"))
        assertEquals(listOf(listOf("/B"), listOf("/A")), groups.map { it.nets })
        assertEquals(300_000, groups.last().sizes.trackWidth)
        edits.change("Rename", edits.classes.with(groups.last().group.copy(name = "Fast"), "Group"))
        assertEquals("Fast", edits.classes.patterns.single().className)
        edits.change("Remove", edits.classes.without(edits.classes.classes.getValue("Fast")))
        assertTrue(edits.classes.classes.isEmpty() && edits.classes.patterns.isEmpty())
    }

    @Test
    fun newAreasAndSizesAreKept() {
        val style = NewAreas.of(edits.settings).copy(clearance = 200_000, padJoin = ZoneJoin.SOLID)
        edits.change("Areas", NewAreas.put(style, edits.settings))
        assertEquals(style, NewAreas.of(edits.settings))
        edits.set("Track", "${RulesEdits.DESIGN}.rules.min_track_width", 130_000)
        assertEquals(130_000, edits.length("${RulesEdits.DESIGN}.rules.min_track_width"))
        val opened = OpenBoard.of(document.project, assertNotNull(document.board))
        assertEquals(130_000, opened.rules.settings.least.trackWidth)
    }

    @Test
    fun newAreasAreAsKicadSaysAndOnlyWhatChangesIsWritten() {
        val zones = "${RulesEdits.DESIGN}.defaults.zones"
        val said = Json.parse(
            """{"border_display_style": 3, "border_hatch_pitch": 0.6, "corner_radius": 0.4, "corner_smoothing": 2, "fill_mode": 1,
            "hatch_gap": 1.6, "hatch_orientation": 45, "hatch_smoothing_level": 2, "hatch_smoothing_value": 0.3, "hatch_thickness": 1.10,
            "min_clearance": 0.41, "min_island_area": 12.5, "min_thickness": 0.01, "pad_connection": 3, "remove_islands": 2,
            "thermal_relief_gap": 0.42, "thermal_relief_spoke_width": 0.43, "of_later": 1}""",
        )
        val settings = edits.settings.with(zones, said)
        val style = ZoneStyle(
            clearance = 410_000,
            padJoin = ZoneJoin.SPOKES_FOR_HOLES,
            thermalGap = 420_000,
            spokeWidth = 430_000,
            corners = ZoneStyle.Corners.ROUND,
            cornerRadius = 400_000,
            islands = ZoneStyle.Islands.REMOVE_SMALL,
            minIslandArea = 12_500_000_000_000,
            mode = ZoneStyle.Mode.HATCH,
            hatch = ZoneStyle.Hatch(1_100_000, 1_600_000, Angle(45.0), smoothing = 2, smoothingValue = 0.3),
            edge = ZoneStyle.Edge.PLAIN,
            edgePitch = 600_000,
        )
        assertEquals(style, NewAreas.of(settings))
        assertEquals(settings, NewAreas.put(style, settings))
        val solid = NewAreas.put(style.copy(padJoin = ZoneJoin.SOLID), settings)
        assertEquals(settings.with("$zones.pad_connection", Json.of(2)), solid)
        assertEquals(ZoneStyle(), NewAreas.of(NewAreas.put(ZoneStyle(), settings)))
    }

    @Test
    fun teardropsAreSwitchedForOneKindOfPads() {
        val board = assertNotNull(edits.board)
        val changed = board.withTeardrops(atVias = false, { it.number == "1" }) { it.copy(isOn = true) }
        assertTrue(changed !== board)
    }

    @Test
    fun whatIsSetIsThereAfterSavingAndOpening() {
        stack.copy()
        val style = NewAreas.of(
            edits.settings,
        ).copy(clearance = 200_000, minWidth = 210_000, thermalGap = 220_000, padJoin = ZoneJoin.SOLID)
        edits.change("Areas", NewAreas.put(style, edits.settings))
        val opened = RulesEdits(DesignDocument(document.file, Project.read(document.project.toFile()), untitled = false))
        assertEquals(style, NewAreas.of(opened.settings))
        assertEquals(stack.name, StackChoice(document, opened, assertNotNull(opened.board)).name)
    }
}
