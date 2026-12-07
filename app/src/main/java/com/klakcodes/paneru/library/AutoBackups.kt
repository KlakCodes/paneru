package com.klakcodes.paneru.library

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.klakcodes.paneru.MainActivity
import com.klakcodes.paneru.R
import com.klakcodes.paneru.container
import com.klakcodes.paneru.library.backup.Backup
import com.klakcodes.paneru.library.backup.BackupFiles
import com.klakcodes.paneru.library.backup.BackupFormat
import com.klakcodes.paneru.library.db.LibraryDao
import com.klakcodes.paneru.settings.AutoBackupState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Automatic backups: the same file as "Back up reading data", written daily or weekly by WorkManager into a
 * folder the reader chose, as `paneru-backup-YYYY-MM-DD-HHmm.json`. Only the newest few of those are kept;
 * nothing else in the folder is ever touched (see [BackupFiles]).
 *
 * A scheduled run only writes when something has changed since the last backup. How it went is kept in
 * [ReadingStore.autoBackup] for the Settings screen. After [AutoBackupState.FAILURES_BEFORE_NOTIFYING]
 * failures in a row there's one quiet notification, on a channel the reader can turn off.
 */
class AutoBackups(
    context: Context,
    private val backups: Backups,
    private val store: ReadingStore,
    private val dao: LibraryDao,
) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** One backup at a time, scheduled or "Back up now". */
    private val lock = Mutex()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    /** What "Back up now" or choosing a folder did, for the Settings screen to show once. */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    val state: StateFlow<AutoBackupState> get() = store.autoBackup

    init {
        // Keep WorkManager's job in step with the settings: on or off, how often, and the folder (a restore
        // can change how often, too).
        scope.launch {
            combine(store.settings, store.autoBackup) { s, a -> Triple(s.autoBackup, s.backupFrequency, a.folderUri) }
                .distinctUntilChanged()
                .drop(1)
                .collect { schedule(ExistingPeriodicWorkPolicy.UPDATE) }
        }
    }

    fun clearNotice() {
        _notice.value = null
    }

    /**
     * Makes sure the job is scheduled if automatic backups are on, leaving one that already is as it was.
     * WorkManager keeps it across restarts and app updates; this repairs it if it was ever lost.
     */
    fun ensureScheduled() = schedule(ExistingPeriodicWorkPolicy.KEEP)

    private fun schedule(policy: ExistingPeriodicWorkPolicy) {
        val work = WorkManager.getInstance(app)
        val settings = store.settings.value
        if (!settings.autoBackup || store.autoBackup.value.folderUri == null) {
            work.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<BackupWorker>(settings.backupFrequency.days, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .build()
        work.enqueueUniquePeriodicWork(WORK_NAME, policy, request)
    }

    /** Uses [tree] (from the system folder picker) for automatic backups, keeping read and write access to it. */
    fun setFolder(tree: Uri) = scope.launch {
        try {
            resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (e: SecurityException) {
            Log.w(TAG, "No lasting access to the backup folder", e)
            _notice.value = "Paneru couldn't keep access to that folder. Try another one."
            return@launch
        }
        val old = store.autoBackup.value.folderUri
        val name = Documents.name(resolver, treeDocument(tree)) ?: tree.lastPathSegment ?: "Backups"
        // A new folder gets a backup on the next run, even if nothing has changed.
        store.updateAutoBackup {
            it.copy(folderUri = tree.toString(), folderName = name, lastFingerprint = null, lastFailure = null, lastFailureAt = 0, failures = 0, failureNotified = false)
        }
        if (old != null && old != tree.toString()) releaseFolder(old)
    }

    /** Gives up access to an old backup folder, except the read access a linked comic folder needs. */
    private suspend fun releaseFolder(uri: String) {
        val linked = dao.folderList().any { it.uri == uri }
        val flags = if (linked) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            resolver.releasePersistableUriPermission(Uri.parse(uri), flags)
        } catch (e: SecurityException) {
            // Already gone.
        }
    }

    /** "Back up now": writes a backup whether or not anything has changed. */
    fun backUpNow() {
        if (_running.value) return
        scope.launch {
            val ok = attempt(force = true)
            _notice.value = if (ok) "Backed up to ${store.autoBackup.value.folderName}." else "Couldn't back up: ${store.autoBackup.value.lastFailure}"
        }
    }

    /** A scheduled run, from [BackupWorker]: backs up if automatic backups are on and something has changed. */
    suspend fun runScheduled() {
        if (!store.settings.value.autoBackup) return
        val ok = attempt(force = false)
        if (ok) {
            NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID)
        } else if (store.autoBackup.value.shouldNotify) {
            notifyFailing()
            store.updateAutoBackup { it.copy(failureNotified = true) }
        }
    }

    /** Backs up, unless nothing has changed and it isn't [force]d. False if it failed (the reason is recorded). */
    private suspend fun attempt(force: Boolean): Boolean = lock.withLock {
        _running.value = true
        try {
            withContext(Dispatchers.IO) { attemptLocked(force) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Automatic backup failed", e)
            val why = reason(e)
            store.updateAutoBackup { it.failed(System.currentTimeMillis(), why) }
            false
        } finally {
            _running.value = false
        }
    }

    private suspend fun attemptLocked(force: Boolean) {
        val folder = store.autoBackup.value.folderUri ?: throw NoFolder()
        val tree = Uri.parse(folder)
        // Looked at first, so a folder that's gone is reported even when there's nothing new to back up.
        val existing = children(tree)
        val now = System.currentTimeMillis()
        val backup = backups.snapshot(now)
        val fingerprint = BackupFiles.fingerprint(backup)
        if (!force && fingerprint == store.autoBackup.value.lastFingerprint) {
            store.updateAutoBackup { it.copy(lastCheckedAt = now, lastFailure = null, lastFailureAt = 0, failures = 0, failureNotified = false) }
            return
        }
        write(tree, existing, backup, now)
        store.updateAutoBackup { it.succeeded(now, fingerprint) }
        prune(tree, store.settings.value.backupKeep)
    }

    private fun write(tree: Uri, existing: List<Pair<String, Uri>>, backup: Backup, now: Long) {
        val name = BackupFiles.name(LocalDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault()))
        // Twice in one minute ("Back up now" again) writes over the same file rather than making "... (1).json".
        val old = existing.firstOrNull { it.first == name }?.second
        val target = old ?: DocumentsContract.createDocument(resolver, treeDocument(tree), "application/json", name)
            ?: throw FileNotFoundException("Couldn't create $name")
        try {
            val out = resolver.openOutputStream(target, "wt") ?: throw FileNotFoundException(target.toString())
            out.use { it.write(BackupFormat.write(backup).toByteArray(Charsets.UTF_8)) }
        } catch (e: Exception) {
            // Don't leave half a backup behind, where it would count as one of the kept ones.
            if (old == null) runCatching { DocumentsContract.deleteDocument(resolver, target) }
            throw e
        }
    }

    /** Deletes the oldest automatic backups beyond [keep]. A failure here doesn't fail the backup. */
    private fun prune(tree: Uri, keep: Int) {
        try {
            val files = children(tree)
            val doomed = BackupFiles.toDelete(files.map { it.first }, keep).toSet()
            for ((name, uri) in files) {
                if (name in doomed) DocumentsContract.deleteDocument(resolver, uri)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't delete old automatic backups", e)
        }
    }

    /** The files (not folders) directly in [tree], by display name. Throws if the folder can't be reached. */
    private fun children(tree: Uri): List<Pair<String, Uri>> {
        val access = resolver.persistedUriPermissions.firstOrNull { it.uri == tree }
        if (access == null || !access.isReadPermission || !access.isWritePermission) throw Unreachable()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        val cursor = try {
            resolver.query(children, columns, null, null, null)
        } catch (e: IllegalArgumentException) {
            throw Unreachable() // some providers say this for a folder that's gone
        } ?: throw Unreachable()
        return cursor.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    if (c.getString(2) == Document.MIME_TYPE_DIR) continue
                    add(name to DocumentsContract.buildDocumentUriUsingTree(tree, id))
                }
            }
        }
    }

    private fun treeDocument(tree: Uri): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    private class NoFolder : Exception()
    private class Unreachable : Exception()

    private fun reason(e: Exception): String = when (e) {
        is NoFolder -> "no backup folder is chosen. Choose one."
        is Unreachable, is SecurityException, is FileNotFoundException, is IllegalArgumentException ->
            "Paneru can't reach the backup folder any more. Choose it again."
        is IOException -> "Paneru couldn't write to the backup folder. Is the storage full?"
        else -> "something went wrong while making the backup."
    }

    /** The one notification after repeated failures. Quiet, and on its own channel the reader can turn off. */
    private fun notifyFailing() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Backup problems", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Tells you when automatic backups have failed several times in a row."
            },
        )
        val open = Intent(app, MainActivity::class.java)
            .setAction(MainActivity.ACTION_SHOW_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val tap = PendingIntent.getActivity(app, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val why = store.autoBackup.value.lastFailure ?: ""
        val notification = NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Automatic backups aren't working")
            .setContentText(why)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$why Open Settings → Backups to fix it."))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(app).notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // Notifications were turned off in the meantime.
        }
    }

    private companion object {
        const val TAG = "Paneru"
        const val WORK_NAME = "automatic-backup"
        const val CHANNEL_ID = "backups"
        const val NOTIFICATION_ID = 1
    }
}

/** WorkManager's daily or weekly job: see [AutoBackups.runScheduled]. Runs without the app being open. */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        (applicationContext as android.app.Application).container.autoBackups.runScheduled()
        // Failures are recorded for the Settings screen; retrying straight away wouldn't help.
        return Result.success()
    }
}
