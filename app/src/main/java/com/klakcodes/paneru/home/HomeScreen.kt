package com.klakcodes.paneru.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.klakcodes.paneru.R
import com.klakcodes.paneru.library.backup.Backup
import com.klakcodes.paneru.library.db.FolderEntity
import com.klakcodes.paneru.library.db.LibraryItem

/** What the home screen can ask for. Kept together so the screen's signature stays readable. */
class HomeActions(
    val onOpen: (LibraryItem) -> Unit,
    val onContinue: () -> Unit,
    val onLinkFolder: () -> Unit,
    val onAddFile: () -> Unit,
    val onUnlinkFolder: (FolderEntity) -> Unit,
    val onRemove: (LibraryItem) -> Unit,
    val onRescan: () -> Unit,
    val onDismissProblem: () -> Unit,
    val onDismissError: () -> Unit,
    val onBackUp: () -> Unit,
    val onRestore: () -> Unit,
    /** Links a folder again after a restore, starting the picker at where it was. */
    val onRelink: (Backup.Folder) -> Unit,
    val onDismissRelink: () -> Unit,
    val onDismissBackupNotice: () -> Unit,
)

/**
 * The start screen: the library as a grid of covers, most recently read first.
 *
 * @param opening a comic is being opened (the reader is copying or reading it).
 * @param error why the last comic couldn't be opened, if it couldn't.
 * @param continueTitle the comic kept from last time, offered separately only when it isn't in the library
 *   (e.g. one opened with "Open with" from a file manager).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    library: LibraryState,
    opening: Boolean,
    error: String?,
    continueTitle: String?,
    loadCover: suspend (String) -> ImageBitmap?,
    actions: HomeActions,
) {
    var showFolders by remember { mutableStateOf(false) }
    var showAddMenu by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<LibraryItem?>(null) }
    var showMenu by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Paneru") },
                actions = {
                    IconButton(onClick = actions.onRescan, enabled = library.scanning == null) {
                        Icon(painterResource(R.drawable.ic_refresh), contentDescription = "Look for new comics")
                    }
                    IconButton(onClick = { showFolders = true }) {
                        Icon(painterResource(R.drawable.ic_folder), contentDescription = "Linked folders")
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }, enabled = !library.backupBusy) {
                            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More options")
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Back up reading data") },
                                onClick = { showMenu = false; actions.onBackUp() },
                            )
                            DropdownMenuItem(
                                text = { Text("Restore from backup") },
                                onClick = { showMenu = false; confirmRestore = true },
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (library.items.isNotEmpty()) {
                Box {
                    ExtendedFloatingActionButton(
                        onClick = { showAddMenu = true },
                        icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                        text = { Text("Add") },
                    )
                    DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Link a folder") },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_folder), contentDescription = null) },
                            onClick = { showAddMenu = false; actions.onLinkFolder() },
                        )
                        DropdownMenuItem(
                            text = { Text("Add a single comic") },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                            onClick = { showAddMenu = false; actions.onAddFile() },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                !library.loaded -> Unit
                library.items.isEmpty() && library.scanning == null ->
                    EmptyLibrary(library.folders.isNotEmpty(), continueTitle, library.foldersToRelink, actions)
                else -> LibraryGrid(library, continueTitle, loadCover, actions, onLongPress = { removing = it })
            }

            if (opening || library.backupBusy) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)) {
                    Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
            }
        }
    }

    if (showFolders) {
        FoldersDialog(
            folders = library.folders,
            onUnlink = actions.onUnlinkFolder,
            onLink = { showFolders = false; actions.onLinkFolder() },
            onClose = { showFolders = false },
        )
    }

    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("Restore from backup?") },
            text = {
                Text(
                    "Your places, directions and edited panels from the backup are added to what's here. Where both have a " +
                        "place in the same comic, the one read more recently is kept. Nothing on this phone is deleted.",
                )
            },
            confirmButton = { TextButton(onClick = { confirmRestore = false; actions.onRestore() }) { Text("Choose a backup") } },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("Cancel") } },
        )
    }

    removing?.let { item ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove “${item.title}”?") },
            text = { Text("It leaves the library, but your place in it is kept. The file itself isn't deleted.") },
            confirmButton = { TextButton(onClick = { removing = null; actions.onRemove(item) }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }

    // Problems from opening a comic (error) or from the library (problem), and backup results, one at a time.
    val message = error ?: library.problem ?: library.backupNotice
    if (message != null && !opening) {
        val dismiss = when {
            error != null -> actions.onDismissError
            library.problem != null -> actions.onDismissProblem
            else -> actions.onDismissBackupNotice
        }
        AlertDialog(
            onDismissRequest = dismiss,
            text = { Text(message) },
            confirmButton = { TextButton(onClick = dismiss) { Text("OK") } },
        )
    }
}

@Composable
private fun EmptyLibrary(hasFolders: Boolean, continueTitle: String?, relink: List<Backup.Folder>, actions: HomeActions) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Read comics and manga one panel at a time.", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(
            if (hasFolders) {
                "No comics (CBZ, CBR, CB7, PDF or EPUB) were found in your linked folders yet."
            } else {
                "Link a folder of comics (CBZ, CBR, CB7, PDF or EPUB) and Paneru reads them from there. Nothing is copied or changed."
            },
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(32.dp))
        Column(Modifier.widthIn(max = 360.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (relink.isNotEmpty()) RelinkCard(relink, actions)
            if (continueTitle != null) ContinueButton(continueTitle, actions.onContinue)
            Button(onClick = actions.onLinkFolder, modifier = Modifier.fillMaxWidth()) { Text("Link a folder") }
            OutlinedButton(onClick = actions.onAddFile, modifier = Modifier.fillMaxWidth()) { Text("Add a single comic") }
        }
    }
}

@Composable
private fun ContinueButton(title: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Continue reading")
            Text(title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun LibraryGrid(
    library: LibraryState,
    continueTitle: String?,
    loadCover: suspend (String) -> ImageBitmap?,
    actions: HomeActions,
    onLongPress: (LibraryItem) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 108.dp),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        library.scanning?.let { progress ->
            item(span = { GridItemSpan(maxLineSpan) }, key = "scanning") {
                Column(Modifier.padding(vertical = 4.dp)) {
                    Text(
                        if (progress.total == 0) "Looking for comics…" else "Adding comics… ${progress.done} of ${progress.total}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    if (progress.total == 0) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(progress = { progress.done.toFloat() / progress.total }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        if (library.foldersToRelink.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "relink") {
                RelinkCard(library.foldersToRelink, actions)
            }
        }
        if (continueTitle != null) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "continue") {
                ContinueButton(continueTitle, actions.onContinue)
            }
        }
        items(library.items, key = { it.bookId }) { item ->
            ComicTile(item, library.coverVersion, loadCover, onClick = { actions.onOpen(item) }, onLongClick = { onLongPress(item) })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ComicTile(
    item: LibraryItem,
    coverVersion: Int,
    loadCover: suspend (String) -> ImageBitmap?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    // Loaded covers come from a memory cache, so looking again when coverVersion changes is cheap.
    val cover by produceState<ImageBitmap?>(null, item.bookId, coverVersion) { value = loadCover(item.bookId) }
    val opened = item.lastOpenedAt > 0
    val progressText = when {
        !opened -> "Not started"
        item.pageCount > 0 && item.page >= item.pageCount - 1 -> "Finished"
        item.pageCount > 0 -> "Page ${item.page + 1} of ${item.pageCount}"
        else -> "Started"
    }

    Column(
        Modifier
            .clip(MaterialTheme.shapes.small)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Remove from library")
            .semantics(mergeDescendants = true) { contentDescription = "${item.title}, $progressText" },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val image = cover
            if (image != null) {
                Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text(
                    item.title,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(8.dp),
                )
            }
            if (!opened) {
                Text(
                    "New",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.extraSmall)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        if (opened && item.pageCount > 0) {
            LinearProgressIndicator(
                progress = { (item.page + 1f) / item.pageCount },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(3.dp),
                drawStopIndicator = {},
            )
        }
        Text(
            item.title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun FoldersDialog(
    folders: List<FolderEntity>,
    onUnlink: (FolderEntity) -> Unit,
    onLink: () -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Linked folders") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (folders.isEmpty()) {
                    Text("No folders linked yet. Paneru reads the comics (CBZ, CBR, CB7, PDF and EPUB) in a linked folder, and in the folders inside it.")
                }
                for (folder in folders) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ic_folder), contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(
                            folder.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                        )
                        TextButton(onClick = { onUnlink(folder) }) { Text("Unlink") }
                    }
                }
                if (folders.isNotEmpty()) {
                    Text(
                        "Unlinking takes a folder's comics out of the library. Your place in them is kept, and no files are deleted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onLink) { Text("Link a folder") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

/** After a restore: the backup's linked folders, to link again (folder permissions don't survive a reinstall). */
@Composable
private fun RelinkCard(folders: List<Backup.Folder>, actions: HomeActions) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Link your folders again", style = MaterialTheme.typography.titleSmall)
            Text(
                "Your backup had these folders linked. Link each again to see its comics, with your places in them.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            for (folder in folders) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_folder), contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(
                        folder.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                    )
                    TextButton(onClick = { actions.onRelink(folder) }) { Text("Link") }
                }
            }
            TextButton(onClick = actions.onDismissRelink, modifier = Modifier.align(Alignment.End)) { Text("Not now") }
        }
    }
}
