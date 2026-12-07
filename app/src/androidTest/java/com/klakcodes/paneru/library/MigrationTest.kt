package com.klakcodes.paneru.library

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.klakcodes.paneru.library.db.PaneruDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Builds old database versions from app/schemas and checks each migration keeps the data. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    // Its own file, so it never touches the app's real paneru.db.
    private val testDb = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), PaneruDatabase::class.java)

    @After
    fun deleteTestDatabase() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(testDb)
        File(context.getDatabasePath(testDb).path + ".lck").delete()
    }

    @Test
    fun migrate1To2_keepsReadingDataAndAddsTheLibrary() {
        helper.createDatabase(testDb, 1).use { db ->
            db.execSQL("INSERT INTO books (id, title, direction, page, panel, lastOpenedAt) VALUES ('abc', 'Old Comic', 'RightToLeft', 7, 2, 1000)")
            db.execSQL("INSERT INTO page_layouts (bookId, pageIndex, direction) VALUES ('abc', 3, 'RightToLeft')")
            db.execSQL("INSERT INTO layout_panels (bookId, pageIndex, position, x0, y0, x1, y1) VALUES ('abc', 3, 0, 0.5, 0.0, 1.0, 0.5)")
        }

        // Fails if the migrated schema doesn't match what Room expects for version 2.
        helper.runMigrationsAndValidate(testDb, 2, true, PaneruDatabase.MIGRATION_1_2).use { db ->
            db.query("SELECT title, direction, page, panel, lastOpenedAt, pageCount FROM books WHERE id = 'abc'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Old Comic", c.getString(0))
                assertEquals("RightToLeft", c.getString(1))
                assertEquals(7, c.getInt(2))
                assertEquals(2, c.getInt(3))
                assertEquals(1000L, c.getLong(4))
                assertEquals(0, c.getInt(5)) // unknown until the comic is scanned or opened
            }
            db.query("SELECT count(*) FROM layout_panels WHERE bookId = 'abc'").use { c ->
                c.moveToFirst(); assertEquals(1, c.getInt(0))
            }
            // The new tables work, including the folder cascade.
            db.execSQL("INSERT INTO folders (uri, name, addedAt) VALUES ('content://tree/comics', 'Comics', 5)")
            db.execSQL(
                "INSERT INTO library_files (uri, folderUri, name, size, lastModified, bookId, hidden) " +
                    "VALUES ('content://doc/1', 'content://tree/comics', 'Old Comic.cbz', 100, 6, 'abc', 0)",
            )
            db.execSQL("PRAGMA foreign_keys = ON")
            db.execSQL("DELETE FROM folders")
            db.query("SELECT count(*) FROM library_files").use { c ->
                c.moveToFirst(); assertEquals(0, c.getInt(0))
            }
        }
    }

    @Test
    fun migrate2To3_addsEditTimesAndHideWhenFound() {
        helper.createDatabase(testDb, 2).use { db ->
            db.execSQL("INSERT INTO books (id, title, direction, page, panel, lastOpenedAt, pageCount) VALUES ('abc', 'Comic', 'LeftToRight', 3, 1, 1000, 20)")
            db.execSQL("INSERT INTO page_layouts (bookId, pageIndex, direction) VALUES ('abc', 3, 'LeftToRight')")
            db.execSQL("INSERT INTO layout_panels (bookId, pageIndex, position, x0, y0, x1, y1) VALUES ('abc', 3, 0, 0.0, 0.0, 1.0, 0.5)")
        }
        helper.runMigrationsAndValidate(testDb, 3, true, PaneruDatabase.MIGRATION_2_3).use { db ->
            db.query("SELECT page, panel, pageCount, hideWhenFound FROM books WHERE id = 'abc'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(listOf(3, 1, 20, 0), (0..3).map { c.getInt(it) })
            }
            // Edits from before version 3 have no time: any timed edit from a backup is newer.
            db.query("SELECT editedAt FROM page_layouts WHERE bookId = 'abc'").use { c ->
                assertTrue(c.moveToFirst()); assertEquals(0L, c.getLong(0))
            }
            db.query("SELECT count(*) FROM layout_panels").use { c ->
                c.moveToFirst(); assertEquals(1, c.getInt(0))
            }
        }
    }

    @Test
    fun migrate3To4_keepsEverythingAndAddsFoldersFinishedAndSorts() {
        helper.createDatabase(testDb, 3).use { db ->
            // On its last page (finished now), part-way, never opened, and a removed comic with an edited page.
            db.execSQL("INSERT INTO books (id, title, direction, page, panel, lastOpenedAt, pageCount, hideWhenFound) VALUES ('end', 'End', 'RightToLeft', 19, 4, 900, 20, 0)")
            db.execSQL("INSERT INTO books (id, title, direction, page, panel, lastOpenedAt, pageCount, hideWhenFound) VALUES ('mid', 'Mid', NULL, 5, 0, 800, 20, 0)")
            db.execSQL("INSERT INTO books (id, title, direction, page, panel, lastOpenedAt, pageCount, hideWhenFound) VALUES ('new', 'New', NULL, 0, 0, 0, 20, 0)")
            db.execSQL("INSERT INTO books (id, title, direction, page, panel, lastOpenedAt, pageCount, hideWhenFound) VALUES ('gone', 'Gone', NULL, 2, 0, 700, 20, 1)")
            db.execSQL("INSERT INTO page_layouts (bookId, pageIndex, direction, editedAt) VALUES ('gone', 1, 'LeftToRight', 55)")
            db.execSQL("INSERT INTO layout_panels (bookId, pageIndex, position, x0, y0, x1, y1) VALUES ('gone', 1, 0, 0.0, 0.0, 1.0, 0.5)")
            db.execSQL("INSERT INTO folders (uri, name, addedAt) VALUES ('content://tree/comics', 'Comics', 1234)")
            db.execSQL(
                "INSERT INTO library_files (uri, folderUri, name, size, lastModified, bookId, hidden) " +
                    "VALUES ('content://doc/end', 'content://tree/comics', 'End.cbz', 100, 6, 'end', 0)",
            )
            db.execSQL(
                "INSERT INTO library_files (uri, folderUri, name, size, lastModified, bookId, hidden) " +
                    "VALUES ('content://doc/gone', 'content://tree/comics', 'Gone.cbz', 100, 6, 'gone', 1)",
            )
            db.execSQL(
                "INSERT INTO library_files (uri, folderUri, name, size, lastModified, bookId, hidden) " +
                    "VALUES ('content://single/mid', NULL, 'Mid.cbz', 100, 6, 'mid', 0)",
            )
        }
        val before = System.currentTimeMillis()
        helper.runMigrationsAndValidate(testDb, 4, true, PaneruDatabase.MIGRATION_3_4).use { db ->
            db.query("SELECT id, page, panel, direction, lastOpenedAt, hideWhenFound, finished FROM books ORDER BY id").use { c ->
                val rows = mutableListOf<List<Any?>>()
                while (c.moveToNext()) rows += listOf(c.getString(0), c.getInt(1), c.getInt(2), c.getString(3), c.getLong(4), c.getInt(5), c.getInt(6))
                assertEquals(
                    listOf(
                        listOf("end", 19, 4, "RightToLeft", 900L, 0, 1),
                        listOf("gone", 2, 0, null, 700L, 1, 0),
                        listOf("mid", 5, 0, null, 800L, 0, 0),
                        listOf("new", 0, 0, null, 0L, 0, 0),
                    ),
                    rows,
                )
            }
            // Folder files count as found when their folder was linked; single comics, now. Paths come with the next scan.
            db.query("SELECT uri, hidden, path, addedAt FROM library_files ORDER BY uri").use { c ->
                assertTrue(c.moveToNext()); assertEquals(listOf("content://doc/end", 0, "", 1234L), listOf(c.getString(0), c.getInt(1), c.getString(2), c.getLong(3)))
                assertTrue(c.moveToNext()); assertEquals(listOf("content://doc/gone", 1, "", 1234L), listOf(c.getString(0), c.getInt(1), c.getString(2), c.getLong(3)))
                assertTrue(c.moveToNext()); assertEquals("content://single/mid", c.getString(0)); assertTrue(c.getLong(3) >= before)
            }
            db.query("SELECT editedAt FROM page_layouts WHERE bookId = 'gone'").use { c ->
                assertTrue(c.moveToFirst()); assertEquals(55L, c.getLong(0))
            }
            db.query("SELECT count(*) FROM layout_panels").use { c ->
                c.moveToFirst(); assertEquals(1, c.getInt(0))
            }
            db.execSQL("INSERT INTO folder_sorts (folderUri, path, mode, descending) VALUES ('', '', 'Name', 0)")
            db.query("SELECT count(*) FROM folder_sorts").use { c ->
                c.moveToFirst(); assertEquals(1, c.getInt(0))
            }
        }
    }

    @Test
    fun migrate4To5_keepsEverythingAndAddsTwoPageViewOff() {
        helper.createDatabase(testDb, 4).use { db ->
            db.execSQL(
                "INSERT INTO books (id, title, direction, page, panel, lastOpenedAt, pageCount, hideWhenFound, finished) " +
                    "VALUES ('a', 'A', 'RightToLeft', 7, 2, 900, 20, 0, 1)",
            )
            db.execSQL("INSERT INTO page_layouts (bookId, pageIndex, direction, editedAt) VALUES ('a', 3, 'RightToLeft', 55)")
            db.execSQL("INSERT INTO layout_panels (bookId, pageIndex, position, x0, y0, x1, y1) VALUES ('a', 3, 0, 0.0, 0.0, 1.0, 0.5)")
        }
        helper.runMigrationsAndValidate(testDb, 5, true, PaneruDatabase.MIGRATION_4_5).use { db ->
            db.query("SELECT id, direction, page, panel, lastOpenedAt, finished, twoPage, shiftPairs FROM books").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(
                    listOf("a", "RightToLeft", 7, 2, 900L, 1, 0, 0),
                    listOf(c.getString(0), c.getString(1), c.getInt(2), c.getInt(3), c.getLong(4), c.getInt(5), c.getInt(6), c.getInt(7)),
                )
            }
            db.query("SELECT count(*) FROM layout_panels WHERE bookId = 'a'").use { c ->
                c.moveToFirst(); assertEquals(1, c.getInt(0))
            }
        }
    }
}
