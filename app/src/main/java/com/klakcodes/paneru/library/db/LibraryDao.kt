package com.klakcodes.paneru.library.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.klakcodes.paneru.library.backup.Backup
import com.klakcodes.paneru.library.backup.BackupFormat
import com.klakcodes.paneru.library.backup.BackupMerge
import com.klakcodes.paneru.panels.ReadingDirection
import kotlinx.coroutines.flow.Flow

@Dao
abstract class LibraryDao {

    @Query("SELECT * FROM books WHERE id = :id")
    abstract suspend fun book(id: String): BookEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertIfNew(book: BookEntity)

    @Upsert
    abstract suspend fun upsertBook(book: BookEntity)

    @Query("UPDATE books SET title = :title, lastOpenedAt = :openedAt, pageCount = :pageCount WHERE id = :id")
    protected abstract suspend fun touch(id: String, title: String, openedAt: Long, pageCount: Int)

    @Query("UPDATE books SET pageCount = :pageCount WHERE id = :id")
    protected abstract suspend fun setPageCount(id: String, pageCount: Int)

    /** Records that a comic was opened, adding it if it's new, and returns its row with the saved position. */
    @Transaction
    open suspend fun opened(id: String, title: String, openedAt: Long, pageCount: Int): BookEntity {
        insertIfNew(BookEntity(id = id, title = title))
        touch(id, title, openedAt, pageCount)
        return checkNotNull(book(id))
    }

    /** Makes sure a scanned comic has a row (keeping any reading data it already has) and records its page count. */
    @Transaction
    open suspend fun scanned(id: String, title: String, pageCount: Int) {
        insertIfNew(BookEntity(id = id, title = title))
        setPageCount(id, pageCount)
    }

    // --- The library: linked folders and the comic files in them ---

    /** Every comic file shown in the library (readable and not removed), with its comic's reading data. */
    @Query(
        """
        SELECT f.uri, f.folderUri, f.path, f.addedAt, b.id AS bookId, b.title, b.page, b.pageCount, b.lastOpenedAt, b.finished
        FROM library_files f JOIN books b ON f.bookId = b.id
        WHERE f.hidden = 0
        """,
    )
    abstract fun libraryEntries(): Flow<List<LibraryEntry>>

    /** The comics shown in one folder of a linked folder (not its subfolders). */
    @Query(
        """
        SELECT f.uri, f.folderUri, f.path, f.addedAt, b.id AS bookId, b.title, b.page, b.pageCount, b.lastOpenedAt, b.finished
        FROM library_files f JOIN books b ON f.bookId = b.id
        WHERE f.hidden = 0 AND f.folderUri = :folderUri AND f.path = :path
        """,
    )
    abstract suspend fun entriesIn(folderUri: String, path: String): List<LibraryEntry>

    @Query("SELECT * FROM folder_sorts")
    abstract fun folderSorts(): Flow<List<FolderSortEntity>>

    @Upsert
    abstract suspend fun upsertSort(sort: FolderSortEntity)

    @Query("SELECT * FROM folders ORDER BY name COLLATE NOCASE")
    abstract fun folders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders")
    abstract suspend fun folderList(): List<FolderEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertFolder(folder: FolderEntity)

    /** Unlinks a folder; its files go with it (foreign key cascade). Reading data stays in books. */
    @Query("DELETE FROM folders WHERE uri = :uri")
    abstract suspend fun deleteFolder(uri: String)

    @Query("SELECT * FROM library_files WHERE folderUri = :folderUri")
    abstract suspend fun filesIn(folderUri: String): List<LibraryFileEntity>

    @Query("SELECT * FROM library_files WHERE folderUri IS NULL")
    abstract suspend fun singleFiles(): List<LibraryFileEntity>

    @Query("SELECT * FROM library_files WHERE uri = :uri")
    abstract suspend fun libraryFile(uri: String): LibraryFileEntity?

    @Query("SELECT * FROM library_files WHERE bookId = :bookId")
    abstract suspend fun filesOf(bookId: String): List<LibraryFileEntity>

    @Upsert
    abstract suspend fun upsertFile(file: LibraryFileEntity)

    @Query("DELETE FROM library_files WHERE uri IN (:uris)")
    abstract suspend fun deleteFiles(uris: List<String>)

    @Query("UPDATE library_files SET hidden = 1 WHERE bookId = :bookId")
    abstract suspend fun hideBook(bookId: String)

    @Query("UPDATE books SET page = :page, panel = :panel WHERE id = :id")
    abstract suspend fun setPosition(id: String, page: Int, panel: Int)

    @Query("UPDATE books SET direction = :direction WHERE id = :id")
    abstract suspend fun setDirection(id: String, direction: ReadingDirection)

    /** Marks a comic as read to the end. It stays finished when the reader goes back. */
    @Query("UPDATE books SET twoPage = :twoPage, shiftPairs = :shiftPairs WHERE id = :id")
    abstract suspend fun setPageView(id: String, twoPage: Boolean, shiftPairs: Boolean)

    @Query("UPDATE books SET finished = 1 WHERE id = :id")
    abstract suspend fun setFinished(id: String)

    @Query("SELECT * FROM page_layouts WHERE bookId = :bookId")
    abstract suspend fun pageLayouts(bookId: String): List<PageLayoutEntity>

    @Query("SELECT * FROM layout_panels WHERE bookId = :bookId ORDER BY pageIndex, position")
    abstract suspend fun layoutPanels(bookId: String): List<LayoutPanelEntity>

    /** Removes a page's hand-edited layout; its panels go with it (foreign key cascade). */
    @Query("DELETE FROM page_layouts WHERE bookId = :bookId AND pageIndex = :pageIndex")
    abstract suspend fun deletePageLayout(bookId: String, pageIndex: Int)

    @Insert
    protected abstract suspend fun insertPageLayout(page: PageLayoutEntity)

    @Insert
    protected abstract suspend fun insertPanels(panels: List<LayoutPanelEntity>)

    /** Replaces one page's layout with [page] and [panels] in one transaction. */
    @Transaction
    open suspend fun replacePageLayout(page: PageLayoutEntity, panels: List<LayoutPanelEntity>) {
        deletePageLayout(page.bookId, page.pageIndex)
        insertPageLayout(page)
        insertPanels(panels)
    }

    /** Brings comics over from the storage used before Room, all or nothing. */
    @Transaction
    open suspend fun importBooks(books: List<Pair<BookEntity, List<Pair<PageLayoutEntity, List<LayoutPanelEntity>>>>>) {
        for ((book, layouts) in books) {
            upsertBook(book)
            for ((page, panels) in layouts) replacePageLayout(page, panels)
        }
    }

    // --- Backup and restore (and the detection test export) ---

    @Query("SELECT * FROM books")
    abstract suspend fun allBooks(): List<BookEntity>

    @Query("SELECT * FROM page_layouts")
    abstract suspend fun allPageLayouts(): List<PageLayoutEntity>

    @Query("SELECT * FROM layout_panels")
    abstract suspend fun allLayoutPanels(): List<LayoutPanelEntity>

    @Query("SELECT * FROM library_files")
    abstract suspend fun allFiles(): List<LibraryFileEntity>

    @Query("SELECT * FROM folder_sorts")
    protected abstract suspend fun allSorts(): List<FolderSortEntity>

    /** Everything a backup is made from, read in one transaction so it's consistent. */
    @Transaction
    open suspend fun backupRows(createdAt: Long, settings: Backup.Settings): Backup =
        BackupFormat.fromRows(createdAt, settings, folderList(), allBooks(), allPageLayouts(), allLayoutPanels(), allFiles(), allSorts())

    /** Merges [backup] into the database (see [BackupMerge]) in one transaction: all of it, or none. */
    @Transaction
    open suspend fun restore(backup: Backup): BackupMerge.Plan {
        val current = BackupMerge.Current(
            books = allBooks().associateBy { it.id },
            layoutEditedAt = allPageLayouts().associate { (it.bookId to it.pageIndex) to it.editedAt },
            inLibrary = allFiles().mapNotNullTo(HashSet()) { it.bookId },
        )
        val plan = BackupMerge.plan(backup, current)
        for (book in plan.books) upsertBook(book) // an update, never a delete, so a comic's layouts stay
        for ((page, panels) in plan.layouts) replacePageLayout(page, panels)
        for (sort in plan.sorts) upsertSort(sort)
        return plan
    }

    /** Comics a restored backup says to keep out of the library when their files turn up. */
    @Query("SELECT id FROM books WHERE hideWhenFound = 1")
    abstract suspend fun hideWhenFound(): List<String>

    @Query("UPDATE books SET hideWhenFound = 0 WHERE id IN (:ids)")
    abstract suspend fun clearHideWhenFound(ids: List<String>)
}
