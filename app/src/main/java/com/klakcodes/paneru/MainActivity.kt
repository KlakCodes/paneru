package com.klakcodes.paneru

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.klakcodes.paneru.home.HomeActions
import com.klakcodes.paneru.home.HomeScreen
import com.klakcodes.paneru.library.Backups
import com.klakcodes.paneru.home.LibraryViewModel
import com.klakcodes.paneru.reader.ReaderScreen
import com.klakcodes.paneru.reader.ReaderViewModel
import com.klakcodes.paneru.reader.drawIntoShortEdgeCutouts
import com.klakcodes.paneru.ui.theme.PaneruTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val reader: ReaderViewModel by viewModels()
    private val library: LibraryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.drawIntoShortEdgeCutouts()
        if (savedInstanceState == null) openFromIntent(intent)

        setContent {
            PaneruTheme {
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
                // Some providers don't know .json files as JSON, so the picker shows everything.
                val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
                    if (uri != null) library.restore(uri)
                }

                if (state.isOpen) {
                    ReaderScreen(
                        state,
                        reader,
                        // Finds the comic's folder first, so the library opens straight at it.
                        onBackToLibrary = {
                            val uri = state.libraryUri
                            scope.launch {
                                library.showFolderOf(uri)
                                reader.close()
                            }
                        },
                    )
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
                            onRestore = { backupPicker.launch(arrayOf("*/*")) },
                            onRelink = { folderPicker.launch(Backups.startAt(it.uri)) },
                            onDismissRelink = library::dismissRelink,
                            onDismissBackupNotice = library::clearBackupNotice,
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFromIntent(intent)
    }

    /** Handles "Open with Paneru" from a file manager. */
    private fun openFromIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) intent.data?.let(reader::open)
    }
}
