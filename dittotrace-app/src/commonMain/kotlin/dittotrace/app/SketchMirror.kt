package dittotrace.app

import dittotrace.board.Board
import dittotrace.board.BoardShape
import dittotrace.board.Constraint
import dittotrace.board.Constraint.Anchor
import dittotrace.board.Constraint.Kind
import dittotrace.board.Constraint.Member
import dittotrace.board.edited
import dittotrace.board.editing.DeleteItems
import dittotrace.drawing.Figure
import dittotrace.geometry.Point
import dittotrace.geometry.toReal
import dittotrace.model.Outcome
import dittotrace.model.Uuid
import kotlin.math.roundToInt

/** A mirror of [curves] across [axis]: the line picked last, the curves picked before it. */
internal class SketchMirror(val axis: BoardShape, val curves: List<BoardShape>)

/** Draws curves of the sketch [open] on [ground] again. */
internal class SketchCopying(private val ground: SketchGround, private val open: OpenSketch) {
    /** The mirror that what is picked asks for, or null where that is not some curves and then a line. */
    val mirror: SketchMirror? get() = open.scene?.mirrorOf(open.picks.all)

    /** Draws the curves picked first again across the line picked last. */
    fun mirror() {
        val (scene, mirror) = (open.scene ?: return) to (mirror ?: return)
        val (board, new) = scene.mirrored(mirror)
        open.add(new)
        open.picks.take(emptyList())
        ground.keep("Mirror", board, emptySet())
    }

    /** Draws the curves that are picked again beside them, out from their middle. */
    fun offset() {
        val offset = SketchOffset(open.scene ?: return, open.offsetPicked.ifEmpty { return })
        keep("Offset", offset.made(offset.startingDistance, isOut = true) ?: return ground.refuse(OffsetPlacing.NO_ROOM))
    }

    /** Begins to place an offset of the curve at [at] and of all that is joined to it. */
    fun beginOffset(at: Point) {
        val scene = open.scene ?: return
        val pick = scene.curveAt(at, SKETCH_REACH * ground.pixel) as? SketchPick.Curve ?: return
        val from = scene.shape(pick.id)?.takeIf { it.figure.isCurve } ?: return
        val curves = scene.connected(pick).filterIsInstance<SketchPick.Curve>().mapNotNull {
            scene.shape(it.id)
        }.filter { it.figure.isCurve }
        // The one that is pressed comes first, so that it has the size that is shown.
        val placing = OffsetPlacing(SketchOffset(scene, listOf(from) + (curves - from)), from, at)
        placing.made?.let { open.add(it.new) }
        open.made.place(placing)
    }

    /** The offset that is picked, by its size or by one of its copies. */
    val flippable: Constraint?
        get() {
            val offsets = open.scene?.ties.orEmpty().filter { it.kind == Kind.OFFSET }
            return open.picks.all.firstNotNullOfOrNull { pick ->
                when (pick) {
                    is SketchPick.Tie -> offsets.find { it.id == pick.id }
                    is SketchPick.Curve -> offsets.find { it.members[0].id == pick.id }
                    else -> null
                }
            }
        }

    /** Draws the offset that is picked on the other side of what it copies, as far off that. What else held the copies goes with them. */
    fun flipOffset() {
        val (scene, tie) = (open.scene ?: return) to (flippable ?: return)
        val made = scene.flipped(tie) ?: return ground.refuse(NO_ROOM_THERE)
        keep("Flip the offset's side", made)
    }

    /** This sketch with what [tie] belongs to on the other side, or null where that has no room. */
    private fun SketchScene.flipped(tie: Constraint): OffsetMade? {
        val chain = board.offsetsWith(tie)
        val copies = chain.mapNotNullTo(HashSet()) { board.handles[it.members[0].id] }
        val without = (DeleteItems(copies).applyTo(board) as? Outcome.Done)?.design ?: return null
        val left = SketchScene(without, ids)
        val isOut = SketchOffset(this, chain.mapNotNull { shape(it.members[1].id) }).isOutside(tie)
        val offset = SketchOffset(left, chain.mapNotNull { left.shape(it.members[1].id) })
        return tie.value?.let { offset.made(it, !isOut, tie.sum) }
    }

    private fun keep(step: String, made: OffsetMade) {
        open.add(made.new)
        open.picks.take(emptyList())
        ground.keep(step, made.board, emptySet())
    }

    private companion object {
        const val NO_ROOM_THERE =
            "The other side has no room: a circle or an arc there is smaller than the offset. Offset by less, or keep it on this side"
    }
}

/** The curves that are picked, to offset. */
internal val OpenSketch.offsetPicked: List<BoardShape>
    get() = picks.all.filterIsInstance<SketchPick.Curve>().mapNotNull { scene?.shape(it.id) }.filter { it.figure.isCurve }

/** The mirror that [picks] ask for: some curves, and then the line to mirror them across; null for anything else. */
internal fun SketchScene.mirrorOf(picks: List<SketchPick>): SketchMirror? {
    val curves = picks.filterIsInstance<SketchPick.Curve>().mapNotNull { shape(it.id) }.filter { it.figure.isCurve }
    val axis = curves.lastOrNull()?.takeIf { it.figure is Figure.Segment } ?: return null
    return SketchMirror(axis, curves.dropLast(1)).takeIf { it.curves.isNotEmpty() }
}

/** Whether this is one of the curves that dittoCAD's sketches have: a line, a circle or an arc. */
internal val Figure.isCurve: Boolean get() = this is Figure.Segment || this is Figure.Circle || this is Figure.Arc

/**
 * The board of this sketch with the curves of [mirror] drawn again across its axis, and those. Each point is held symmetric to the one it
 * mirrors, but one on the axis, which the copy shares; each circle is as large as the one it mirrors.
 */
internal fun SketchScene.mirrored(mirror: SketchMirror): Pair<Board, Set<Uuid>> {
    val axis = mirror.axis.figure as Figure.Segment
    val way = (axis.end - axis.start).toReal().let { it / it.length }
    fun across(point: Point): Point {
        val off = (point - axis.start).toReal()
        val to = axis.start.toReal() + way * (2 * off.dot(way)) - off
        return Point(to.x.roundToInt(), to.y.roundToInt())
    }
    val twins = mirror.curves.associate { curve ->
        val graphic = curve.graphic.copy(figure = curve.figure.mapped(::across))
        curve.id to curve.copy(id = Uuid.random(), graphic = graphic, isLocked = false).asConstruction(false)
    }
    val ties = ArrayList<Constraint>()
    fun tie(kind: Kind, vararg members: Member) {
        ties += Constraint(Uuid.random(), kind, members.toList())
    }
    for (point in points) {
        val copies = point.members.mapNotNull { member -> twins[member.id]?.let { Member(it.id, member.anchor.mirrored(it.figure)) } }
        val first = copies.firstOrNull() ?: continue
        val own = point.members.first { it.id in twins }
        if (across(point.at).distance(point.at) <= ON_AXIS) {
            tie(Kind.COINCIDENT, own, first)
        } else {
            tie(Kind.SYMMETRIC, own, first, Member(mirror.axis.id))
        }
        copies.drop(1).forEach { tie(Kind.COINCIDENT, first, it) }
    }
    // An arc is as large by its ends already, and what says that twice keeps it from being pulled.
    for ((old, twin) in twins) if (twin.figure is Figure.Circle) tie(Kind.EQUAL_RADIUS, Member(old), Member(twin.id))
    val made = board.edited {
        twins.values.forEach { add(it) }
        ties.forEach { add(it) }
    }
    return made to twins.values.mapTo(LinkedHashSet()) { it.id }
}

/** This figure with each of its places [across] a line. An arc runs the other way round then, so that its ends change places. */
private fun Figure.mapped(across: (Point) -> Point): Figure = when (this) {
    is Figure.Segment -> Figure.Segment(across(start), across(end))
    is Figure.Circle -> Figure.Circle(across(center), across(edge))
    is Figure.Arc -> Figure.Arc(across(end), across(mid), across(start), across(center))
    else -> this
}

/** Which anchor of the mirrored [figure] mirrors this one. */
private fun Anchor.mirrored(figure: Figure): Anchor = when {
    figure !is Figure.Arc -> this
    this == Anchor.START -> Anchor.END
    this == Anchor.END -> Anchor.START
    else -> this
}

/** A place that moves by no more than so many nanometres when it is mirrored is on the axis. */
private const val ON_AXIS = 2.0
