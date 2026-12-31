package dittotrace.app

import kotlin.test.Test
import kotlin.test.assertEquals

class ProblemRowsTest {
    private fun row(words: String, isError: Boolean = false) = ProblemRow(words, "R1", isError)

    private fun shown(problems: List<ProblemRow>, open: Set<String> = emptySet()) =
        folded(problems, open).map { "${problems[it.at].words} ${it.count} ${it.level}" }

    @Test
    fun fewEqualProblemsStandOneByOne() {
        assertEquals(List(3) { "Overlap 1 0" }, shown(List(3) { row("Overlap") }))
    }

    @Test
    fun manyEqualProblemsAreOneRowThatUnfolds() {
        val problems = listOf(row("Too close", isError = true)) + List(4) { row("Overlap") } + row("Too close", isError = true)
        assertEquals(listOf("Too close 1 0", "Too close 1 0", "Overlap 4 0"), shown(problems))
        val open = shown(problems, setOf("Overlap"))
        assertEquals(listOf("Overlap 4 0") + List(4) { "Overlap 1 1" }, open.drop(2))
        assertEquals(7, folded(problems, setOf("Overlap")).map { it.key }.distinct().size)
    }

    @Test
    fun aFoldedRowStandsForAllThatLieInIt() {
        val problems = listOf(row("Too close", isError = true)) + List(4) { row("Overlap") }
        val folded = folded(problems, emptySet()).last()
        assertEquals(listOf(1, 2, 3, 4), placesOf(folded.key, problems))
        assertEquals(listOf(0), placesOf(0, problems))
        assertEquals(emptyList(), placesOf(9, problems))
    }
}
