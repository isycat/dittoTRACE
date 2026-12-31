package dittotrace.app

/** What a part is, as its reference begins by custom. */
internal enum class PartKind(val one: String, vararg val prefixes: String) {
    CHIP("chip", "U", "IC"),
    CONNECTOR("connector", "J", "P", "CN", "X"),
    TRANSISTOR("transistor", "Q", "T"),
    DIODE("diode", "D", "LED"),
    CRYSTAL("crystal", "Y", "XTAL"),
    INDUCTOR("inductor", "L"),
    BEAD("ferrite bead", "FB"),
    FUSE("fuse", "F"),
    SWITCH("switch", "SW", "S"),
    RESISTOR("resistor", "R", "RN"),
    CAPACITOR("capacitor", "C"),
    TEST_POINT("test point", "TP"),
    HOLE("mounting hole", "H", "MH"),
    OTHER("part"),
    ;

    /** How [count] of them are called. */
    fun many(count: Int): String = when {
        count == 1 -> "1 $one"
        this == SWITCH -> "$count switches"
        else -> many(count, one)
    }

    /** Over a list of them. */
    val title: String get() = many(2).substringAfter(' ').replaceFirstChar(Char::uppercase)

    companion object {
        fun of(reference: String): PartKind {
            val prefix = reference.takeWhile { it.isLetter() }.uppercase()
            return entries.find { prefix in it.prefixes } ?: OTHER
        }

        /** How the parts with these [references] are called together. */
        fun inWords(references: List<String>): String = (references.map(::of).distinct().singleOrNull() ?: OTHER).many(references.size)
    }
}
