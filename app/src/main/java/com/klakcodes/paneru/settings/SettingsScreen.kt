package com.klakcodes.paneru.settings

import android.Manifest
import android.animation.ValueAnimator
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.klakcodes.paneru.R
import com.klakcodes.paneru.ui.theme.wallpaperColoursAvailable

/** Settings: appearance, reading, automatic backups and about. Opened from the library's ⋮ menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsState,
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val s = state.settings
    val update = viewModel::update
    val context = LocalContext.current

    // Turning automatic backups on with no folder chosen asks for one first.
    var turnOnAfterPicking by rememberSaveable { mutableStateOf(false) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) viewModel.setBackupFolder(uri, thenTurnOn = turnOnAfterPicking)
        turnOnAfterPicking = false
    }
    // For the one notification after repeated failures (Android 13+ asks). Saying no is fine.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    fun pickFolder(thenTurnOn: Boolean) {
        turnOnAfterPicking = thenTurnOn
        folderPicker.launch(state.backup.folderUri?.let(Uri::parse))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back to the library")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
        ) {
            Section("Appearance")
            Choice("Theme") {
                Segments(ThemeMode.entries, s.theme, { it.name }) { v -> update { it.copy(theme = v) } }
            }
            Choice(
                "Colours",
                note = if (wallpaperColoursAvailable) null else "Wallpaper colours need Android 12 or newer.",
            ) {
                Segments(
                    ColourChoice.entries,
                    if (wallpaperColoursAvailable) s.colours else ColourChoice.Paneru,
                    { it.name },
                    enabled = wallpaperColoursAvailable,
                ) { v -> update { it.copy(colours = v) } }
            }
            Text(
                "The reader itself stays dark, since comics read best on black.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )

            Section("Reading")
            SwitchRow("Keep the screen on while reading", null, s.keepScreenOn) { v -> update { it.copy(keepScreenOn = v) } }
            SwitchRow(
                "Turn pages with the volume buttons",
                "Volume down goes forward, volume up goes back. Only while a comic is open.",
                s.volumeKeys,
            ) { v -> update { it.copy(volumeKeys = v) } }
            Choice(
                "Animation speed",
                note = if (ValueAnimator.areAnimatorsEnabled()) {
                    "How fast the view glides between panels and pages slide."
                } else {
                    "Animations are turned off in Android's settings, so panels and pages change at once."
                },
            ) {
                Segments(AnimationSpeed.entries, s.animationSpeed, { it.name }) { v -> update { it.copy(animationSpeed = v) } }
            }
            Radios(
                "Tap zones",
                listOf(
                    TapZones.FollowDirection to ("Follow reading direction" to "In manga, the left side goes forward."),
                    TapZones.LeftGoesBack to ("Left side always goes back" to "The right side goes forward, in manga too."),
                ),
                s.tapZones,
            ) { v -> update { it.copy(tapZones = v) } }
            Radios(
                "Reading direction for new comics",
                listOf(
                    NewComicDirection.SameAsLast to ("Same as the last comic" to "Whichever way you read last."),
                    NewComicDirection.Western to ("Western (left to right)" to null),
                    NewComicDirection.Manga to ("Manga (right to left)" to null),
                ),
                s.newComicDirection,
            ) { v -> update { it.copy(newComicDirection = v) } }

            Section("Backups")
            Backups(state, viewModel, onPickFolder = ::pickFolder, onTurnOn = ::askForNotifications)

            Section("About")
            About(onVersionTap = viewModel::tapVersion)
            if (state.developer) {
                Section("Developer")
                Developer(state, viewModel)
            }
        }
    }

    state.notice?.let { notice ->
        AlertDialog(
            onDismissRequest = viewModel::clearNotice,
            text = { Text(notice) },
            confirmButton = { TextButton(onClick = viewModel::clearNotice) { Text("OK") } },
        )
    }
}

@Composable
private fun Backups(state: SettingsState, viewModel: SettingsViewModel, onPickFolder: (thenTurnOn: Boolean) -> Unit, onTurnOn: () -> Unit) {
    val s = state.settings
    val backup = state.backup
    SwitchRow(
        "Automatic backups",
        "Saves your places, panel fixes and settings to a folder you choose, when something has changed.",
        s.autoBackup,
    ) { on ->
        if (on) onTurnOn()
        if (on && backup.folderUri == null) onPickFolder(true) else viewModel.update { it.copy(autoBackup = on) }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Choose the backup folder") { onPickFolder(false) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Backup folder", style = MaterialTheme.typography.bodyLarge)
            Text(
                backup.folderName ?: "Not chosen yet",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(painterResource(R.drawable.ic_folder), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Choice("How often") {
        Segments(BackupFrequency.entries, s.backupFrequency, { it.name }) { v -> viewModel.update { it.copy(backupFrequency = v) } }
    }
    Choice("Keep the last", note = "Older automatic backups are deleted. Nothing else in the folder is touched.") {
        Segments(AppSettings.KEEP_CHOICES, s.backupKeep, { "$it" }) { v -> viewModel.update { it.copy(backupKeep = v) } }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        FilledTonalButton(onClick = viewModel::backUpNow, enabled = backup.folderUri != null && !state.backingUp) { Text("Back up now") }
        if (state.backingUp) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
    }
    val now = System.currentTimeMillis()
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        BackupStatusText.describe(backup, now).forEachIndexed { i, line ->
            Text(
                line,
                style = MaterialTheme.typography.bodyMedium,
                color = if (i == 0 && backup.isFailing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            "To restore one, use ⋮ → Restore from backup in the library.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private class Licence(val name: String, val notice: String, val url: String? = null, val showFontLicence: Boolean = false)

private val Licences = listOf(
    Licence("Roboto Flex (headings)", "Copyright 2017 The Roboto Flex Project Authors. SIL Open Font License 1.1.", showFontLicence = true),
    Licence(
        "Noto Sans CJK (the パ in the icon)",
        "Copyright 2014–2021 Adobe, with Reserved Font Name ‘Source’. SIL Open Font License 1.1.",
        showFontLicence = true,
    ),
    Licence("junrar (CBR comics)", "Copyright the junrar authors. UnRAR licence.", "https://github.com/junrar/junrar/blob/master/LICENSE"),
    Licence("Apache Commons Compress (CB7 comics)", "Copyright The Apache Software Foundation. Apache License 2.0.", "https://www.apache.org/licenses/LICENSE-2.0"),
    Licence("XZ for Java (CB7 comics)", "By Lasse Collin and the Tukaani project. BSD Zero Clause License.", "https://spdx.org/licenses/0BSD.html"),
    Licence(
        "Android Jetpack: Compose, Material 3, Room, WorkManager",
        "Copyright The Android Open Source Project. Apache License 2.0.",
        "https://www.apache.org/licenses/LICENSE-2.0",
    ),
)

@Composable
private fun About(onVersionTap: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val version = remember {
        @Suppress("DEPRECATION") // The flags overload is Android 13+.
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
    }
    var showFontLicence by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            // Seven taps show the Developer section.
            .clickable(interactionSource = null, indication = null, onClick = onVersionTap)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text("Paneru $version", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Text(
            "パネル: “panel”. A comic and manga reader that shows one panel at a time.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    TextButton(onClick = { uriHandler.openUri(REPO_URL) }, modifier = Modifier.padding(horizontal = 4.dp)) {
        Text("Source code and releases on GitHub")
    }
    Text(
        "Fonts and libraries",
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
    for (licence in Licences) {
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = "Read the licence") {
                    if (licence.showFontLicence) showFontLicence = true else licence.url?.let(uriHandler::openUri)
                }
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(licence.name, style = MaterialTheme.typography.bodyMedium)
            Text(licence.notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (showFontLicence) {
        val resources = LocalResources.current
        val text = remember { resources.openRawResource(R.raw.ofl).bufferedReader().use { it.readText() } }
        AlertDialog(
            onDismissRequest = { showFontLicence = false },
            title = { Text("SIL Open Font License 1.1") },
            text = {
                Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = { TextButton(onClick = { showFontLicence = false }) { Text("Close") } },
        )
    }
}

/** Tools for working on Paneru itself: the detection test set export. */
@Composable
private fun Developer(state: SettingsState, viewModel: SettingsViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) viewModel.exportTestPages(uri)
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Export detection test pages", style = MaterialTheme.typography.bodyLarge)
        Text(
            "Saves every page you fixed with Edit panels, with your fix, and up to 100 other pages from comics you've " +
                "read, with what Paneru finds on them, into a new folder inside the one you choose. For checking panel " +
                "detection on a computer. They're pages from your comics: keep them private.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val progress = state.exportProgress
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            FilledTonalButton(onClick = { picker.launch(null) }, enabled = progress == null) { Text("Export…") }
            if (progress != null) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                Text(if (progress.total == 0) "Starting…" else "${progress.done} of ${progress.total}", style = MaterialTheme.typography.bodyMedium)
            }
        }
        TextButton(onClick = { viewModel.setDeveloper(false) }, contentPadding = PaddingValues(0.dp)) { Text("Hide developer options") }
    }
}

private const val REPO_URL = "https://github.com/KlakCodes/paneru"

@Composable
private fun Section(title: String) {
    Column {
        Spacer(Modifier.height(16.dp))
        HorizontalDivider()
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
}

/** A setting with a label, an optional note under it, and its control. */
@Composable
private fun Choice(label: String, note: String? = null, control: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Column(Modifier.widthIn(max = 480.dp)) { control() }
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Segments(options: List<T>, selected: T, label: (T) -> String, enabled: Boolean = true, onPick: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onPick(option) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                enabled = enabled,
                label = { Text(label(option), maxLines = 1) },
            )
        }
    }
}

@Composable
private fun SwitchRow(label: String, note: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A setting with a few longer choices, each a radio button with a label and an optional note. */
@Composable
private fun <T> Radios(label: String, options: List<Pair<T, Pair<String, String?>>>, selected: T, onPick: (T) -> Unit) {
    Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
    Column(Modifier.selectableGroup()) {
        for ((value, text) in options) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = value == selected, role = Role.RadioButton, onClick = { onPick(value) })
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = value == selected, onClick = null, modifier = Modifier.padding(12.dp))
                Column {
                    Text(text.first, style = MaterialTheme.typography.bodyMedium)
                    text.second?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
