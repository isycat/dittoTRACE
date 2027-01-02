package dittotrace.app

/** What the app calls the keys and words that stand in files. */
internal object FileWords {
    /** The name of a value, or the title of a list. Most are called in files as they are everywhere. */
    fun of(key: String): String = NAMES[key]?.second ?: layerWords(key)?.takeIf { '-' in key } ?: plain(key)

    /** One of the things in the list at [key]. */
    fun one(key: String): String = NAMES[key]?.first ?: of(key)

    /** What a [text] at [key] says. */
    fun value(key: String, text: String): String = when (text) {
        "true" -> if (key in OPPOSITES) OFF else YES
        "false" -> if (key in OPPOSITES) ON else NO
        else -> when (key) {
            "footprint" -> text.withoutMark()
            "thickness" -> measured(key, text)
            "net" -> text.removePrefix("/")
            "area", "layer" -> plain(text)
            else -> text
        }
    }

    fun plain(text: String): String = text.replace('-', ' ').replaceFirstChar(Char::uppercase)

    const val YES = "Yes"
    const val NO = "No"

    /** How a switch on a part stands. */
    const val ON = "On"
    const val OFF = "Off"

    /** What a part can be left out of, by its name in files, and the switch for that, which is on where nothing is said. */
    val LEFT_OUT = mapOf(
        "parts list" to "In the parts list",
        "board" to "On the board",
        "placement" to "In the placement file",
        "schematic" to "In the schematic",
        "simulation" to "In the simulation",
    )

    /** Said of what is left out, where the app says what is there. */
    val OPPOSITES = setOf("not fitted", "not in parts list", "not on board", "not in placement", "not in simulation")

    /** One of them, and several or the value itself. */
    private val NAMES: Map<String, Pair<String, String>> = mapOf(
        "parts" to ("Part" to "Parts"),
        "symbols" to ("Part" to "Parts"),
        "schematic" to ("Sheet" to "Sheets"),
        "sheets" to ("Sheet" to "Sheets"),
        "boards" to ("Board" to "Boards"),
        "areas" to ("Copper area" to "Copper areas"),
        "drawings" to ("Drawing" to "Drawings"),
        "groups" to ("Group" to "Groups"),
        "labels" to ("Name" to "Names"),
        "global labels" to ("Name" to "Names on all sheets"),
        "sheet labels" to ("Name" to "Names on the sheet above"),
        "directives" to ("Net group" to "Net groups"),
        "rule areas" to ("Area" to "Areas"),
        "net classes" to ("Net group" to "Net groups"),
        "nets in classes" to ("Net group" to "Nets in groups"),
        "text variables" to ("Text variable" to "Text variables"),
        "variants" to ("Variant" to "Variants"),
        "texts" to ("Text" to "Texts"),
        "files" to ("File" to "Files"),
        "footprints" to ("Footprint library" to "Footprint libraries"),
        "design blocks" to ("Block library" to "Block libraries"),
        "no connects" to ("Not-connected mark" to "Not-connected marks"),
        "accepted" to ("Allowed problem" to "Allowed problems"),
        "checks" to ("Check" to "Checks"),
        "stack" to ("Layer" to "Stack"),
        "component classes" to ("Part class" to "Part classes"),
        "outline" to ("Corner" to "Outline"),
        "turned" to ("Rotation" to "Rotation"),
        "back" to ("Side" to "Side"),
        "from" to ("Symbol" to "Symbol"),
        "not fitted" to ("Fitted" to "Fitted"),
        "not in parts list" to ("In the parts list" to "In the parts list"),
        "not on board" to ("On the board" to "On the board"),
        "not in placement" to ("In the placement file" to "In the placement file"),
        "not in simulation" to ("In the simulation" to "In the simulation"),
        "joins" to ("Pads" to "Pads"),
        "as" to ("Fill" to "Fill"),
        "hole" to ("Drill" to "Drill"),
        "microvia" to ("Laser via" to "Laser via"),
        "microvia-hole" to ("Laser via drill" to "Laser via drill"),
        "on" to ("Layer" to "Layer"),
        "finish" to ("Copper finish" to "Copper finish"),
        "color" to ("Colour" to "Colour"),
    )
}

/** What this line says with [word]. One that stands alone says yes, and where it is missing no; which side it is on is always said. */
internal fun FileLine.said(word: String): String? {
    val values = words[word]
    return when {
        word == "back" -> if (values == null) "Front" else "Back"
        word == "turned" && values == null -> "0°"
        values == null -> null
        values.isEmpty() -> FileWords.YES
        else -> values.joinToString(", ") { answer(word, it) }
    }
}

private fun answer(word: String, value: String): String = when (value) {
    "true" -> FileWords.YES
    "false" -> FileWords.NO
    else -> measured(word, value)
}

internal val FileLine.sizesInWords: String? get() = sizes.takeIf { it.isNotEmpty() }?.joinToString(", ") { measured("", it) }
