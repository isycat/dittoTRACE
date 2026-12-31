package dittotrace.app

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.DittoIcons

/** The symbols of the rules' pages and of libraries. */
internal object RulesIcons {
    /** The layers of a board. */
    val Layers: ImageVector by lazy { DittoIcons.symbol(LAYERS_PATH) }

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
