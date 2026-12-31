package dittotrace.app

import dittotrace.board.Barcode
import dittotrace.board.Board
import dittotrace.board.BoardSetup
import dittotrace.board.BoardText
import dittotrace.board.Dimension
import dittotrace.board.StackLayer
import dittotrace.board.StackSheet
import dittotrace.board.Stackup
import dittotrace.board.editing.StackPresets
import dittotrace.board.project.BoardDefaults
import dittotrace.board.project.LayerClass
import dittotrace.board.project.NewDimension
import dittotrace.board.project.NewText
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.project.Project
import dittotrace.project.boardSettings
import dittotrace.project.withBoardSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SetupPagesTest {
    private val document = SmallDesign.document().also { it.take(OpenBoard.of(it.project, checkNotNull(it.board)), it.project) }
    private val edits get() = RulesEdits(document)
    private val board get() = assertNotNull(edits.board)

    private val Board.insulation get() = stackup.layers.filter { it.kind == StackLayer.Kind.DIELECTRIC }

    private fun fourLayers(): Board {
        StackChoice(document, edits, board).choose(StackPresets.shipped.first { it.settings.copper.size == 4 }.name)
        return board
    }

    @Test
    fun coreAndPrepregShareAnotherThickness() {
        val four = fourLayers()
        val thin = assertNotNull(four.withThickness(1_000_000))
        assertEquals(1_000_000, thin.stackup.thickness)
        assertEquals(1_000_000, thin.setup.thickness)
        val (before, after) = listOf(four, thin).map { board -> board.insulation.map { it.thickness } }
        assertTrue(before.zip(after).all { (old, new) -> new in 1..<old })
        assertEquals(before[0].toDouble() / before[1], after[0].toDouble() / after[1], 0.01)
        assertEquals(four.stackup.layers.filter { !it.isInsulation }, thin.stackup.layers.filter { !it.isInsulation })
        assertNull(four.withThickness(100_000), "The copper alone is thicker")
    }

    @Test
    fun sheetsThatKeepTheirThicknessStay() {
        val four = fourLayers()
        val at = four.stackup.layers.indexOfFirst { it.isInsulation }
        val kept = four.stackup.layers[at].sheets.single().copy(isThicknessLocked = true)
        val held = four.withLayer(at) { it.copy(sheets = listOf(kept, kept.copy(isThicknessLocked = false))) }
        assertEquals(four.setup.thickness + kept.thickness, held.setup.thickness)
        val thick = assertNotNull(held.withThickness(2_500_000))
        assertEquals(2_500_000, thick.stackup.thickness)
        assertEquals(kept, thick.stackup.layers[at].sheets.first())
        val all = held.stackup.layers.indices.fold(held) { now, index ->
            now.withLayer(index) { layer -> layer.copy(sheets = layer.sheets.map { it.copy(isThicknessLocked = true) }) }
        }
        assertNull(all.withThickness(2_500_000))
    }

    @Test
    fun oneSheetIsChangedAmongSeveral() {
        val at = board.stackup.layers.indexOfFirst { it.isInsulation }
        val two = board.withLayer(at) { it.copy(sheets = it.sheets + it.sheets) }
        val changed = two.withSheet(at, StackSheet(100_000, "Kapton"), at = 1)
        assertEquals(listOf(two.stackup.layers[at].sheets[0], StackSheet(100_000, "Kapton")), changed.stackup.layers[at].sheets)
    }

    @Test
    fun copperLayersAreRenamedInTheirOwnRight() {
        edits.change("Rename", board.withName(Layer.FRONT_COPPER, " Top "))
        fun name(layer: Layer) = board.nameOf(board.stackup.layers.first { it.layer == layer })
        assertEquals("Top", name(Layer.FRONT_COPPER))
        assertEquals("Back copper", name(Layer.BACK_COPPER))
        for (taken in listOf("top", "", "Front copper".uppercase())) {
            assertNotNull(board.nameProblem(Layer.BACK_COPPER, taken), taken)
            assertEquals(board, board.withName(Layer.BACK_COPPER, taken))
        }
        val usual = board.withName(Layer.FRONT_COPPER, "Front copper")
        assertTrue(Layer.FRONT_COPPER !in usual.layers.names)
        document.undo.undo()
        assertEquals("Front copper", name(Layer.FRONT_COPPER))
    }

    @Test
    fun theFinishGoesBackToTheUsualOneAndTheStackStays() {
        val at = board.stackup.layers.indexOfFirst { it.isInsulation }
        val stacked = board.withSheet(at, StackSheet(1_000_000, "Kapton")).setup
        val finished = stacked.copy(
            stackup = stacked.stackup?.copy(finish = "ENIG", edgeConnector = Stackup.EdgeConnector.BEVELLED, hasEdgePlating = true),
            maskExpansion = -10_000,
            pasteMarginRatio = -0.1,
            allowsMaskBridges = true,
            vias = stacked.vias.copy(hasFrontMask = false, isFilled = true),
        )
        assertEquals(stacked, finished.withUsualFinish())
    }

    @Test
    fun dashesAreAsKicadHasThem() {
        val setup = BoardSetup()
        assertEquals(Dashes(12.0, 3.0), setup.dashes)
        assertEquals(setup, setup.withDashes(Dashes()))
        val changed = setup.withDashes(Dashes(9.5, 4.0))
        assertEquals(mapOf("dashed_line_dash_ratio" to "9.5", "dashed_line_gap_ratio" to "4"), changed.plotting)
        assertEquals(Dashes(9.5, 4.0), changed.dashes)
    }

    @Test
    fun whatIsAddedFollowsTheDefaultsOfTheBoard() {
        val text = NewText(Point(700_000, 900_000), 120_000, isItalic = true, isUpright = false)
        val defaults = BoardDefaults().run {
            copy(
                lines = lines + (LayerClass.SILK to 170_000) + (LayerClass.EDGES to 80_000) + (LayerClass.OTHER to 190_000),
                texts = texts + (LayerClass.SILK to text) + (LayerClass.OTHER to text),
                dimensions = NewDimension(unit = Dimension.Unit.MIL, textPlace = Dimension.TextPlace.IN_LINE, extensionOffset = 700_000),
            )
        }
        document.change("Defaults", document.project.withDefaults(defaults))
        document.take(OpenBoard.of(document.project, checkNotNull(document.board)), document.project)
        val open = checkNotNull(document.openBoard)
        val at = listOf(Point(5_000_000, 5_000_000))
        fun put(kind: PutKind) = checkNotNull(NewThings(open, Layer.FRONT_COPPER, null).put(kind, at).board)
        val format = put(PutKind.TEXT).all<BoardText>().single().content.format
        assertEquals(text, NewText(format.size, checkNotNull(format.thickness), format.isItalic, format.isKeptUpright))
        assertEquals(900_000, put(PutKind.BARCODE).all<Barcode>().single().textHeight)
        val line = Figure.Segment(Point.ZERO, at.single())
        fun width(layer: Layer) = NewThings(open, layer, null).drawn(line).graphic.stroke.width
        assertEquals(listOf(170_000, 80_000), listOf(width(Layer.FRONT_COPPER), width(Layer.EDGE_CUTS)))
        document.drawings.add(DrawingKind.SIZES)
        val size = checkNotNull(document.openBoard).view.board.all<Dimension>().first()
        assertEquals(Dimension.Unit.MIL, size.value.unit)
        assertEquals(Dimension.LineStyle(190_000, 1_270_000, 700_000, Dimension.TextPlace.IN_LINE), size.lines)
        assertEquals(text.size, size.text.content.format.size)
    }

    private fun Project.withDefaults(defaults: BoardDefaults): Project {
        val board = head.boards.single()
        return withBoardSettings(board, defaults.putInto(boardSettings(board)))
    }

    @Test
    fun allOfTheDefaultsGoBackInOneStep() {
        val before = edits.settings
        edits.change("Texts", BoardDefaults(texts = BoardDefaults().texts + (LayerClass.COPPER to NewText())).putInto(before))
        edits.change("Dashes", board.setup.withDashes(Dashes(5.0, 5.0)))
        edits.resetDefaults(board)
        assertEquals(BoardDefaults(), BoardDefaults.of(edits.settings))
        assertEquals(Dashes(), board.setup.dashes)
        document.undo.undo()
        assertEquals(Dashes(5.0, 5.0), board.setup.dashes)
    }

    @Test
    fun theTabOpensAtThePageThatIsSearchedFor() {
        usualTerms(document).single { "via tenting" in it.title }.run()
        assertEquals(SetupPage.FINISH, document.setup.page)
        val names = document.commands().map { it.label }
        assertEquals(names.indexOf("Rules") - 1, names.indexOf("Board setup"))
    }
}
