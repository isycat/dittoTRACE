package dittotrace.app

import dittotrace.autorouting.AutoRouteOptions
import dittotrace.autorouting.AutoRouteResult
import dittotrace.autorouting.AutoRouteStatus
import dittotrace.autorouting.OpenJoint
import dittotrace.board.Board
import dittotrace.board.ItemKey
import dittotrace.board.checks.Violation
import dittotrace.board.lengths.EqualNet
import dittotrace.board.rules.BoardCheck
import dittotrace.geometry.Box
import dittotrace.geometry.Point
import dittotrace.model.Layer
import dittotrace.model.LayerSet
import dittotrace.model.Severity
import dittotrace.model.Uuid
import dittotrace.project.Project

/**
 * What goes to and fro between a page and the worker that traces for it: a design as a file, and lines of words with tabs between them.
 * Each side numbers the things and nets of a board in its own way, so they go by their ids and names.
 */
internal object AutoWire {
    /** What a worker is asked to do with [open]. */
    fun order(open: OpenBoard, options: AutoRouteOptions): String {
        val names = open.view.board.nets
        val area = options.area?.run { "$left $top $right $bottom" }.orEmpty()
        val layers = options.layers?.joinToString(" ") { "${it.id}" }.orEmpty()
        val head = line(open.board.file, area, layers, options.aim.name, options.mostVias ?: "", options.movesOld, options.nets != null)
        return (listOf(head) + options.nets.orEmpty().map(names::name)).joinToString("\n")
    }

    /** The board that [order] is about, as [design] has it, and what to do with it. */
    fun readOrder(order: String, design: ByteArray): Pair<OpenBoard, AutoRouteOptions> {
        val lines = order.split('\n')
        val words = Words(lines.first())
        val open = open(design, words.next())
        val area = words.numbers()
        val layers = words.numbers()
        val options = AutoRouteOptions(
            area = if (area.isEmpty()) null else area.let { (left, top, right, bottom) -> Box(left, top, right, bottom) },
            layers = if (layers.isEmpty()) null else layersOf(layers),
            aim = AutoRouteOptions.Aim.valueOf(words.next()),
            mostVias = words.next().toIntOrNull(),
            movesOld = words.next().toBoolean(),
            nets = if (words.next().toBoolean()) lines.drop(1).mapNotNullTo(HashSet(), open.view.board.nets::find) else null,
        )
        return open to options
    }

    /** What there is to tell of a run on the board of [before], where only pieces, connections and nets that differ from it are named. */
    fun news(news: AutoNews, before: OpenBoard): String {
        val head = news.run { line(stage.name, wanted, open, vias, faults) }
        val pieces = news.copper.pieces.map { piece ->
            line(piece.layer?.id ?: "", piece.width, piece.hole, piece.points.joinToString(" ") { "${it.x} ${it.y}" })
        }
        val board = before.view.board
        fun idOf(handle: Int) = board.items.find(handle)?.id ?: ""
        val links = news.left.links.map {
            line(board.nets.name(it.net), "${it.from.x} ${it.from.y} ${it.to.x} ${it.to.y}", idOf(it.a), idOf(it.b))
        }
        val nets = news.left.nets.map { (net, now) -> line(board.nets.name(net), now.missing, now.length) }
        val counts = line(pieces.size, links.size)
        return (listOf(head, news.copper.away.joinToString(" "), counts) + pieces + links + nets).joinToString("\n")
    }

    fun readNews(text: String, open: OpenBoard): AutoNews {
        val lines = text.split('\n')
        val head = Words(lines.first())
        val away = lines[1].split(' ').mapNotNullTo(HashSet(), Uuid::parse)
        val counts = Words(lines[2])
        val (pieceCount, linkCount) = counts.number() to counts.number()
        val rest = lines.drop(HEAD_LINES)
        val pieces = rest.take(pieceCount).map { line ->
            val words = Words(line)
            val layer = words.next().toIntOrNull()?.let { layersOf(listOf(it)).first() }
            val width = words.number()
            val hole = words.number()
            RoutePiece(layer, words.numbers().chunked(2) { (x, y) -> Point(x, y) }, width, isOwn = true, hole)
        }
        val left = readLeft(rest.drop(pieceCount).take(linkCount), rest.drop(pieceCount + linkCount), open.view.board)
        val stage = AutoRouteStatus.Stage.valueOf(head.next())
        return AutoNews(stage, head.number(), head.number(), head.number(), head.number(), BoardSoFar(NewCopper(pieces, away), left))
    }

    private fun readLeft(links: List<String>, nets: List<String>, board: Board): StillToRoute {
        val handles = handlesOf(board)
        fun handle(id: String) = Uuid.parse(id)?.let(handles::get) ?: NOWHERE
        val missing = links.mapNotNull { line ->
            val words = Words(line)
            val net = board.nets.find(words.next())
            val (x, y, toX, toY) = words.numbers()
            net?.let { MissingLink(it, Point(x, y), Point(toX, toY), handle(words.next()), handle(words.next())) }
        }
        val soFar = nets.mapNotNull { line ->
            val words = Words(line)
            board.nets.find(words.next())?.let { it to NetSoFar(words.number(), words.next().toDouble()) }
        }
        return StillToRoute(missing, soFar.toMap())
    }

    private fun handlesOf(board: Board): Map<Uuid, Int> =
        HashMap<Uuid, Int>().also { map -> board.items.forEach { handle, item -> map[item.id] = handle } }

    /** How many lines stand before the pieces. */
    private const val HEAD_LINES = 3

    /** The handle of what is not on the board that was there before. */
    private const val NOWHERE = -1

    fun end(end: AutoEnd): String {
        val board = end.after.view.board
        val result = end.result
        fun idOf(key: ItemKey) = "${board.items[key.handle].id} ${key.part.name} ${key.index}"
        val joints = result.open.map {
            line(
                board.nets.name(it.net),
                it.reason.name,
                "${it.from.at.x} ${it.from.at.y} ${it.to.at.x} ${it.to.at.y}",
                idOf(it.from.item),
                idOf(it.to.item),
            )
        }
        val faults = result.faults.map {
            line(
                it.check.name,
                it.severity.name,
                it.text.replace('\n', ' '),
                "${it.at.x} ${it.at.y} ${it.layer.id}",
                it.items.joinToString(";", transform = ::idOf),
                unequalWords(it.unequal),
            )
        }
        return (listOf(line(end.after.board.file, result.wanted, result.vias, joints.size)) + joints + faults).joinToString("\n")
    }

    fun readEnd(text: String, design: ByteArray): AutoEnd {
        val lines = text.split('\n')
        val head = Words(lines.first())
        val after = open(design, head.next())
        val board = after.view.board
        val handles = handlesOf(board)
        fun key(text: String): ItemKey? {
            val (id, part, index) = text.split(' ')
            val handle = Uuid.parse(id)?.let(handles::get) ?: return null
            return ItemKey(handle, ItemKey.Part.valueOf(part), index.toInt())
        }
        val wanted = head.number()
        val vias = head.number()
        val count = head.number()
        val joints = lines.drop(1).take(count).mapNotNull { joint(Words(it), board, ::key) }
        val faults = lines.drop(1 + count).map { fault(Words(it), board, ::key) }
        return AutoEnd(after, AutoRouteResult(board, wanted, joints, vias, faults))
    }

    private fun joint(words: Words, board: Board, key: (String) -> ItemKey?): OpenJoint? {
        val net = board.nets.find(words.next()) ?: return null
        val reason = OpenJoint.Reason.valueOf(words.next())
        val (x, y, toX, toY) = words.numbers()
        val from = key(words.next()) ?: return null
        val to = key(words.next()) ?: return null
        return OpenJoint(net, OpenJoint.End(Point(x, y), from), OpenJoint.End(Point(toX, toY), to), reason)
    }

    private fun fault(words: Words, board: Board, key: (String) -> ItemKey?): Violation {
        val check = BoardCheck.valueOf(words.next())
        val severity = Severity.valueOf(words.next())
        val text = words.next()
        val (x, y, layer) = words.numbers()
        val items = words.next().split(';').filter { it.isNotEmpty() }.mapNotNull(key)
        val on = layersOf(listOf(layer)).firstOrNull() ?: Layer.UNDEFINED
        val unequal = words.next().takeIf { it.isNotEmpty() }?.let { unequal(it, words, board) }
        return Violation(check, severity, text, items, items.map { board.items[it.handle].id }, Point(x, y), on, unequal = unequal)
    }

    private fun unequalWords(fault: Violation.Unequal?): String = fault?.run {
        line(group, within, longest.name, longest.there, shortest.name, shortest.there, isInTime, isInPair)
    }.orEmpty()

    private fun unequal(group: String, words: Words, board: Board): Violation.Unequal? {
        val within = words.number()
        val (longest, shortest) = List(2) {
            val name = words.next()
            val there = words.next().toDouble()
            board.nets.find(name)?.let { EqualNet(it, name, there) }
        }
        return Violation.Unequal(
            group,
            within,
            longest ?: return null,
            shortest ?: return null,
            words.next().toBoolean(),
            words.next().toBoolean(),
        )
    }

    private fun open(design: ByteArray, file: String): OpenBoard {
        val project = Project.read(design)
        return OpenBoard.of(project, checkNotNull(project.head.board(file)))
    }

    private fun layersOf(ids: List<Int>) = LayerSet.of(LayerSet.ALL.filter { it.id in ids })

    private fun line(vararg words: Any) = words.joinToString("\t")

    /** The words of a [line], one after the other. */
    private class Words(line: String) {
        private val all = line.split('\t').iterator()

        fun next(): String = all.next()

        fun number(): Int = next().toInt()

        fun numbers(): List<Int> = next().split(' ').filter { it.isNotEmpty() }.map { it.toInt() }
    }
}
