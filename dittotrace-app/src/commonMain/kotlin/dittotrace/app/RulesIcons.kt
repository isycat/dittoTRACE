package dittotrace.app

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.DittoIcons

/** The symbols of the pages of the rules and of the board's setup, and of libraries. */
internal object RulesIcons {
    /** The layers of a board. */
    val Layers: ImageVector by lazy { DittoIcons.symbol(LAYERS_PATH) }

    /** What the outside of a board is finished with. */
    val Finish: ImageVector by lazy { DittoIcons.symbol(FINISH_PATH) }

    /** What texts and lines are like that are added. */
    val Defaults: ImageVector by lazy { DittoIcons.symbol(DEFAULTS_PATH) }

    /** Libraries of parts. */
    val Libraries: ImageVector by lazy { DittoIcons.symbol(LIBRARIES_PATH) }

    /** Takes over what a library has. */
    val Update: ImageVector by lazy { DittoIcons.symbol(UPDATE_PATH) }

    /** Shows two states beside each other. */
    val Compare: ImageVector by lazy { DittoIcons.symbol(COMPARE_PATH) }

    private const val LAYERS_PATH =
        "M151-386q-12-8.94-11.5-23.47T152.08-433q8.3-6 18.11-6 9.81 0 17.81 6l292 227 292-227q8.32-6 18.16-6t18.09 5.97q12 8." +
            "95 12.38 23.49Q821-395 809-386L517-159q-16.5 13-36.75 13T443-159L151-386Zm292 75L181-515q-23-17.88-23-46.94T181-609l" +
            "262-204q16.5-13 36.75-13T517-813l262 204q23 17.88 23 46.94T779-515L517-311q-16.5 13-36.75 13T443-311Zm37-47 262-204-" +
            "262-204-262 204 262 204Zm0-204Z"
    private const val FINISH_PATH =
        "M583-40H440q-14.45 0-24.23-9.78Q406-59.55 406-74v-250q0-14.45 9.77-24.23Q425.55-358 440-358h41v-133H140q-24.75 0-42." +
            "37-17.63Q80-526.25 80-551v-193q0-24.75 17.63-42.38Q115.25-804 140-804h83v-42q0-14.45 9.77-24.22Q242.55-880 257-880h5" +
            "09q14.45 0 24.22 9.78Q800-860.45 800-846v152q0 14.45-9.78 24.22Q780.45-660 766-660H257q-14.45 0-24.23-9.78Q223-679.5" +
            "5 223-694v-50h-83v193h341q24.75 0 42.38 17.62Q541-515.75 541-491v133h42q14.45 0 24.22 9.77Q617-338.45 617-324v250q0 " +
            "14.45-9.78 24.22Q597.45-40 583-40Zm-117-60h91v-198h-91v198ZM283-720h457v-100H283v100Zm183 620h91-91ZM283-720v-100 10" +
            "0Z"
    private const val DEFAULTS_PATH =
        "M304.5-174.58Q290-189.17 290-210v-490H130q-20.83 0-35.42-14.62Q80-729.24 80-750.12 80-771 94.58-785.5 109.17-800 130" +
            "-800h420q20.83 0 35.42 14.62Q600-770.76 600-749.88q0 20.88-14.58 35.38Q570.83-700 550-700H390v490q0 20.83-14.62 35.4" +
            "2Q360.76-160 339.88-160q-20.88 0-35.38-14.58Zm360 0Q650-189.17 650-210v-290h-80q-20.83 0-35.42-14.62Q520-529.24 520-" +
            "550.12q0-20.88 14.58-35.38Q549.17-600 570-600h260q20.83 0 35.42 14.62Q880-570.76 880-549.88q0 20.88-14.58 35.38Q850." +
            "83-500 830-500h-80v290q0 20.83-14.62 35.42Q720.76-160 699.88-160q-20.88 0-35.38-14.58Z"
    private const val LIBRARIES_PATH =
        "M180-80q-24.75 0-42.37-17.63Q120-115.25 120-140v-483q-17-6-28.5-21.39T80-680v-140q0-24.75 17.63-42.38Q115.25-880 140" +
            "-880h680q24.75 0 42.38 17.62Q880-844.75 880-820v140q0 20.22-11.5 35.61T840-623v483q0 24.75-17.62 42.37Q804.75-80 780" +
            "-80H180Zm0-540v480h600v-480H180Zm-40-60h680v-140H140v140Zm250 260h180q12.75 0 21.38-8.68 8.62-8.67 8.62-21.5 0-12.82" +
            "-8.62-21.32-8.63-8.5-21.38-8.5H390q-12.75 0-21.37 8.68-8.63 8.67-8.63 21.5 0 12.82 8.63 21.32 8.62 8.5 21.37 8.5Zm90" +
            " 40Z"
    private const val UPDATE_PATH =
        "M220-477q0 63 23.5 109.5T307-287l30 21v-94q0-13 8.5-21.5T367-390q13 0 21.5 8.5T397-360v170q0 13-8.5 21.5T367-160H197" +
            "q-13 0-21.5-8.5T167-190q0-13 8.5-21.5T197-220h100l-15-12q-64-51-93-111t-29-134q0-94 49.5-171.5T342-766q11-5 21 0t14 " +
            "16q5 11 0 22.5T361-710q-64 34-102.5 96.5T220-477Zm520-6q0-48-23.5-97.5T655-668l-29-26v94q0 13-8.5 21.5T596-570q-13 0" +
            "-21.5-8.5T566-600v-170q0-13 8.5-21.5T596-800h170q13 0 21.5 8.5T796-770q0 13-8.5 21.5T766-740H665l15 14q60 56 90 120t" +
            "30 123q0 93-48 169.5T623-195q-11 6-22.5 1.5T584-210q-5-11 0-22.5t16-17.5q65-33 102.5-96T740-483Z"
    private const val COMPARE_PATH =
        "M422-120H180q-24 0-42-18t-18-42v-600q0-24 18-42t42-18h242v-50q0-13 8.5-21.5T452-920q13 0 21.5 8.5T482-890v820q0 13-8" +
            ".5 21.5T452-40q-13 0-21.5-8.5T422-70v-50ZM180-222h242v-277L180-222Zm362 102v-375l238 273v-558H542v-60h238q24 0 42 18" +
            "t18 42v600q0 24-18 42t-42 18H542Z"
}
