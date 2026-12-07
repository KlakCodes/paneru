package com.klakcodes.paneru.settings

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.klakcodes.paneru.container
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class SettingsState(
    val settings: AppSettings = AppSettings(),
    val backup: AutoBackupState = AutoBackupState(),
    /** A backup is being written now. */
    val backingUp: Boolean = false,
    /** What "Back up now" or choosing a folder did, shown once. */
    val notice: String? = null,
)

/** The Settings screen: the settings in ReadingStore, and automatic backups (AutoBackups). */
class SettingsViewModel(app: Application) : AndroidViewModel(app) {

    private val store = app.container.readingStore
    private val autoBackups = app.container.autoBackups

    val state: StateFlow<SettingsState> =
        combine(store.settings, autoBackups.state, autoBackups.running, autoBackups.notice) { settings, backup, running, notice ->
            SettingsState(settings, backup, running, notice)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsState(store.settings.value, store.autoBackup.value))

    fun update(change: (AppSettings) -> AppSettings) = store.updateSettings(change)

    /** A folder from the picker: backups go there from now on. [thenTurnOn] for picking one while turning backups on. */
    fun setBackupFolder(tree: Uri, thenTurnOn: Boolean) {
        autoBackups.setFolder(tree)
        if (thenTurnOn) update { it.copy(autoBackup = true) }
    }

    fun backUpNow() = autoBackups.backUpNow()

    fun clearNotice() = autoBackups.clearNotice()
}
