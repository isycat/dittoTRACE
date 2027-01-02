package dittotrace.painting

import dittotrace.board.ItemKey
import dittotrace.board.view.BoardView
import dittotrace.board.view.DimensionForm
import dittotrace.board.view.DrawnItem
import dittotrace.board.view.FootprintItem
import dittotrace.board.view.PlacedItem
import dittotrace.board.view.TableForm
import dittotrace.board.view.TextBoxForm
import dittotrace.board.view.ZoneItem
import dittotrace.geometry.ErrorSide
import dittotrace.geometry.Point
import dittotrace.geometry.PolygonSet
import dittotrace.geometry.Segment
import dittotrace.geometry.ThickSegment
import dittotrace.model.Layer
import dittotrace.work.mapInParallel
import kotlin.concurrent.Volatile

/** What of a board is shown, and how. */
data class Showing(
    val isFromBack: Boolean = false,
    val hidden: Set<Layer> = AT_FIRST,
    val colours: LayerColours = LayerColours(),
    /** The types of things that are not shown on any layer. */
    val hiddenTypes: Set<BoardType> = setOf(BoardType.COURTYARDS),
    /** What is shown although its type isn't, as while it is chosen. */
    val kept: Kept = Kept.NOTHING,
    /** Whether all on the layer for assembly is shown. */
    val hasOutlines: Boolean = false,
    /** Whether the shape and the name of each part are shown, where those types are, on both sides and whatever is printed. */
    val hasBodies: Boolean = true,
    /** Whether what footprints have on the layer for drawings is shown. */
    val hasPartNotes: Boolean = false,
    /** Whether the board itself is shown within its edge. */
    val hasFace: Boolean = true,
    /** Whether all else is darker while something is chosen. */
    val dims: Boolean = true,
    /** How many hundredths are left of the colour of the outer copper that is not looked at. With 0 it isn't shown. */
    val otherCopper: Int = HUNDRED,
) {
    /** The outer copper on the side that is not looked at. */
    val otherSide: Layer get() = if (isFromBack) Layer.FRONT_COPPER else Layer.BACK_COPPER

    /** How many hundredths are left of the colour of [layer]. */
    fun strengthOf(layer: Layer): Int = if (layer == otherSide) otherCopper else HUNDRED

    /** The colour that [layer] is seen in while nothing is dimmed. */
    fun colourOf(layer: Layer): Rgb = faint(colours[layer], strengthOf(layer))

    /** Whether anything on [layer] is seen. */
    fun shows(layer: Layer): Boolean = layer !in hidden && strengthOf(layer) > 0

    /** Whether things of [type] are shown. */
    fun shows(type: BoardType): Boolean = type !in hiddenTypes

    /** Whether [item] is shown on the layers that are: its type is, or it is kept. */
    fun shows(item: PlacedItem): Boolean = item.type !in hiddenTypes || item in kept

    fun with(type: BoardType, isShown: Boolean): Showing = copy(hiddenTypes = if (isShown) hiddenTypes - type else hiddenTypes + type)

    /** Seen from the other side, where what was shown of the near side's print, mask and paste is shown of that one's. */
    fun turnedOver(): Showing {
        val others = (ON_FRONT zip ON_BACK).flatMap { (front, back) -> listOf(front to back, back to front) }.toMap()
        return copy(isFromBack = !isFromBack, hidden = hidden.mapTo(HashSet()) { others[it] ?: it })
    }

    companion object {
        /** What is not shown until the person asks for it: the print of the far side, and what is only for making the board. */
        val AT_FIRST: Set<Layer> = setOf(Layer.BACK_SILK, Layer.FRONT_MASK, Layer.BACK_MASK, Layer.FRONT_PASTE, Layer.BACK_PASTE)

        /** What lies on the copper of each side, from the copper up. */
        val ON_FRONT: List<Layer> = listOf(Layer.FRONT_MASK, Layer.FRONT_PASTE, Layer.FRONT_SILK)
        val ON_BACK: List<Layer> = listOf(Layer.BACK_MASK, Layer.BACK_PASTE, Layer.BACK_SILK)
    }
}

/**
 * The triangles of a board, layer by layer. Each layer is worked out once, when it is first shown, and what is shown is put together
 * from them. Corners are in millimetres from ([fromX], [fromY]), the middle of the board, where small numbers keep them exact. What
 * is as it was in a painting [before], of an earlier state of the board, is taken from there.
 */
class BoardPainting(private val view: BoardView, before: BoardPainting? = null) : FlatPainting {
    private val middle = view.box.let { if (it.width < 0) null else it.center }
    override val fromX: Double = before?.fromX ?: ((middle?.x ?: 0) / FlatEye.BOARD_UNITS)
    override val fromY: Double = before?.fromY ?: ((middle?.y ?: 0) / FlatEye.BOARD_UNITS)

    /** The copper layers, the front one first. */
    val copper: List<Layer> = copperLayers(view.board.layers.copperCount)

    /** The sheets of [before], which are not kept with all the paintings before that one. */
    private val old: Map<Sheet, Flat> = before?.let { it.old + it.made }.orEmpty()

    /** The sheets that were worked out. Another thread can read it at any time, so the map itself never changes. */
    @Volatile
    private var made: Map<Sheet, Flat> = emptyMap()

    private val face: Face = on(Layer.EDGE_CUTS) { true }.let { edges -> before?.face?.takeIf { it.isOf(edges) } ?: Face(view, edges) }

    /** What the board itself covers: all within its edge but what is cut out of it, or nothing where the edge isn't closed. */
    val ground: PolygonSet get() = face.area
    private val faceCorners: List<Cut> by lazy { listOf(corners(Corners.KEPT) { it.add(face.area) }) }

    /** This, with all that is seen at first worked out, or what was seen [before]: too much work to do it while a picture is drawn. */
    fun ready(): BoardPainting {
        val (below, above) = Showing().order()
        val usual = (below + above).flatMap { listOf(Sheet.Of(it), Sheet.NamesOn(it)) } + HOLES + Sheet.Plated(isFromBack = false) +
            PartSide.entries.flatMap { side -> side.named.map(Sheet::NamesOn) + Sheet.Bodies(side) }
        (usual + old.keys).forEach(::flat)
        faceCorners
        return this
    }

    /** Whether this is what [view] looks like. */
    fun isOf(view: BoardView): Boolean = view === this.view

    /**
     * What [showing] asks for as triangles that lie one over the other. The
     * items with the handles in [lit] stand out, footprints with their pads and print. An area does not, because it would hide the board.
     * Those with the handles in [gone] are left out, but for areas. The copper of the nets in [clear] keeps its own colour while the
     * rest is dimmed.
     */
    fun triangles(showing: Showing, lit: Set<Int> = emptySet(), gone: Set<Int> = emptySet(), clear: Set<Int> = emptySet()): FlatMesh {
        val (below, above) = showing.order()

        val isDimmed = showing.dims && (lit.isNotEmpty() || clear.isNotEmpty())
        val wanted = Wanted(showing.hiddenTypes, showing.kept + Kept(lit), gone)

        // What is dimmed twice isn't darker than by the stronger of the two.
        fun shown(colour: Rgb, strength: Int = HUNDRED) = Coat(faint(colour, if (isDimmed) minOf(DIMMED_TO, strength) else strength))

        fun all(layers: List<Layer>) = layers.flatMap { layer ->
            val colour = shown(showing.colours[layer], showing.strengthOf(layer)).copy(opacity = LayerColours.opacityOf(layer))
            listOf(Sheet.Of(layer), Sheet.NamesOn(layer)).map { flat(it).only(wanted) to colour }
        }

        fun chosen(layers: List<Layer>) = if (lit.isEmpty()) {
            emptyList()
        } else {
            layers.flatMap { listOf(Sheet.Of(it), Sheet.NamesOn(it)) }.map { flat(it).only(lit - gone) to Coat(SheetColours.CHOSEN) }
        }

        fun plain(sheet: Sheet, colour: Coat) = flat(sheet).only(wanted) to colour

        fun parts(side: PartSide): List<Pair<List<Cut>, Coat>> = showing.partsOn(side).flatMap { (sheet, colour) ->
            listOf(plain(sheet, shown(colour)), flat(sheet).only(lit - gone) to Coat(SheetColours.CHOSEN))
        }

        val (far, near) = if (showing.isFromBack) PartSide.FRONT to PartSide.BACK else PartSide.BACK to PartSide.FRONT
        val face =
            listOfNotNull(
                (faceCorners to Coat(faceColour(showing.colours))).takeIf {
                    showing.hasFace &&
                        Layer.EDGE_CUTS !in showing.hidden
                },
            )
        val rings = listOf(
            plain(Sheet.Plated(showing.isFromBack), shown(LayerColours.RING)),
            plain(Sheet.Rims, shown(LayerColours.RIM)),
        )
        // Mask and paste of the near side are often open over a hole, which must not hide it.
        val openings = above.filter { it in OPENINGS }
        val hole = plain(Sheet.Holes, Coat(LayerColours.HOLE))
        val notes = listOfNotNull(
            plain(Sheet.PartNotes, shown(showing.colours[Layer.DRAWINGS])).takeIf { showing.hasPartNotes && Layer.DRAWINGS in above },
        )
        val copper = showing.full().order().first.filter { it.isCopper }
        val clearCopper = if (isDimmed) copperOf(clear, showing, lit + gone) else emptyList()
        return FlatMesh(
            face + all(below) + rings + clearCopper + chosen(copper) + all(openings) + hole + parts(far) +
                parts(near) +
                notes +
                all(above - openings) + chosen(above - Layer.EDGE_CUTS),
        )
    }

    /** The copper of [nets] in its own colours, but that of the things with the handles in [without]. */
    private fun copperOf(nets: Set<Int>, showing: Showing, without: Set<Int>): List<Pair<List<Cut>, Coat>> {
        if (nets.isEmpty()) return emptyList()
        fun own(sheet: Sheet, coat: Coat) = flat(sheet).ofNets(nets, without) to coat
        return showing.full().order().first.filter { it.isCopper }
            .map { own(Sheet.Of(it), Coat(showing.colours[it], LayerColours.opacityOf(it))) } +
            own(Sheet.Plated(showing.isFromBack), Coat(LayerColours.RING))
    }

    /** The board itself where it covers [area] moved by [way], while its edge is pulled or carried. */
    fun face(area: PolygonSet, way: Point, colours: LayerColours): FlatMesh = FlatMesh(
        listOf(
            listOf(
                Corners(this, FlatEye.BOARD_UNITS).also {
                    it.add(area.moved(way), Corners.KEPT)
                }.toCut(),
            ) to Coat(faceColour(colours)),
        ),
    )

    private fun faceColour(colours: LayerColours) = faint(colours[Layer.EDGE_CUTS], FACE_PERCENT, LayerColours.HOLE)

    /** The shape of the parts on [side], and their names where they aren't printed on a layer that is shown. */
    private fun Showing.partsOn(side: PartSide): List<Pair<Sheet, Rgb>> {
        if (!hasBodies) return emptyList()
        val isNear = (side == PartSide.BACK) == isFromBack
        val (below, above) = order()
        val names = side.named.filter { it !in below && it !in above }
        return listOf(Sheet.Bodies(side) to if (isNear) LayerColours.BODY else LayerColours.FAR_BODY) +
            names.map { Sheet.NamesOn(it) to if (isNear) LayerColours.NAME else LayerColours.FAR_NAME }
    }

    /** The layers that are shown, from the far side to the near one: those that holes go through, and those over them. */
    private fun Showing.order(): Pair<List<Layer>, List<Layer>> {
        val stack = if (isFromBack) copper else copper.reversed()
        val (far, near) = with(Showing) { if (isFromBack) ON_FRONT to ON_BACK else ON_BACK to ON_FRONT }
        val rooms = listOf(Layer.BACK_COURTYARD, Layer.FRONT_COURTYARD).filter { shows(BoardType.COURTYARDS) }
        val outlines = if (isFromBack) Layer.BACK_FABRICATION else Layer.FRONT_FABRICATION
        val over = near + listOfNotNull(outlines.takeIf { hasOutlines }) + rooms + Layer.DRAWINGS + Layer.EDGE_CUTS
        return Pair((far.reversed() + stack).filter(::shows), over.filter(::shows))
    }

    /** This with all copper at its full strength, as what is chosen has it. */
    private fun Showing.full(): Showing = copy(otherCopper = HUNDRED)

    /**
     * The layers that [item] is drawn on, the nearest first, and last those that aren't shown but for the shapes and names of parts.
     * Holes are seen whatever is shown, and are not among them.
     */
    fun layersOf(item: PlacedItem, showing: Showing): List<Layer> {
        val isWanted = showing.shows(item) && (showing.hasPartNotes || !item.isNoteInPart)
        if (!item.isSeen || !isWanted) return emptyList()
        val (below, above) = showing.order()
        val shown = (below + above).asReversed().filter { it in item.layers && (item !is ZoneItem || item.isOn(it)) }
        val others = PartSide.entries.flatMap { side -> showing.partsOn(side).map { it.first } }.flatMap { sheet ->
            when {
                sheet is Sheet.NamesOn && item.isPartName -> listOf(sheet.layer)
                sheet is Sheet.Bodies && (showing.shows(BoardType.PART_OUTLINES) || item in showing.kept) &&
                    item.key in shapes.getValue(sheet.side) -> item.layers.toList()
                else -> emptyList()
            }
        }
        return shown + others.filter { it in item.layers && it !in shown }
    }

    /** The lines that show the shapes of the parts on each side. */
    private val shapes: Map<PartSide, Set<ItemKey>> by lazy {
        PartSide.entries.associateWith { side -> view.bodies(side).mapTo(HashSet()) { it.key } }
    }

    /** How many layers are drawn over [layer], or the largest number where it isn't drawn. */
    fun depth(layer: Layer, showing: Showing): Int {
        val (below, above) = showing.order()
        return (below + above).asReversed().indexOf(layer).takeIf { it >= 0 } ?: Int.MAX_VALUE
    }

    /** Whether anything of [item] is drawn. A footprint is, where one of its parts is. */
    fun draws(item: PlacedItem, showing: Showing): Boolean = when {
        item is FootprintItem -> item.parts.any { draws(it, showing) }
        item.hole != null -> showing.shows(item)
        else -> layersOf(item, showing).isNotEmpty()
    }

    /** Whether the area has copper on [layer], or keeps things off it. Nothing is drawn of the latter, but it can be found by its edge. */
    private fun ZoneItem.isOn(layer: Layer) = item.rule != null || shape(layer) != null

    /**
     * The shapes of the items with [handles] on each layer that is shown, but for areas, in the order in which they lie over each other.
     * They are in the hand, so that they are seen at their full strength on the other side too.
     */
    fun shapes(handles: Set<Int>, showing: Showing): List<Pair<Coat, PolygonSet>> {
        val items = handles.mapNotNull { view[ItemKey(it)] }.filter { it !is ZoneItem }
        val (below, above) = showing.full().order()
        fun of(sheet: Sheet) = PolygonSet().also { set -> on(sheet).filter { it.key.handle in handles }.forEach { sheet.add(it, set) } }

        fun on(layers: List<Layer>) = layers.map { layer ->
            Coat(showing.colours[layer], LayerColours.opacityOf(layer)) to PolygonSet().also { set ->
                items.flatMap { (it as? FootprintItem)?.parts ?: listOf(it) }.filter { it.isSeen && layer in it.layers && !it.isNoteInPart }
                    .forEach { it.drawTo(set, layer, ERROR) }
            }
        }
        val parts = PartSide.entries.flatMap { showing.partsOn(it) }.map { (sheet, colour) -> Coat(colour) to of(sheet) }
        val round = listOf(
            Coat(LayerColours.RING) to of(Sheet.Plated(showing.isFromBack)),
            Coat(LayerColours.RIM) to of(Sheet.Rims),
            Coat(LayerColours.HOLE) to of(Sheet.Holes),
        )
        return (on(below) + round + parts + on(above)).filter { it.second.isNotEmpty() }
    }

    private fun flat(sheet: Sheet): Flat = made[sheet] ?: flat(sheet, on(sheet)) { item ->
        if (sheet is Sheet.Of) cornersOn(sheet.layer, item) else corners(sheet.rim) { sheet.add(item, it) }
    }.also { made = made + (sheet to it) }

    /** What is on [sheet], in the order in which it lies over each other. */
    private fun on(sheet: Sheet): List<PlacedItem> = when (sheet) {
        // Areas lie under the tracks and pads that they flow around.
        is Sheet.Of -> on(sheet.layer) { !it.isPartName && !it.isNoteInPart }.sortedBy { it !is ZoneItem }
        is Sheet.NamesOn -> on(sheet.layer) { it.isPartName }
        is Sheet.Bodies -> view.bodies(sheet.side)
        is Sheet.Plated -> allDrilled().filter { it.isPlated }
        Sheet.PartNotes -> on(Layer.DRAWINGS) { it.isNoteInPart }
        Sheet.Rims -> allDrilled().filter { !it.isPlated }
        Sheet.Holes -> allDrilled()
    }

    /** Adds to [into] what [item] covers on this. */
    private fun Sheet.add(item: PlacedItem, into: PolygonSet) {
        when (this) {
            is Sheet.Of -> item.drawTo(into, layer, ERROR)
            is Sheet.NamesOn -> item.drawTo(into, layer, ERROR)
            is Sheet.Bodies -> item.drawTo(into, item.layers.first(), ERROR)
            is Sheet.Plated -> {
                item.addRingTo(into, if (isFromBack) copper.reversed() else copper, ERROR)
                item.hole?.widened(RING)?.addTo(into, ERROR, ErrorSide.INSIDE)
            }
            Sheet.PartNotes -> item.drawTo(into, Layer.DRAWINGS, ERROR)
            Sheet.Rims -> item.hole?.widened(RING)?.addTo(into, ERROR, ErrorSide.INSIDE)
            Sheet.Holes -> item.hole?.addTo(into, ERROR, ErrorSide.INSIDE)
        }
    }

    /** Around a hole without copper the ring is all there is to see. The dark of a hole keeps its size, so that it hides no ring. */
    private val Sheet.rim: Float? get() = when (this) {
        Sheet.Rims -> RIM
        Sheet.Holes -> Corners.KEPT
        else -> null
    }

    private fun ThickSegment.widened(by: Int) = ThickSegment(segment, width + by)

    private inline fun on(layer: Layer, isWanted: (PlacedItem) -> Boolean): List<PlacedItem> {
        val items = ArrayList<PlacedItem>()
        view.forEach(layer, view.box) { if (it.isSeen) items += it }
        return items.filter(isWanted)
    }

    /** The corners of [item] on [layer]. The triangles of an area are kept with its copper, so they are not made a second time. */
    private fun cornersOn(layer: Layer, item: PlacedItem): Cut {
        val area = (item as? ZoneItem)?.shape(layer) as? PolygonSet
        return if (area != null) {
            Corners(this, FlatEye.BOARD_UNITS).also { it.add(area, Corners.KEPT) }.toCut()
        } else {
            corners { item.drawTo(it, layer, ERROR) }
        }
    }

    private inline fun corners(rim: Float? = null, add: (PolygonSet) -> Unit): Cut =
        Corners(this, FlatEye.BOARD_UNITS).also { it.add(PolygonSet().also(add), rim) }.toCut()

    private val PlacedItem.isSeen: Boolean get() = (this as? DrawnItem)?.isVisible != false

    private fun allDrilled(): List<PlacedItem> = buildList { view.forEachDrilled(view.box) { add(it) } }

    /** The [items] of a [sheet], each with its [corners]. Those that the sheet had before are not worked out again. */
    private fun flat(sheet: Sheet, items: List<PlacedItem>, corners: (PlacedItem) -> Cut): Flat {
        val known = old[sheet]?.pieces.orEmpty()
        val pieces = items.map { item -> known[item.key]?.takeIf { it.item === item } }
        val fresh = pieces.indices.filter { pieces[it] == null }
        fun make(number: Int) = items[fresh[number]].let { Piece(it, corners(it)) }
        val made = if (fresh.size < WORTH_SHARING) fresh.indices.map(::make) else mapInParallel(fresh.size, ::make)
        val next = made.iterator()
        return Flat(pieces.map { it ?: next.next() }, BoardType.PART_OUTLINES.takeIf { sheet is Sheet.Bodies })
    }

    private companion object {
        /** How far a drawn curve may be off, in the board's units: 5 micrometres. */
        const val ERROR = 5_000

        /** How much wider than its hole a ring is: 50 micrometres on each side. */
        const val RING = 100_000

        /** The same on one side, in millimetres. */
        const val RIM = 0.05f

        val OPENINGS = setOf(Layer.FRONT_MASK, Layer.BACK_MASK, Layer.FRONT_PASTE, Layer.BACK_PASTE)

        /** From so many things on they are worked out by several threads. */
        const val WORTH_SHARING = 64
    }
}

/** Adds what this shows on [layer]: of a table or a box with text the lines and letters, and not all that is within. */
internal fun PlacedItem.drawTo(into: PolygonSet, layer: Layer, error: Int) {
    when (val form = (this as? DrawnItem)?.form) {
        is TableForm -> {
            for (line in form.lines) {
                ThickSegment(
                    line.segment,
                    line.stroke.width.coerceAtLeast(THINNEST),
                ).addTo(into, error, ErrorSide.INSIDE)
            }
            form.cells.forEach { it.addTextTo(into, 0, error, ErrorSide.INSIDE) }
        }
        is DimensionForm -> {
            form.addTo(into, 0, error, ErrorSide.INSIDE)
            form.text.addTo(into, 0, error, ErrorSide.INSIDE)
        }
        is TextBoxForm -> if (form.source.isKnockout) addTo(into, layer, 0, error, ErrorSide.INSIDE) else form.drawTo(into, error)
        else -> addTo(into, layer, 0, error, ErrorSide.INSIDE)
    }
}

private fun TextBoxForm.drawTo(into: PolygonSet, error: Int) {
    addTextTo(into, 0, error, ErrorSide.INSIDE)
    if (!source.hasBorder) return
    val width = source.border.width.coerceAtLeast(THINNEST)
    corners.indices.forEach {
        ThickSegment(Segment(corners[it], corners[(it + 1) % corners.size]), width).addTo(into, error, ErrorSide.INSIDE)
    }
}

/** A line that has no width is still drawn: a tenth of a millimetre wide. */
private const val THINNEST = 100_000

private val HOLES = listOf(Sheet.Rims, Sheet.Holes)

/** What a painting is put together from, one over the other. */
private sealed interface Sheet {
    /** All on [layer] but the names of the parts. */
    data class Of(val layer: Layer) : Sheet

    /** The references of the parts, which can be shown or not whatever else is on [layer]. */
    data class NamesOn(val layer: Layer) : Sheet

    /** The shapes of the parts on [side]. */
    data class Bodies(val side: PartSide) : Sheet

    /** What footprints have on the layer for drawings. */
    data object PartNotes : Sheet

    /** The copper around holes that it goes through, as it is on the outermost layer. */
    data class Plated(val isFromBack: Boolean) : Sheet

    /** The edges of holes without copper. */
    data object Rims : Sheet

    data object Holes : Sheet
}

/** The triangles of an [item]. */
private class Piece(val item: PlacedItem, val cut: Cut)

/** What of a sheet is drawn: all but the [hiddenTypes], of which those that are [kept] are, and but what is [gone]. */
private class Wanted(val hiddenTypes: Set<BoardType>, val kept: Kept, val gone: Set<Int>)

/** The things on a sheet in the order in which they lie over each other, all of one [type] or each of its own. Areas are the first. */
private class Flat(private val all: List<Piece>, private val type: BoardType?) {
    val pieces: Map<ItemKey, Piece> by lazy { all.associateBy { it.item.key } }
    private val whole by lazy { all.map { it.cut } }
    private val types by lazy { all.mapNotNullTo(HashSet()) { it.type } }
    private val Piece.type: BoardType? get() = this@Flat.type ?: item.type

    fun only(handles: Set<Int>): List<Cut> = all.filter { it.item !is ZoneItem && it.item.key.handle in handles }.map { it.cut }

    /** Those of [nets] but the ones with the handles in [without]. */
    fun ofNets(nets: Set<Int>, without: Set<Int>): List<Cut> =
        all.filter { it.item !is ZoneItem && it.item.net > 0 && it.item.net in nets && it.item.key.handle !in without }.map { it.cut }

    /** Areas stay also where they are gone. */
    fun only(wanted: Wanted): List<Cut> = when {
        wanted.gone.isEmpty() && types.none { it in wanted.hiddenTypes } -> whole
        else -> all.filter {
            (it.item is ZoneItem || it.item.key.handle !in wanted.gone) && (it.type !in wanted.hiddenTypes || it.item in wanted.kept)
        }.map { it.cut }
    }
}

/** So many [hundredths] of [colour] over what is [behind]. */
private fun faint(colour: Rgb, hundredths: Int, behind: Rgb = LayerColours.GROUND): Rgb {
    fun part(shift: Int): Int {
        val ground = behind shr shift and FULL
        return (ground + ((colour shr shift and FULL) - ground) * hundredths / HUNDRED) shl shift
    }
    return part(RED) or part(GREEN) or part(0)
}

private const val FULL = 0xFF
private const val RED = 16
private const val GREEN = 8
private const val HUNDRED = 100

/** How many hundredths of a colour are left where it is dimmed, as what isn't chosen is while something else is. */
private const val DIMMED_TO = 45

/** The copper layers of a board that has [count] of them, the front one first. */
fun copperLayers(count: Int): List<Layer> = listOf(Layer.FRONT_COPPER) + (1..count - 2).map { Layer(2 * it + 2) } + Layer.BACK_COPPER
