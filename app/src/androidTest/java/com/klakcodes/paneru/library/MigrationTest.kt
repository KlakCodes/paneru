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
}
