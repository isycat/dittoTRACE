package dittotrace.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dittotrace.export.ExportPresets
import dittotrace.export.ExportSettings
import dittotrace.files.Presets
import toolkit.files.Preferences

/** How the person who works here exports: the settings, and the preset they are of. Kept in [store], or nowhere where that is null. */
internal class ExportChoices(private val store: Preferences? = null) {
    var presets: Presets<ExportSettings> by mutableStateOf(
        store?.read(PRESETS)?.takeIf { it.isNotEmpty() }?.let(ExportPresets::read) ?: ExportPresets.none(),
    )
        private set

    /** The name of the preset that was chosen last. */
    var preset: String by mutableStateOf(store?.read(CHOSEN)?.takeIf { presets[it] != null } ?: ExportPresets.DITTOTRACE.name)
        private set

    var settings: ExportSettings by mutableStateOf(settingsOf(preset))

    val isShipped: Boolean get() = presets.isShipped(preset)
    val isChanged: Boolean get() = settings.isChangedFrom(settingsOf(preset))

    fun choose(name: String) {
        preset = name
        settings = settingsOf(name)
        store?.write(CHOSEN, name)
    }

    /** Keeps the settings as they are now as a preset of one's own. */
    fun copy() {
        val name = presets.nameForCopy(preset)
        keep(presets.withNew(name, settings), name)
    }

    fun rename(to: String) = keep(presets.withRenamed(preset, to), to.trim())

    /** Removes the chosen preset. The settings go back to those that suit any maker. */
    fun remove() {
        keep(presets.without(preset), ExportPresets.DITTOTRACE.name)
        choose(preset)
    }

    private fun keep(changed: Presets<ExportSettings>, chosen: String) {
        presets = changed
        preset = chosen
        store?.write(PRESETS, changed.write())
        store?.write(CHOSEN, chosen)
    }

    private fun settingsOf(name: String) = (presets[name] ?: ExportPresets.DITTOTRACE).settings

    companion object {
        private const val PRESETS = "dittotrace-export-presets"
        private const val CHOSEN = "dittotrace-export-preset"

        val OF_COMPUTER: ExportChoices by lazy { ExportChoices(Preferences.shared()) }
    }
}
