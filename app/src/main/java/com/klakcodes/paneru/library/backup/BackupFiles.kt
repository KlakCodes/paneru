package com.klakcodes.paneru.library.backup

import java.security.MessageDigest
import java.time.LocalDateTime

/**
 * Automatic backups' files: their names, which old ones to delete, and whether anything has changed since
 * the last one. Pure Kotlin (BackupFilesTest).
 */
object BackupFiles {

    /** `paneru-backup-YYYY-MM-DD-HHmm.json`: only files named exactly like this are ever deleted. */
    private val AUTOMATIC = Regex("""paneru-backup-\d{4}-\d{2}-\d{2}-\d{4}\.json""")

    fun name(time: LocalDateTime): String =
        "paneru-backup-%04d-%02d-%02d-%02d%02d.json".format(time.year, time.monthValue, time.dayOfMonth, time.hour, time.minute)

    /**
     * True for an automatic backup's name. Anything else in the folder, including a backup saved by hand
     * (`paneru-backup-YYYY-MM-DD.json`) or a copy the storage app renamed (`... (1).json`), is left alone.
     */
    fun isAutomatic(name: String): Boolean = AUTOMATIC.matches(name)

    /**
     * Which of the files [names] (everything in the backup folder) to delete so only the newest [keep]
     * automatic backups are left. The name's date and time order them, so it works on any storage.
     */
    fun toDelete(names: Collection<String>, keep: Int): List<String> {
        require(keep >= 1) { "keep at least one backup" }
        return names.filter(::isAutomatic).distinct().sortedDescending().drop(keep).sorted()
    }

    /**
     * What a backup holds, ignoring when it was made and the order rows came out of the database, so the
     * same reading data always gives the same fingerprint.
     */
    fun fingerprint(backup: Backup): String {
        val normal = backup.copy(
            createdAt = 0,
            folders = backup.folders.sortedBy { it.uri },
            books = backup.books.sortedBy { it.id }.map { b -> b.copy(layouts = b.layouts.sortedBy { it.page }) },
            sorts = backup.sorts.sortedWith(compareBy({ it.folderUri }, { it.path })),
        )
        val digest = MessageDigest.getInstance("SHA-256").digest(BackupFormat.write(normal).toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** Whether [backup] has anything the last backup (with fingerprint [last], null if none) didn't. */
    fun hasChanged(backup: Backup, last: String?): Boolean = last == null || fingerprint(backup) != last
}
