package com.klakcodes.paneru.library.backup

import com.klakcodes.paneru.library.SortMode
import com.klakcodes.paneru.library.db.BookEntity
import com.klakcodes.paneru.library.db.FolderEntity
import com.klakcodes.paneru.library.db.FolderSortEntity
import com.klakcodes.paneru.library.db.LayoutPanelEntity
import com.klakcodes.paneru.library.db.LibraryFileEntity
import com.klakcodes.paneru.library.db.PageLayoutEntity
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection
import com.klakcodes.paneru.settings.AnimationSpeed
import com.klakcodes.paneru.settings.AppSettings
import com.klakcodes.paneru.settings.BackupFrequency
import com.klakcodes.paneru.settings.ColourChoice
import com.klakcodes.paneru.settings.NewComicDirection
import com.klakcodes.paneru.settings.TapZones
import com.klakcodes.paneru.settings.ThemeMode
import com.klakcodes.paneru.settings.enumOrNull

/** Why a file can't be restored, in words for the reader. */
class BackupException(message: String) : Exception(message)

/** Everything a backup holds: reading data and settings, never the comics themselves. */
data class Backup(
    val createdAt: Long,
    val settings: Settings,
    /** Linked folders, to ask for again after restoring: folder permissions don't survive a reinstall. */
    val folders: List<Folder>,
    val books: List<Book>,
    /** How each library folder is sorted. [Sort.folderUri] and [Sort.path] are "" for the top level. Added in 0.3.0. */
    val sorts: List<Sort> = emptyList(),
) {
    data class Settings(
        val wholePages: Boolean,
        val showOutlines: Boolean,
        val lastDirection: ReadingDirection,
        /** The Settings screen's settings. Added in 0.4.0: all null in older backups. */
        val preferences: Preferences = Preferences(),
    )

    /**
     * The Settings screen's settings (see [AppSettings]). Each is null when the backup doesn't have it (made
     * before 0.4.0, or a value from a newer version this one doesn't know), and then the phone's own is kept.
     *
     * Automatic backups' on/off and folder aren't here: the folder permission belongs to this phone.
     */
    data class Preferences(
        val theme: ThemeMode? = null,
        val colours: ColourChoice? = null,
        val keepScreenOn: Boolean? = null,
        val volumeKeys: Boolean? = null,
        val animationSpeed: AnimationSpeed? = null,
        val tapZones: TapZones? = null,
        val newComicDirection: NewComicDirection? = null,
        val backupFrequency: BackupFrequency? = null,
        val backupKeep: Int? = null,
    ) {
        /** [current] with the settings this backup has. */
        fun applyTo(current: AppSettings) = current.copy(
            theme = theme ?: current.theme,
            colours = colours ?: current.colours,
            keepScreenOn = keepScreenOn ?: current.keepScreenOn,
            volumeKeys = volumeKeys ?: current.volumeKeys,
            animationSpeed = animationSpeed ?: current.animationSpeed,
            tapZones = tapZones ?: current.tapZones,
            newComicDirection = newComicDirection ?: current.newComicDirection,
            backupFrequency = backupFrequency ?: current.backupFrequency,
            backupKeep = backupKeep ?: current.backupKeep,
        )

        companion object {
            fun of(s: AppSettings) = Preferences(
                s.theme, s.colours, s.keepScreenOn, s.volumeKeys, s.animationSpeed, s.tapZones, s.newComicDirection,
                s.backupFrequency, s.backupKeep,
            )
        }
    }

    data class Folder(val uri: String, val name: String)

    /** One comic's reading data, keyed by its content [id], so it finds its comic wherever the file is. */
    data class Book(
        val id: String,
        val title: String,
        val direction: ReadingDirection?,
        val page: Int,
        val panel: Int,
        val lastOpenedAt: Long,
        val pageCount: Int,
        /** Taken out of the library: it stays out when it turns up again. */
        val removed: Boolean,
        val layouts: List<Layout>,
        /** Read to the end. Added in 0.3.0; for older backups, a comic left on its last page. */
        val finished: Boolean = false,
        /** Two-page view and its pairing. Added in 0.5.0; off in older backups. */
        val twoPage: Boolean = false,
        val shiftPairs: Boolean = false,
    )

    /** A hand-edited page: its panels in reading order for [direction]. [editedAt] decides between two edits. */
    data class Layout(val page: Int, val direction: ReadingDirection, val editedAt: Long, val panels: List<PanelRect>)

    data class Sort(val folderUri: String, val path: String, val mode: SortMode, val descending: Boolean)
}

/**
 * The backup file: JSON, with an app marker and a format version. Pure Kotlin, so writing, reading and
 * every check are covered by JVM tests.
 */
object BackupFormat {

    /**
     * The format this version writes, and the newest it reads. Fields added since (finished and sorts in
     * 0.3.0, the Settings screen's settings in 0.4.0, two-page view per comic in 0.5.0) are optional, so older versions still read new backups.
     */
    const val VERSION = 1

    private const val APP = "Paneru"

    const val NOT_A_BACKUP = "That file isn't a Paneru backup."
    const val TOO_NEW = "That backup was made by a newer version of Paneru. Update Paneru, then restore it again."
    const val DAMAGED = "That backup is damaged, so nothing was restored."

    /**
     * Builds a backup from the database's rows. Only comics with something worth keeping go in: ones read,
     * given a direction, edited or removed. A comic counts as removed when all its files are hidden, or when
     * it's still waiting to be hidden from an earlier restore.
     */
    fun fromRows(
        createdAt: Long,
        settings: Backup.Settings,
        folders: List<FolderEntity>,
        books: List<BookEntity>,
        layouts: List<PageLayoutEntity>,
        panels: List<LayoutPanelEntity>,
        files: List<LibraryFileEntity>,
        sorts: List<FolderSortEntity> = emptyList(),
    ): Backup {
        val layoutsByBook = layouts.groupBy { it.bookId }
        val panelsByPage = panels.groupBy { it.bookId to it.pageIndex }
        val filesByBook = files.filter { it.bookId != null }.groupBy { it.bookId!! }
        val kept = books.mapNotNull { b ->
            val bookFiles = filesByBook[b.id].orEmpty()
            val removed = b.hideWhenFound || (bookFiles.isNotEmpty() && bookFiles.all { it.hidden })
            val pages = layoutsByBook[b.id].orEmpty().sortedBy { it.pageIndex }.map { l ->
                Backup.Layout(
                    page = l.pageIndex,
                    direction = l.direction,
                    editedAt = l.editedAt,
                    panels = panelsByPage[b.id to l.pageIndex].orEmpty().sortedBy { it.position }
                        .map { PanelRect(it.left, it.top, it.right, it.bottom) },
                )
            }
            val worthKeeping = b.lastOpenedAt > 0 || b.direction != null || b.page > 0 || b.panel > 0 || b.finished || b.twoPage || b.shiftPairs || pages.isNotEmpty() || removed
            if (!worthKeeping) return@mapNotNull null
            Backup.Book(b.id, b.title, b.direction, b.page, b.panel, b.lastOpenedAt, b.pageCount, removed, pages, b.finished, b.twoPage, b.shiftPairs)
        }
        val sortList = sorts.map { Backup.Sort(it.folderUri, it.path, it.mode, it.descending) }
        return Backup(createdAt, settings, folders.map { Backup.Folder(it.uri, it.name) }, kept, sortList)
    }

    fun write(backup: Backup): String = Json.write(
        linkedMapOf(
            "app" to APP,
            "format" to VERSION,
            "createdAt" to backup.createdAt,
            "settings" to linkedMapOf<String, Any?>(
                "wholePages" to backup.settings.wholePages,
                "showOutlines" to backup.settings.showOutlines,
                "lastDirection" to backup.settings.lastDirection.name,
            ).apply { putAll(writePreferences(backup.settings.preferences)) },
            "folders" to backup.folders.map { linkedMapOf("uri" to it.uri, "name" to it.name) },
            "books" to backup.books.map { b ->
                linkedMapOf(
                    "id" to b.id,
                    "title" to b.title,
                    "direction" to b.direction?.name,
                    "page" to b.page,
                    "panel" to b.panel,
                    "lastOpenedAt" to b.lastOpenedAt,
                    "pageCount" to b.pageCount,
                    "removed" to b.removed,
                    "finished" to b.finished,
                    "twoPage" to b.twoPage,
                    "shiftPairs" to b.shiftPairs,
                    "layouts" to b.layouts.map { l ->
                        linkedMapOf(
                            "page" to l.page,
                            "direction" to l.direction.name,
                            "editedAt" to l.editedAt,
                            "panels" to l.panels.map { listOf(it.left, it.top, it.right, it.bottom) },
                        )
                    },
                )
            },
            "sorts" to backup.sorts.map {
                linkedMapOf("folderUri" to it.folderUri, "path" to it.path, "mode" to it.mode.name, "descending" to it.descending)
            },
        ),
    )

    /** The preferences that are set, by key (missing ones are left out). */
    private fun writePreferences(p: Backup.Preferences): Map<String, Any> = listOfNotNull(
        p.theme?.let { "theme" to it.name },
        p.colours?.let { "colours" to it.name },
        p.keepScreenOn?.let { "keepScreenOn" to it },
        p.volumeKeys?.let { "volumeKeys" to it },
        p.animationSpeed?.let { "animationSpeed" to it.name },
        p.tapZones?.let { "tapZones" to it.name },
        p.newComicDirection?.let { "newComicDirection" to it.name },
        p.backupFrequency?.let { "backupFrequency" to it.name },
        p.backupKeep?.let { "backupKeep" to it },
    ).toMap()

    /**
     * Reads a backup, checking all of it first: anything wrong refuses the whole file, so a restore never
     * half-applies.
     *
     * @throws BackupException with a message for the reader.
     */
    fun parse(text: String): Backup {
        val root = try {
            Json.parse(text)
        } catch (e: Json.SyntaxException) {
            throw BackupException(NOT_A_BACKUP)
        }
        if (root !is Map<*, *> || root["app"] != APP) throw BackupException(NOT_A_BACKUP)
        val version = root["format"] as? Long ?: throw BackupException(NOT_A_BACKUP)
        if (version > VERSION) throw BackupException(TOO_NEW)
        if (version < 1) throw BackupException(NOT_A_BACKUP)
        return try {
            read(root)
        } catch (e: BadField) {
            throw BackupException(DAMAGED)
        }
    }

    /** A field that's missing or wrong. Turned into [DAMAGED]. */
    private class BadField(what: String) : Exception(what)

    private fun read(root: Map<*, *>): Backup {
        val settings = root.obj("settings")
        val books = root.list("books").map { readBook(it.asObj()) }
        if (books.map { it.id }.toSet().size != books.size) throw BadField("a comic twice")
        return Backup(
            createdAt = root.long("createdAt"),
            settings = Backup.Settings(
                wholePages = settings.bool("wholePages"),
                showOutlines = settings.bool("showOutlines"),
                lastDirection = direction(settings["lastDirection"]) ?: throw BadField("lastDirection"),
                preferences = readPreferences(settings),
            ),
            folders = root.list("folders").map { val f = it.asObj(); Backup.Folder(f.string("uri"), f.string("name")) },
            books = books,
            // Optional (added in 0.3.0). A sort this version doesn't know, from a newer one, is skipped.
            sorts = (root["sorts"] ?: emptyList<Any>()).let { it as? List<*> ?: throw BadField("sorts") }.mapNotNull { readSort(it.asObj()) },
        )
    }

    /**
     * The Settings screen's settings (optional, added in 0.4.0). A value of the wrong type is damage; a name this
     * version doesn't know (from a newer one) is skipped, keeping the phone's own.
     */
    private fun readPreferences(s: Map<*, *>) = Backup.Preferences(
        theme = s.optionalName("theme")?.let { enumOrNull<ThemeMode>(it) },
        colours = s.optionalName("colours")?.let { enumOrNull<ColourChoice>(it) },
        keepScreenOn = s.optionalBool("keepScreenOn"),
        volumeKeys = s.optionalBool("volumeKeys"),
        animationSpeed = s.optionalName("animationSpeed")?.let { enumOrNull<AnimationSpeed>(it) },
        tapZones = s.optionalName("tapZones")?.let { enumOrNull<TapZones>(it) },
        newComicDirection = s.optionalName("newComicDirection")?.let { enumOrNull<NewComicDirection>(it) },
        backupFrequency = s.optionalName("backupFrequency")?.let { enumOrNull<BackupFrequency>(it) },
        backupKeep = if (s.containsKey("backupKeep")) AppSettings.validKeep(s.long("backupKeep")) else null,
    )

    private fun Map<*, *>.optionalName(key: String): String? = if (containsKey(key)) string(key) else null
    private fun Map<*, *>.optionalBool(key: String): Boolean? = if (containsKey(key)) bool(key) else null

    private fun readSort(s: Map<*, *>): Backup.Sort? {
        val mode = SortMode.entries.firstOrNull { it.name == s.string("mode") } ?: return null
        return Backup.Sort(s.string("folderUri"), s.string("path"), mode, s.bool("descending"))
    }

    private fun readBook(b: Map<*, *>): Backup.Book {
        val id = b.string("id")
        if (id.isBlank()) throw BadField("id")
        val layouts = b.list("layouts").map { readLayout(it.asObj()) }
        val page = b.count("page")
        val pageCount = b.count("pageCount")
        val lastOpenedAt = b.long("lastOpenedAt").also { if (it < 0) throw BadField("lastOpenedAt") }
        if (layouts.map { it.page }.toSet().size != layouts.size) throw BadField("a page twice")
        return Backup.Book(
            id = id,
            title = b.string("title"),
            direction = b["direction"]?.let { direction(it) ?: throw BadField("direction") },
            page = page,
            panel = b.count("panel"),
            lastOpenedAt = lastOpenedAt,
            pageCount = pageCount,
            removed = b.bool("removed"),
            layouts = layouts,
            // Optional (added in 0.3.0). Older backups: a comic left on its last page, as the library showed it then.
            finished = if (b.containsKey("finished")) b.bool("finished") else lastOpenedAt > 0 && pageCount > 0 && page >= pageCount - 1,
            // Optional (added in 0.5.0).
            twoPage = b.containsKey("twoPage") && b.bool("twoPage"),
            shiftPairs = b.containsKey("shiftPairs") && b.bool("shiftPairs"),
        )
    }

    private fun readLayout(l: Map<*, *>): Backup.Layout {
        val panels = l.list("panels").map { p ->
            val n = (p as? List<*>)?.map { (it as? Number)?.toFloat() ?: throw BadField("panel") } ?: throw BadField("panel")
            if (n.size != 4) throw BadField("panel")
            val rect = PanelRect(n[0], n[1], n[2], n[3])
            val inPage = listOf(rect.left, rect.top, rect.right, rect.bottom).all { it in 0f..1f }
            if (!inPage || rect.left >= rect.right || rect.top >= rect.bottom) throw BadField("panel")
            rect
        }
        return Backup.Layout(
            page = l.count("page"),
            direction = direction(l["direction"]) ?: throw BadField("direction"),
            editedAt = l.long("editedAt").also { if (it < 0) throw BadField("editedAt") },
            panels = panels,
        )
    }

    private fun direction(value: Any?): ReadingDirection? = ReadingDirection.entries.firstOrNull { it.name == value }

    private fun Any?.asObj(): Map<*, *> = this as? Map<*, *> ?: throw BadField("object")
    private fun Map<*, *>.obj(key: String): Map<*, *> = this[key].asObj()
    private fun Map<*, *>.list(key: String): List<*> = this[key] as? List<*> ?: throw BadField(key)
    private fun Map<*, *>.string(key: String): String = this[key] as? String ?: throw BadField(key)
    private fun Map<*, *>.bool(key: String): Boolean = this[key] as? Boolean ?: throw BadField(key)
    private fun Map<*, *>.long(key: String): Long = this[key] as? Long ?: throw BadField(key)

    /** A whole number from 0 up that fits an Int: a page, panel or page count. */
    private fun Map<*, *>.count(key: String): Int {
        val n = long(key)
        if (n < 0 || n > Int.MAX_VALUE) throw BadField(key)
        return n.toInt()
    }
}
