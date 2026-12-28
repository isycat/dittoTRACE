package dittotrace.app

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.DittoIcons

/** Material Symbols that dittoTRACE needs beside those of the shared parts. */
internal object TraceIcons {
    /** `flip_camera_ios` */
    val TurnOver: ImageVector by lazy { DittoIcons.symbol(TURN_OVER) }

    /** The colour of a layer. */
    val Swatch: ImageVector by lazy { DittoIcons.symbol(SWATCH) }

    /** `near_me` */
    val Select: ImageVector by lazy { DittoIcons.symbol(SELECT) }

    /** `route` */
    val Route: ImageVector by lazy { DittoIcons.symbol(ROUTE) }

    private const val SELECT =
        "M413-413 137-520q-10-4-14.5-12t-4.5-17q0-9 4.5-16t14.5-11l641-241q9-4 17.5-1.5T810-810q6 6 8.5 " +
            "14.5T817-778L576-137q-4 10-11 14.5t-16 4.5q-9 0-17-4.5T520-137L413-413Zm132 179 192-503-502 192 224 86 86 " +
            "225Zm-86-225Z"
    private const val ROUTE =
        "M766-120q-41 0-71.5-24.5T656-204H443q-66 0-109.5-43.5T290-357q0-66 43.5-109.5T443-510h77q41 0 " +
            "67-26t26-67q0-41-26-67t-67-26H304q-9 35-39 59.5T194-612q-48 0-81-33t-33-81q0-48 33-81t81-33q41 0 71 24.5t39 " +
            "59.5h216q66 0 109.5 43.5T673-603q0 66-43.5 109.5T520-450h-77q-41 0-67 26t-26 67q0 41 26 67t67 26h213q9-35 " +
            "39-59.5t71-24.5q48 0 81 33t33 81q0 48-33 81t-81 33ZM232.5-687.5Q248-703 248-726t-15.5-38.5Q217-780 " +
            "194-780t-38.5 15.5Q140-749 140-726t15.5 38.5Q171-672 194-672t38.5-15.5Z"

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
