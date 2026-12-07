package com.klakcodes.paneru

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.klakcodes.paneru.home.HomeActions
import com.klakcodes.paneru.home.HomeScreen
import com.klakcodes.paneru.home.LibraryViewModel
import com.klakcodes.paneru.library.Backups
import com.klakcodes.paneru.reader.ReaderScreen
import com.klakcodes.paneru.reader.ReaderViewModel
import com.klakcodes.paneru.reader.drawIntoShortEdgeCutouts
import com.klakcodes.paneru.settings.SettingsScreen
import com.klakcodes.paneru.settings.SettingsViewModel
import com.klakcodes.paneru.ui.theme.PaneruTheme
import com.klakcodes.paneru.ui.theme.isDark
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val reader: ReaderViewModel by viewModels()
    private val library: LibraryViewModel by viewModels()
    private val settingsModel: SettingsViewModel by viewModels()

    /** The Settings screen is open (over the library). */
    private var showSettings by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.drawIntoShortEdgeCutouts()
        showSettings = savedInstanceState?.getBoolean(KEY_SETTINGS) ?: false
        if (savedInstanceState == null) openFromIntent(intent)
        // Repairs the automatic-backup job if it was lost; leaves a scheduled one alone.
        application.container.autoBackups.ensureScheduled()

        setContent {
            val appSettings by application.container.readingStore.settings.collectAsStateWithLifecycle()
            val dark = appSettings.theme.isDark()
            // Status and navigation bar icons follow the app's theme, not only the system's. Registered before
            // the reader's full-screen handling, which keeps what this sets to put back afterwards.
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
                )
                onDispose { }
            }

            PaneruTheme(dark = dark, colours = appSettings.colours) {
                val state by reader.state.collectAsStateWithLifecycle()
                val libraryState by library.state.collectAsStateWithLifecycle()
                val scope = rememberCoroutineScope()

                // A folder to link: Paneru keeps read access to it, and to everything inside it.
                val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
                    if (uri != null) library.addFolder(uri)
                }
                // CBZ files rarely have a MIME type Android recognises, so the picker shows everything.
                val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
                    if (uri != null) library.addFile(uri)
                }

                // Backups: a JSON file the reader saves where they like, and picks again to restore.
                val backupSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
                    if (uri != null) library.backUp(uri)
                }
                // Starts in the automatic backups' folder, if there is one.
                val backupPicker = rememberLauncherForActivityResult(OpenBackupFile()) { uri: Uri? ->
                    if (uri != null) library.restore(uri)
                }

                if (state.isOpen) {
                    ReaderScreen(
                        state,
                        reader,
                        appSettings,
                        // Finds the comic's folder first, so the library opens straight at it.
                        onBackToLibrary = {
                            val uri = state.libraryUri
                            scope.launch {
                                library.showFolderOf(uri)
                                reader.close()
                            }
                        },
                    )
                } else if (showSettings) {
                    val settingsState by settingsModel.state.collectAsStateWithLifecycle()
                    SettingsScreen(settingsState, settingsModel, onBack = { showSettings = false })
                } else {
                    val actions = remember {
                        HomeActions(
                            onOpen = { reader.openFromLibrary(Uri.parse(it.uri)) },
                            onOpenFolder = library::openFolder,
                            onUp = library::goUp,
                            onSort = library::setSort,
                            onContinue = reader::resumeLast,
                            onLinkFolder = { folderPicker.launch(null) },
                            onAddFile = { filePicker.launch(arrayOf("*/*")) },
                            onUnlinkFolder = { library.removeFolder(it.uri) },
                            onRemove = library::remove,
                            onRemoveFolder = { library.removeAll(it.bookIds) },
                            onRescan = library::rescan,
                            onDismissProblem = library::clearProblem,
                            onDismissError = reader::clearError,
                            onBackUp = { backupSaver.launch(Backups.fileName()) },
                            onRestore = {
                                val folder = application.container.readingStore.autoBackup.value.folderUri
                                backupPicker.launch(folder?.let(Backups::startAt))
                            },
                            onRelink = { folderPicker.launch(Backups.startAt(it.uri)) },
                            onDismissRelink = library::dismissRelink,
                            onDismissBackupNotice = library::clearBackupNotice,
                            onSettings = { showSettings = true },
                            savedScroll = library::savedScroll,
                            saveScroll = library::saveScroll,
                        )
                    }
                    val lastId = reader.lastBookId()
                    HomeScreen(
                        library = libraryState,
                        opening = state.loading,
                        error = state.error,
                        // Offered on its own only for a comic that isn't in the library.
                        continueTitle = state.continueTitle?.takeIf { lastId !in libraryState.bookIds },
                        loadCover = library::cover,
                        actions = actions,
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SETTINGS, showSettings)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFromIntent(intent)
    }

    /**
     * Turning pages with the volume buttons, when that's on: down goes forward and up goes back, in either
     * reading direction. Only while a comic is open; everywhere else the buttons change the volume as usual.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!turnsPages(keyCode)) return super.onKeyDown(keyCode, event)
        // One press, one step: holding the button doesn't race through the comic.
        if (event.repeatCount == 0) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) reader.next() else reader.previous()
        }
        return true // so the volume doesn't change too
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (turnsPages(keyCode)) true else super.onKeyUp(keyCode, event)

    private fun turnsPages(keyCode: Int) =
        (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) &&
            reader.state.value.isOpen &&
            application.container.readingStore.settings.value.volumeKeys

    /** Handles "Open with Paneru" from a file manager, and the backup notification's way into Settings. */
    private fun openFromIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data?.let(reader::open)
            ACTION_SHOW_SETTINGS -> showSettings = true
        }
    }

    companion object {
        /** Opens Settings (from the notification about failing automatic backups). */
        const val ACTION_SHOW_SETTINGS = "com.klakcodes.paneru.SHOW_SETTINGS"
        private const val KEY_SETTINGS = "settings_open"

        // What enableEdgeToEdge uses by default behind navigation buttons before Android 15.
        private val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        private val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}

/**
 * Picks a backup file to restore, starting in the given folder (a document Uri) if the picker supports it.
 * Every type is shown, since some storage apps don't know .json files as JSON.
 */
private class OpenBackupFile : ActivityResultContract<Uri?, Uri?>() {
    override fun createIntent(context: Context, input: Uri?): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .apply { if (input != null) putExtra(DocumentsContract.EXTRA_INITIAL_URI, input) }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = if (resultCode == Activity.RESULT_OK) intent?.data else null
}
