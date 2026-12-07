package com.klakcodes.paneru.library

import android.annotation.SuppressLint
import android.content.Context
import com.klakcodes.paneru.library.backup.Backup
import com.klakcodes.paneru.library.backup.Json
import com.klakcodes.paneru.panels.ReadingDirection
import com.klakcodes.paneru.settings.AnimationSpeed
import com.klakcodes.paneru.settings.AppSettings
import com.klakcodes.paneru.settings.AutoBackupState
import com.klakcodes.paneru.settings.BackupFrequency
import com.klakcodes.paneru.settings.ColourChoice
import com.klakcodes.paneru.settings.NewComicDirection
import com.klakcodes.paneru.settings.TapZones
import com.klakcodes.paneru.settings.ThemeMode
import com.klakcodes.paneru.settings.enumOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet

/**
 * App-wide settings, in SharedPreferences: the comic kept for "Continue reading", whether a comic was open,
 * the view settings, the last direction chosen, the Settings screen ([settings]) and automatic backups
 * ([autoBackup]).
 *
 * Everything about a single comic (position, direction, edited panels) lives in Room; see [BookStore].
 */
class ReadingStore(context: Context) {

    private val prefs = context.getSharedPreferences("reading", Context.MODE_PRIVATE)

    /** [uri] is the library document it was read from, or null for the kept "Open with" copy. */
    data class LastBook(val id: String, val title: String, val uri: String? = null)

    /** The comic for "Continue reading". */
    var lastBook: LastBook?
        get() {
            val id = prefs.getString(KEY_LAST_ID, null) ?: return null
            return LastBook(id, prefs.getString(KEY_LAST_TITLE, null) ?: "", prefs.getString(KEY_LAST_URI, null))
        }
        set(value) {
            prefs.edit().putString(KEY_LAST_ID, value?.id).putString(KEY_LAST_TITLE, value?.title).putString(KEY_LAST_URI, value?.uri).apply()
        }

    /** True while a comic is open. If the app is closed in that state, it reopens straight into the comic. */
    var wasReading: Boolean
        get() = prefs.getBoolean(KEY_WAS_READING, false)
        set(value) = prefs.edit().putBoolean(KEY_WAS_READING, value).apply()

    /** True when the reader shows whole pages rather than panel by panel. */
    var wholePages: Boolean
        get() = prefs.getBoolean(KEY_WHOLE_PAGES, false)
        set(value) = prefs.edit().putBoolean(KEY_WHOLE_PAGES, value).apply()

    var showOutlines: Boolean
        get() = prefs.getBoolean(KEY_OUTLINES, false)
        set(value) = prefs.edit().putBoolean(KEY_OUTLINES, value).apply()

    /** The direction last chosen for any comic. New comics start with it, since people tend to read runs of manga. */
    var lastDirection: ReadingDirection
        get() = if (prefs.getBoolean(KEY_LAST_RTL, false)) ReadingDirection.RightToLeft else ReadingDirection.LeftToRight
        set(value) = prefs.edit().putBoolean(KEY_LAST_RTL, value == ReadingDirection.RightToLeft).apply()

    /**
     * Linked folders from a restored backup that haven't been linked again here yet, so the library can
     * ask for them. Kept as JSON.
     */
    var foldersToRelink: List<Backup.Folder>
        get() = try {
            (Json.parse(prefs.getString(KEY_RELINK, null) ?: "[]") as List<*>).map {
                val f = it as Map<*, *>
                Backup.Folder(f["uri"] as String, f["name"] as String)
            }
        } catch (e: Exception) {
            emptyList()
        }
        set(value) = prefs.edit().putString(KEY_RELINK, Json.write(value.map { mapOf("uri" to it.uri, "name" to it.name) })).apply()

    private val _settings = MutableStateFlow(readSettings())

    /** The Settings screen's settings. */
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    /** Changes the settings, saving them at once. */
    fun updateSettings(change: (AppSettings) -> AppSettings) {
        val s = _settings.updateAndGet(change)
        prefs.edit()
            .putString(KEY_THEME, s.theme.name)
            .putString(KEY_COLOURS, s.colours.name)
            .putBoolean(KEY_KEEP_SCREEN_ON, s.keepScreenOn)
            .putBoolean(KEY_VOLUME_KEYS, s.volumeKeys)
            .putString(KEY_ANIMATION_SPEED, s.animationSpeed.name)
            .putString(KEY_TAP_ZONES, s.tapZones.name)
            .putString(KEY_NEW_DIRECTION, s.newComicDirection.name)
            .putBoolean(KEY_AUTO_BACKUP, s.autoBackup)
            .putString(KEY_BACKUP_FREQUENCY, s.backupFrequency.name)
            .putInt(KEY_BACKUP_KEEP, s.backupKeep)
            .apply()
    }

    private fun readSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            theme = enumOrNull<ThemeMode>(prefs.getString(KEY_THEME, null)) ?: d.theme,
            colours = enumOrNull<ColourChoice>(prefs.getString(KEY_COLOURS, null)) ?: d.colours,
            keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, d.keepScreenOn),
            volumeKeys = prefs.getBoolean(KEY_VOLUME_KEYS, d.volumeKeys),
            animationSpeed = enumOrNull<AnimationSpeed>(prefs.getString(KEY_ANIMATION_SPEED, null)) ?: d.animationSpeed,
            tapZones = enumOrNull<TapZones>(prefs.getString(KEY_TAP_ZONES, null)) ?: d.tapZones,
            newComicDirection = enumOrNull<NewComicDirection>(prefs.getString(KEY_NEW_DIRECTION, null)) ?: d.newComicDirection,
            autoBackup = prefs.getBoolean(KEY_AUTO_BACKUP, d.autoBackup),
            backupFrequency = enumOrNull<BackupFrequency>(prefs.getString(KEY_BACKUP_FREQUENCY, null)) ?: d.backupFrequency,
            backupKeep = AppSettings.validKeep(prefs.getInt(KEY_BACKUP_KEEP, d.backupKeep).toLong()) ?: d.backupKeep,
        )
    }

    /** Automatic backups: the folder and how the last ones went. */
    private val _autoBackup = MutableStateFlow(readAutoBackup())
    val autoBackup: StateFlow<AutoBackupState> = _autoBackup.asStateFlow()

    /** Changes the automatic-backup state. Committed straight away, since the worker may be stopped at any time. */
    @SuppressLint("ApplySharedPref")
    fun updateAutoBackup(change: (AutoBackupState) -> AutoBackupState): AutoBackupState {
        val s = _autoBackup.updateAndGet(change)
        prefs.edit()
            .putString(KEY_AB_FOLDER, s.folderUri)
            .putString(KEY_AB_FOLDER_NAME, s.folderName)
            .putLong(KEY_AB_LAST_AT, s.lastBackupAt)
            .putString(KEY_AB_FINGERPRINT, s.lastFingerprint)
            .putLong(KEY_AB_CHECKED_AT, s.lastCheckedAt)
            .putLong(KEY_AB_FAILURE_AT, s.lastFailureAt)
            .putString(KEY_AB_FAILURE, s.lastFailure)
            .putInt(KEY_AB_FAILURES, s.failures)
            .putBoolean(KEY_AB_NOTIFIED, s.failureNotified)
            .commit()
        return s
    }

    private fun readAutoBackup() = AutoBackupState(
        folderUri = prefs.getString(KEY_AB_FOLDER, null),
        folderName = prefs.getString(KEY_AB_FOLDER_NAME, null),
        lastBackupAt = prefs.getLong(KEY_AB_LAST_AT, 0),
        lastFingerprint = prefs.getString(KEY_AB_FINGERPRINT, null),
        lastCheckedAt = prefs.getLong(KEY_AB_CHECKED_AT, 0),
        lastFailureAt = prefs.getLong(KEY_AB_FAILURE_AT, 0),
        lastFailure = prefs.getString(KEY_AB_FAILURE, null),
        failures = prefs.getInt(KEY_AB_FAILURES, 0),
        failureNotified = prefs.getBoolean(KEY_AB_NOTIFIED, false),
    )

    /** Whether the comic [bookId] has had the "turn your phone" hint for spreads (it's shown once per comic). */
    fun isSpreadHinted(bookId: String): Boolean = bookId in spreadHinted()

    fun markSpreadHinted(bookId: String) {
        // The most recent comics only: it's a hint, not reading data, so it isn't backed up either.
        val ids = (spreadHinted() - bookId + bookId).takeLast(MAX_SPREAD_HINTED)
        prefs.edit().putString(KEY_SPREAD_HINTED, ids.joinToString(",")).apply()
    }

    private fun spreadHinted(): List<String> = prefs.getString(KEY_SPREAD_HINTED, null)?.split(",")?.filter { it.isNotBlank() }.orEmpty()

    /** The Developer section in Settings → About is shown (unlocked by tapping the version 7 times). */
    var developerMode: Boolean
        get() = prefs.getBoolean(KEY_DEVELOPER, false)
        set(value) = prefs.edit().putBoolean(KEY_DEVELOPER, value).apply()

    /** True once the per-comic data stored here before Room has been moved into Room. */
    var importedToRoom: Boolean
        get() = prefs.getBoolean(KEY_IMPORTED_TO_ROOM, false)
        set(value) = prefs.edit().putBoolean(KEY_IMPORTED_TO_ROOM, value).apply()

    /** The per-comic keys kept here before Room (`rtl_<id>`, `page_<id>`, `panel_<id>`). */
    fun legacyBookPrefs(): Map<String, Any?> = prefs.all.filterKeys(LegacyImport::isLegacyKey)

    fun removeLegacyBookPrefs() {
        val editor = prefs.edit()
        legacyBookPrefs().keys.forEach(editor::remove)
        editor.apply()
    }

    private companion object {
        const val KEY_LAST_ID = "last_id"
        const val KEY_LAST_TITLE = "last_title"
        const val KEY_LAST_URI = "last_uri"
        const val KEY_WAS_READING = "was_reading"
        const val KEY_WHOLE_PAGES = "whole_pages"
        const val KEY_OUTLINES = "outlines"
        const val KEY_LAST_RTL = "last_rtl"
        const val KEY_IMPORTED_TO_ROOM = "imported_to_room"
        const val KEY_RELINK = "folders_to_relink"
        const val KEY_DEVELOPER = "developer_mode"
        const val KEY_SPREAD_HINTED = "spread_hinted"
        const val MAX_SPREAD_HINTED = 500
        const val KEY_THEME = "theme"
        const val KEY_COLOURS = "colours"
        const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        const val KEY_VOLUME_KEYS = "volume_keys"
        const val KEY_ANIMATION_SPEED = "animation_speed"
        const val KEY_TAP_ZONES = "tap_zones"
        const val KEY_NEW_DIRECTION = "new_comic_direction"
        const val KEY_AUTO_BACKUP = "auto_backup"
        const val KEY_BACKUP_FREQUENCY = "backup_frequency"
        const val KEY_BACKUP_KEEP = "backup_keep"
        const val KEY_AB_FOLDER = "auto_backup_folder"
        const val KEY_AB_FOLDER_NAME = "auto_backup_folder_name"
        const val KEY_AB_LAST_AT = "auto_backup_last_at"
        const val KEY_AB_FINGERPRINT = "auto_backup_fingerprint"
        const val KEY_AB_CHECKED_AT = "auto_backup_checked_at"
        const val KEY_AB_FAILURE_AT = "auto_backup_failure_at"
        const val KEY_AB_FAILURE = "auto_backup_failure"
        const val KEY_AB_FAILURES = "auto_backup_failures"
        const val KEY_AB_NOTIFIED = "auto_backup_notified"
    }
}
