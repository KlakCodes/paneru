package com.klakcodes.paneru.library.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.klakcodes.paneru.panels.ReadingDirection

@Dao
abstract class LibraryDao {

    @Query("SELECT * FROM books WHERE id = :id")
    abstract suspend fun book(id: String): BookEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertIfNew(book: BookEntity)

    @Upsert
    abstract suspend fun upsertBook(book: BookEntity)

    @Query("UPDATE books SET title = :title, lastOpenedAt = :openedAt WHERE id = :id")
    protected abstract suspend fun touch(id: String, title: String, openedAt: Long)

    /** Records that a comic was opened, adding it if it's new, and returns its row with the saved position. */
    @Transaction
    open suspend fun opened(id: String, title: String, openedAt: Long): BookEntity {
        insertIfNew(BookEntity(id = id, title = title))
        touch(id, title, openedAt)
        return checkNotNull(book(id))
    }

    @Query("UPDATE books SET page = :page, panel = :panel WHERE id = :id")
    abstract suspend fun setPosition(id: String, page: Int, panel: Int)

    @Query("UPDATE books SET direction = :direction WHERE id = :id")
    abstract suspend fun setDirection(id: String, direction: ReadingDirection)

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
}
