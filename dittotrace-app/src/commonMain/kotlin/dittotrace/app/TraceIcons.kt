package dittotrace.app

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.DittoIcons

/** Material Symbols that dittoTRACE needs beside those of the shared parts. */
internal object TraceIcons {
    /** `flip_camera_ios` */
    val TurnOver: ImageVector by lazy { DittoIcons.symbol(TURN_OVER) }

    /** The colour of a layer. */
    val Swatch: ImageVector by lazy { DittoIcons.symbol(SWATCH) }

    /** An arrow, as the pointer's. */
    val Select: ImageVector by lazy { DittoIcons.symbol(SELECT) }

    /** A track with a bend between two pads. */
    val Route: ImageVector by lazy { DittoIcons.symbol(ROUTE) }

    private const val SELECT = "M280-140v-660l500 400H502L280-140Zm80-218 104-122h88L360-634v276Z"
    private const val ROUTE =
        "M240-120q-50 0-85-35t-35-85q0-50 35-85t85-35q21 0 40 7t34 19l406-406q-7-15-7-20 0-50 35-85t85-35v80q-17 0-28.5" +
            " 11.5T793-760q0 17 11.5 28.5T833-720q17 0 28.5-11.5T873-760h7q0 50-35 85t-85 35q-14 0-26-3L353-262q7 11 7 22" +
            " 0 50-35 85t-85 35Zm0-80q17 0 28.5-11.5T280-240q0-17-11.5-28.5T240-280q-17 0-28.5 11.5T200-240q0 17 11.5 28.5T240-200Z"

    /** Twelve sixteenths of an icon, with corners of four. */
    private const val SWATCH = "M360-120Q120-120 120-360v-240q0-240 240-240h240q240 0 240 240v240q0 240-240 240Z"
    private const val TURN_OVER =
        "M618-424q-6 53-45 88.5T480-300q-8 0-16-1t-16-3q-8-2-17 0t-15 8q-11 11-8 26.5t17 20.5q14 5 27.5 7t27.5 2q79 0 1" +
            "36-53.5T678-426l9 8q9 8 21 8t20-8q9-9 9.5-21.5T729-461l-51-51q-11-11-28-11t-28 11l-51 51q-9 9-9 21t9 21q9 9 21" +
            " 9t21-9l5-5Zm-336-30-9-8q-9-8-21-8t-20 8q-9 9-9.5 21.5T231-419l51 51q11 11 28 11t28-11l51-51q9-9 9-21t-9-21q-9" +
            "-9-21-9t-21 9l-5 5q6-53 45-88.5t93-35.5q8 0 16 1t16 3q8 2 17 0t15-8q11-11 8-26.5T535-631q-14-5-27.5-7t-27.5-2q" +
            "-79 0-136 53.5T282-454ZM160-120q-33 0-56.5-23.5T80-200v-480q0-33 23.5-56.5T160-760h126l50-54q11-12 26.5-19t32." +
            "5-7h170q17 0 32.5 7t26.5 19l50 54h126q33 0 56.5 23.5T880-680v480q0 33-23.5 56.5T800-120H160Zm0-80h640v-480H638" +
            "l-73-80H395l-73 80H160v480Zm320-240Z"
}
