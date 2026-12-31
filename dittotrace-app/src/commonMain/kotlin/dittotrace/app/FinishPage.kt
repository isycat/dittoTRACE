package dittotrace.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.EmptyState
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.Setting
import com.isycat.compose.ditto.SettingsPage
import com.isycat.compose.ditto.SettingsSection
import dittotrace.board.Board
import dittotrace.board.BoardSetup
import dittotrace.board.StackLayer
import dittotrace.board.Stackup
import dittotrace.board.ViaFinish
import dittotrace.board.rules.RuleSettings
import dittotrace.files.Json
import kotlin.math.roundToInt

/** What the board is finished with outside: its copper and edges, its vias, and its mask and paste. */
@Composable
internal fun finishPage(design: DesignDocument): SettingsPage {
    val page = SetupPage.FINISH
    val edits = remember(design.project, design.board) { RulesEdits(design) }
    val board = remember(edits) { edits.board }
        ?: return SettingsPage(page.name, page.title, page.icon(), listOf(SettingsSection(page.title) { EmptyState(NO_BOARD) }))
    return SettingsPage(
        page.name,
        page.title,
        page.icon(),
        listOf(copperAndEdges(edits, board), vias(edits, board), maskAndPaste(edits, board)),
        onReset = {
            val settings = if (edits.maskToCopper ==
                USUAL_MASK_TO_COPPER
            ) {
                edits.settings
            } else {
                edits.settings.withMaskToCopper(USUAL_MASK_TO_COPPER)
            }
            edits.change("Restore the finish", board.copy(setup = board.setup.withUsualFinish()), settings)
        },
    )
}

/** This setup with all that the page of the finish has as it is before anyone sets it. */
internal fun BoardSetup.withUsualFinish(): BoardSetup {
    val usual = BoardSetup()
    val plain = Stackup(emptyList())
    return copy(
        stackup = stackup?.copy(finish = plain.finish, edgeConnector = plain.edgeConnector, hasEdgePlating = plain.hasEdgePlating),
        vias = usual.vias,
        maskExpansion = usual.maskExpansion,
        minMaskWidth = usual.minMaskWidth,
        allowsMaskBridges = usual.allowsMaskBridges,
        pasteMargin = usual.pasteMargin,
        pasteMarginRatio = usual.pasteMarginRatio,
    )
}

private fun copperAndEdges(edits: RulesEdits, board: Board): SettingsSection {
    val stack = board.stackup
    val usual = Stackup(emptyList())
    fun set(changed: Stackup) = edits.change("Change the finish", board.setup.copy(stackup = changed)).let { }
    // KiCad offers another name as "User defined", and what its files say stays until another is chosen.
    val finishes = if (stack.finish in FINISHES) FINISHES else FINISHES + stack.finish
    return SettingsSection(
        "Copper and edges",
        listOf(
            optionSetting("Copper finish", finishes.map { Option(it, it) }, stack.finish, usual.finish) { set(stack.copy(finish = it)) },
            switchSetting("Plated edges", stack.hasEdgePlating) { set(stack.copy(hasEdgePlating = it)) },
            choiceSetting("Edge connector", CONNECTORS, stack.edgeConnector, usual.edgeConnector) { set(stack.copy(edgeConnector = it)) },
        ),
    )
}

private fun vias(edits: RulesEdits, board: Board): SettingsSection {
    val finish = board.setup.vias
    fun set(changed: ViaFinish) = edits.change("Change vias", board.setup.copy(vias = changed)).let { }
    val covered = finish.hasFrontMask to finish.hasBackMask
    return SettingsSection(
        "Vias",
        listOf(
            choiceSetting("Covered by mask", COVERED, covered, true to true) { (front, back) ->
                set(finish.copy(hasFrontMask = front, hasBackMask = back))
            },
            switchSetting("Filled", finish.isFilled) { set(finish.copy(isFilled = it)) },
        ),
    )
}

private fun maskAndPaste(edits: RulesEdits, board: Board): SettingsSection {
    val setup = board.setup
    val usual = BoardSetup()
    fun set(changed: BoardSetup) = edits.change("Change mask and paste", changed).let { }
    val isOtherPaste = setup.pasteMargin != usual.pasteMargin || setup.pasteMarginRatio != usual.pasteMarginRatio
    return SettingsSection(
        "Mask and paste",
        listOf(
            lengthSetting("Mask margin", setup.maskExpansion, usual.maskExpansion, ANY_LENGTH) { set(setup.copy(maskExpansion = it)) },
            lengthSetting("Thinnest mask", setup.minMaskWidth, usual.minMaskWidth, FROM_ZERO) { set(setup.copy(minMaskWidth = it)) },
            lengthSetting("Mask to copper", edits.maskToCopper, USUAL_MASK_TO_COPPER, FROM_ZERO) {
                edits.change("Change mask and paste", edits.settings.withMaskToCopper(it))
            },
            switchSetting("Mask may join pads of a part", setup.allowsMaskBridges) { set(setup.copy(allowsMaskBridges = it)) },
            Setting(
                "Paste margin",
                default = "0 mm / 0 %".takeIf { isOtherPaste },
                onDefault = { set(setup.copy(pasteMargin = usual.pasteMargin, pasteMarginRatio = usual.pasteMarginRatio)) },
            ) {
                SettingFields {
                    RuleLength("Paste margin", setup.pasteMargin, null, ANY_LENGTH) { set(setup.copy(pasteMargin = it)) }
                    NumberField(
                        (setup.pasteMarginRatio * PERCENT * FINE).roundToInt() / FINE,
                        { set(setup.copy(pasteMarginRatio = it / PERCENT)) },
                        "Paste margin, part of the pad",
                        Modifier.weight(1f),
                        unit = Measure.Percent,
                    )
                }
            },
        ),
    )
}

private const val MASK_TO_COPPER = "${RulesEdits.DESIGN}.rules.solder_mask_to_copper_clearance"
private val USUAL_MASK_TO_COPPER = RuleSettings().maskToCopper

private val RulesEdits.maskToCopper: Int get() = length(MASK_TO_COPPER) ?: USUAL_MASK_TO_COPPER

private fun Json.Object.withMaskToCopper(length: Int) = with(MASK_TO_COPPER, RulesEdits.millimetres(length))

private const val PERCENT = 100

/** Shares of a percent are told to so many parts. */
private const val FINE = 1000.0

private val CONNECTORS = listOf(
    Choice(Stackup.EdgeConnector.NONE, "None"),
    Choice(Stackup.EdgeConnector.PLAIN, "Yes"),
    Choice(Stackup.EdgeConnector.BEVELLED, "Yes, bevelled"),
)

/** Whether the mask covers vias on the front, and on the back. */
private val COVERED = listOf(
    Choice(true to true, "Both sides"),
    Choice(true to false, "Front"),
    Choice(false to true, "Back"),
    Choice(false to false, "No"),
)

/** The names of job files, as KiCad offers them. */
private val FINISHES = listOf(
    StackLayer.NOT_SPECIFIED, "ENIG", "ENEPIG", "HAL SnPb", "HAL lead-free", "Hard gold", "Immersion tin", "Immersion nickel",
    "Immersion silver", "Immersion gold", "HT_OSP", "OSP", "None", "User defined",
)
