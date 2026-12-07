package com.klakcodes.paneru.settings

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.klakcodes.paneru.container
import com.klakcodes.paneru.detection.DetectionExport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class SettingsState(
    val settings: AppSettings = AppSettings(),
    val backup: AutoBackupState = AutoBackupState(),
    /** A backup is being written now. */
    val backingUp: Boolean = false,
    /** What "Back up now", choosing a folder or an export did, shown once. */
    val notice: String? = null,
    /** The Developer section is unlocked. */
    val developer: Boolean = false,
    /** Set while detection test pages are being exported. */
    val exportProgress: DetectionExport.Progress? = null,
)

/** The Settings screen: the settings in ReadingStore, and automatic backups (AutoBackups). */
class SettingsViewModel(app: Application) : AndroidViewModel(app) {

    private val store = app.container.readingStore
    private val autoBackups = app.container.autoBackups
    private val export = app.container.detectionExport
    private val developer = MutableStateFlow(store.developerMode)
    private val developerNotice = MutableStateFlow<String?>(null)
    private var versionTaps = 0

    private val notices = combine(autoBackups.notice, export.notice, developerNotice) { a, b, c -> a ?: b ?: c }

    val state: StateFlow<SettingsState> =
        combine(store.settings, autoBackups.state, autoBackups.running, notices) { settings, backup, running, notice ->
            SettingsState(settings, backup, running, notice)
        }.combine(combine(developer, export.progress, ::Pair)) { s, (dev, progress) ->
            s.copy(developer = dev, exportProgress = progress)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsState(store.settings.value, store.autoBackup.value, developer = store.developerMode))

    /** Tapping the version 7 times shows the Developer section. */
    fun tapVersion() {
        if (developer.value) return
        if (++versionTaps >= 7) setDeveloper(true)
    }

    fun setDeveloper(on: Boolean) {
        versionTaps = 0
        store.developerMode = on
        developer.value = on
        developerNotice.value = if (on) "Developer options are on. They're at the bottom of Settings." else null
    }

    /** Exports detection test pages into a new folder inside [tree]. */
    fun exportTestPages(tree: Uri) = export.export(tree)

    fun update(change: (AppSettings) -> AppSettings) = store.updateSettings(change)

    /** A folder from the picker: backups go there from now on. [thenTurnOn] for picking one while turning backups on. */
    fun setBackupFolder(tree: Uri, thenTurnOn: Boolean) {
        autoBackups.setFolder(tree)
        if (thenTurnOn) update { it.copy(autoBackup = true) }
    }

    fun backUpNow() = autoBackups.backUpNow()

    fun clearNotice() {
        autoBackups.clearNotice()
        export.clearNotice()
        developerNotice.value = null
    }
}
