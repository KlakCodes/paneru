package com.klakcodes.paneru.library

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import com.klakcodes.paneru.library.backup.Backup
import com.klakcodes.paneru.library.backup.BackupException
import com.klakcodes.paneru.library.backup.BackupFormat
import com.klakcodes.paneru.library.backup.BackupMerge
import com.klakcodes.paneru.library.db.FolderEntity
import com.klakcodes.paneru.library.db.LibraryDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.FileNotFoundException
import java.time.LocalDate

/**
 * Backing up and restoring reading data (see [BackupFormat]) through files the reader picks. Runs in its
 * own app-wide scope, so leaving the screen doesn't cut a backup short.
 *
 * After a restore, the backup's linked folders that aren't linked here are offered for linking again
 * ([foldersToRelink]): folder permissions don't survive reinstalling the app.
 */
class Backups(
    context: Context,
    private val dao: LibraryDao,
    private val books: BookStore,
    private val store: ReadingStore,
) {
    private val resolver = context.applicationContext.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** What happened, for the home screen to show once. */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _foldersToRelink = MutableStateFlow(store.foldersToRelink)
    val foldersToRelink: StateFlow<List<Backup.Folder>> = _foldersToRelink.asStateFlow()

    fun clearNotice() {
        _notice.value = null
    }

    /** Stops offering the backup's folders for linking again. */
    fun dismissRelink() = setRelink(emptyList())

    /** Writes a backup to [uri] (from the system's "create document" picker). */
    fun backUp(uri: Uri) = perform("Couldn't make the backup") {
        val backup = snapshot()
        val out = resolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException(uri.toString())
        out.use { it.write(BackupFormat.write(backup).toByteArray(Charsets.UTF_8)) }
        val pages = backup.books.sumOf { it.layouts.size }
        val comics = if (backup.books.size == 1) "1 comic" else "${backup.books.size} comics"
        val edited = if (pages == 1) "1 edited page" else "$pages edited pages"
        "Backed up $comics and $edited. Keep the file somewhere other than this phone, such as a cloud drive or a computer."
    }

    /** Everything a backup holds, as it is now: the reading data and every setting. */
    internal suspend fun snapshot(now: Long = System.currentTimeMillis()): Backup {
        val settings = Backup.Settings(store.wholePages, store.showOutlines, store.lastDirection, Backup.Preferences.of(store.settings.value))
        return books.withLock { it.backupRows(now, settings) }
    }

    /** Restores the backup at [uri] (from the system's "open document" picker), merging it into what's here. */
    fun restore(uri: Uri) = perform("Couldn't restore that backup") {
        val input = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
        val bytes = input.use { it.readNBytesCompat(MAX_BYTES + 1) }
        if (bytes.size > MAX_BYTES) throw BackupException(BackupFormat.NOT_A_BACKUP)
        val backup = BackupFormat.parse(bytes.toString(Charsets.UTF_8))
        // One transaction: a failure here leaves everything as it was.
        val plan = books.withLock { it.restore(backup) }
        store.wholePages = backup.settings.wholePages
        store.showOutlines = backup.settings.showOutlines
        store.lastDirection = backup.settings.lastDirection
        // Settings the backup has (none before 0.4.0) replace the phone's. Automatic backups stay as they are here.
        store.updateSettings { backup.settings.preferences.applyTo(it) }

        val linked = dao.folderList()
        val missing = (_foldersToRelink.value + backup.folders).distinctBy { it.uri }.filter { !it.isLinked(linked) }
        setRelink(missing)
        val relink = if (missing.isEmpty()) "" else " Link your folders again to see your comics."
        BackupMerge.summary(plan) + relink
    }

    private fun setRelink(folders: List<Backup.Folder>) {
        store.foldersToRelink = folders
        _foldersToRelink.value = folders
    }

    private fun perform(failure: String, work: suspend () -> String) {
        if (_busy.value) return
        _busy.value = true
        scope.launch {
            _notice.value = try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupException) {
                e.message
            } catch (e: Exception) {
                Log.w("Paneru", failure, e)
                "$failure."
            } finally {
                _busy.value = false
            }
        }
    }

    companion object {
        /** Far more than any real backup (a few hundred bytes a comic); anything bigger isn't one. */
        private const val MAX_BYTES = 32 * 1024 * 1024

        /** The name the "save" picker suggests. */
        fun fileName(today: LocalDate = LocalDate.now()) = "paneru-backup-$today.json"

        /**
         * Where the folder picker starts when linking [treeUri] again: the folder itself, if the system
         * still knows it (a hint only; null if it can't be read).
         */
        fun startAt(treeUri: String): Uri? = try {
            val tree = Uri.parse(treeUri)
            DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        } catch (e: Exception) {
            null
        }

        /** A folder counts as linked again if it's the same folder, or one with the same name. */
        fun Backup.Folder.isLinked(linked: List<FolderEntity>) = linked.any { it.uri == uri || it.name == name }
    }
}

/** Reads up to [limit] bytes (InputStream.readNBytes is Java 11, which Android 8 lacks). */
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (out.size() < limit) {
        val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (n == -1) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}
