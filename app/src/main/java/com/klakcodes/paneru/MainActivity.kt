package com.klakcodes.paneru

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.klakcodes.paneru.home.HomeScreen
import com.klakcodes.paneru.reader.ReaderScreen
import com.klakcodes.paneru.reader.ReaderViewModel
import com.klakcodes.paneru.ui.theme.PaneruTheme

class MainActivity : ComponentActivity() {

    private val reader: ReaderViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openFromIntent(intent)

        setContent {
            PaneruTheme {
                val state by reader.state.collectAsStateWithLifecycle()
                // CBZ files rarely have a MIME type Android recognises, so the picker shows everything.
                val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) reader.open(uri)
                }
                if (state.isOpen) {
                    ReaderScreen(state, reader)
                } else {
                    HomeScreen(
                        loading = state.loading,
                        error = state.error,
                        continueTitle = state.continueTitle,
                        onContinue = reader::resumeLast,
                        onOpen = { picker.launch(arrayOf("*/*")) },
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
