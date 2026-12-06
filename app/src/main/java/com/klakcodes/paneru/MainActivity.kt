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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.klakcodes.paneru.home.HomeActions
import com.klakcodes.paneru.home.HomeScreen
import com.klakcodes.paneru.home.LibraryViewModel
import com.klakcodes.paneru.reader.ReaderScreen
import com.klakcodes.paneru.reader.ReaderViewModel
import com.klakcodes.paneru.reader.drawIntoShortEdgeCutouts
import com.klakcodes.paneru.ui.theme.PaneruTheme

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

                // A folder to link: Paneru keeps read access to it, and to everything inside it.
                val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
                    if (uri != null) library.addFolder(uri)
                }
                // CBZ files rarely have a MIME type Android recognises, so the picker shows everything.
                val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
                    if (uri != null) library.addFile(uri)
                }

                if (state.isOpen) {
                    ReaderScreen(state, reader)
                } else {
                    val actions = remember {
                        HomeActions(
                            onOpen = { reader.openFromLibrary(it.bookId, Uri.parse(it.uri)) },
                            onContinue = reader::resumeLast,
                            onLinkFolder = { folderPicker.launch(null) },
                            onAddFile = { filePicker.launch(arrayOf("*/*")) },
                            onUnlinkFolder = { library.removeFolder(it.uri) },
                            onRemove = { library.remove(it.bookId) },
                            onRescan = library::rescan,
                            onDismissProblem = library::clearProblem,
                            onDismissError = reader::clearError,
                        )
                    }
                    val lastId = reader.lastBookId()
                    HomeScreen(
                        library = libraryState,
                        opening = state.loading,
                        error = state.error,
                        // Offered on its own only for a comic that isn't in the library.
                        continueTitle = state.continueTitle?.takeIf { libraryState.items.none { item -> item.bookId == lastId } },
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
