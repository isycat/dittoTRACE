import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult

// What others made of the program and the page, packed with its licence texts into a Kotlin file, for About.

/** Writes `ThirdPartyLicences.kt` from [list]. Fails when a library isn't in the list, or a licence or a text isn't. */
abstract class ThirdPartyLicences : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val list: RegularFileProperty

    /** The texts by the names that [list] has for them. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val texts: ConfigurableFileCollection

    @get:Internal
    abstract val root: DirectoryProperty

    /** Every library of the desktop programs and the page, as `group:name`. */
    @get:Input
    abstract val libraries: SetProperty<String>

    @get:OutputDirectory
    abstract val sources: DirectoryProperty

    private class Line(fields: List<String>) {
        val name = fields[2]
        val whose = fields[3]
        val licences = fields[4].split(' ')
        val from = fields[5].split(' ')
        val texts = fields[6].split(' ')
    }

    @TaskAction
    fun write() {
        val said = list.get().asFile.readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        val rows = said.map { row -> row.split("|").map(String::trim) }
        val allowed = rows.single { it[0] == "allow" }[1].split(' ').toSet()
        val written = rows.filter { it[0] != "allow" }
        for (row in written) check(row[0] in setOf("module", "part") && row.size == FIELDS) { "Not a line of the list: $row" }
        val lines = written.map { Line(it) }
        val top = root.get().asFile
        val held = texts.files.associateBy { it.relativeTo(top).invariantSeparatorsPath.removePrefix("third-party/licenses/") }
        val named = lines.flatMap { it.texts }.toSortedSet()
        val patterns = written.filter { it[0] == "module" }.flatMap { it[1].split(' ') }
            .map { pattern -> Regex(pattern.split('*').joinToString(".*") { Regex.escape(it) }) }
        val problems = libraries.get().filter { library -> patterns.none { it.matches(library) } }.map { "no module line covers $it" } +
            lines.flatMap { it.licences }.filter { it !in allowed }.map { "the licence $it is not allowed" } +
            (named - held.keys).map { "there is no text $it" } + (held.keys - named).map { "no line names the text $it" }
        check(problems.isEmpty()) { "third-party/third-party.txt is not right:\n" + problems.distinct().joinToString("\n") }

        val numbers = named.withIndex().associate { (at, name) -> name to at }
        val functions = numbers.map { (name, at) ->
            val text = held.getValue(name).readText().replace("\r\n", "\n").trimEnd()
            "    private fun text$at() = ${pieces(if (name.endsWith("REUSE.toml")) holders(text) else text)}"
        }
        val licences = lines.map { line ->
            val about = "${line.whose}.\n\nLicence: ${line.licences.joinToString(", ")}\n${line.from.joinToString("\n")}"
            "        licence(${pieces(line.name)}, ${pieces(about)}, ${line.texts.joinToString { "text${numbers.getValue(it)}()" }}),"
        }
        sources.file("ThirdPartyLicences.kt").get().asFile.writeText(
            """
            |@file:Suppress("ktlint")
            |
            |package dittotrace.desktop
            |
            |import com.isycat.compose.ditto.Licence
            |
            |/** What dittoTRACE holds and on what terms, from third-party/third-party.txt. */
            |internal object ThirdPartyLicences {
            |    fun all(): List<Licence> = listOf(
            |${licences.joinToString("\n")}
            |    )
            |
            |    private fun licence(name: List<String>, about: List<String>, vararg texts: List<String>) =
            |        Licence(name.joinToString(""), (listOf(about) + texts).joinToString("\n\n" + "-".repeat(80) + "\n\n") { it.joinToString("") })
            |
            |${functions.joinToString("\n\n")}
            |}
            |
            """.trimMargin(),
        )
    }

    /** The copyright holders in the kernel's REUSE.toml, under the licence that their files have. */
    private fun holders(reuse: String): String {
        val byLicence = sortedMapOf<String, MutableSet<String>>()
        for (part in reuse.split("[[annotations]]").drop(1)) {
            val licence = checkNotNull(LICENCE.find(part)) { "No licence in $part" }.groupValues[1]
            val said = part.substringAfter("SPDX-FileCopyrightText = ").substringBefore("SPDX-License-Identifier")
            val who = QUOTED.findAll(said).map { it.groupValues[1].replace("\\\"", "\"").replace("\\\\", "\\") }
            byLicence.getOrPut(licence) { sortedSetOf() } += who
        }
        check(byLicence.isNotEmpty()) { "The kernel's REUSE.toml names nobody" }
        return byLicence.entries.joinToString("\n\n") { (licence, who) -> "$licence, copyright:\n" + who.joinToString("\n") }
    }

    /** [text] as a list of Kotlin strings: no constant of the JVM is longer than 64 KB. */
    private fun pieces(text: String) = text.chunked(PIECE).joinToString(", ", "listOf(", ")") { piece ->
        piece.asIterable().joinToString("", "\"", "\"") {
            when (it) {
                '\n' -> "\\n"
                '\t' -> "\\t"
                '\u000c' -> ""
                '"', '\\', '$' -> "\\$it"
                else -> it.toString()
            }
        }
    }

    private companion object {
        const val FIELDS = 7
        const val PIECE = 16_000
        val LICENCE = Regex("""SPDX-License-Identifier = "([^"]+)"""")
        val QUOTED = Regex(""""((?:[^"\\]|\\.)*)"""")
    }
}

tasks.register<ThirdPartyLicences>("thirdPartyLicences") {
    description = "Packs the licences of what others made into the program."
    val top = rootProject.layout.projectDirectory
    root = top
    list = top.file("third-party/third-party.txt")
    texts.from(top.dir("third-party/licenses").asFileTree, top.dir("kernel/LICENSES").asFileTree)
    texts.from(top.file("kernel/REUSE.toml"), top.file("LICENSE"))
    sources = layout.buildDirectory.dir("generated/thirdParty")
    val desktops = listOf("linuxX64", "mingwX64", "macosArm64").map { "${it}CompileKlibraries" }
    for (built in desktops + "wasmJsRuntimeClasspath") {
        libraries.addAll(
            configurations.named(built).flatMap { it.incoming.resolutionResult.rootComponent }.map { first ->
                val seen = LinkedHashSet<ResolvedComponentResult>()
                val waiting = ArrayDeque(listOf(first))
                while (waiting.isNotEmpty()) {
                    val next = waiting.removeFirst()
                    if (seen.add(next)) next.dependencies.filterIsInstance<ResolvedDependencyResult>().mapTo(waiting) { it.selected }
                }
                seen.mapNotNull { it.id as? ModuleComponentIdentifier }.map { "${it.group}:${it.module}" }
            },
        )
    }
}
