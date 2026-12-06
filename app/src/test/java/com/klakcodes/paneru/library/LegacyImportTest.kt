package com.klakcodes.paneru.library

import com.klakcodes.paneru.library.db.BookEntity
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyImportTest {

    private val layout = SavedLayout(ReadingDirection.LeftToRight, listOf(PanelRect(0.1f, 0.1f, 0.5f, 0.5f), PanelRect(0.5f, 0.1f, 0.9f, 0.5f)))

    @Test
    fun `only per-comic keys count as legacy`() {
        assertTrue(LegacyImport.isLegacyKey("rtl_abc"))
        assertTrue(LegacyImport.isLegacyKey("page_abc"))
        assertTrue(LegacyImport.isLegacyKey("panel_abc"))
        for (key in listOf("last_rtl", "last_id", "last_title", "whole_pages", "outlines", "was_reading", "imported_to_room", "page_")) {
            assertFalse(key, LegacyImport.isLegacyKey(key))
        }
    }

    @Test
    fun `prefs and layout files become one book each`() {
        val prefs = mapOf(
            "last_id" to "aaa", "last_title" to "Old Title", "last_rtl" to true, "whole_pages" to false,
            "rtl_aaa" to true, "page_aaa" to 12, "panel_aaa" to 3,
            "page_bbb" to 4, "panel_bbb" to 0,
        )
        val books = LegacyImport.books(
            prefs,
            layouts = mapOf("aaa" to mapOf(2 to layout), "ccc" to mapOf(0 to layout)),
            lastBook = ReadingStore.LastBook("aaa", "Old Title"),
        )

        assertEquals(
            listOf(
                LegacyBook(BookEntity("aaa", "Old Title", ReadingDirection.RightToLeft, page = 12, panel = 3), mapOf(2 to layout)),
                // Direction never set: stays null, so the comic keeps following the last direction used.
                LegacyBook(BookEntity("bbb", "", null, page = 4, panel = 0), emptyMap()),
                LegacyBook(BookEntity("ccc", "", null), mapOf(0 to layout)),
            ),
            books,
        )
    }

    @Test
    fun `wrongly typed or negative values fall back to the start`() {
        val books = LegacyImport.books(mapOf("page_x" to "seven", "panel_x" to -2, "rtl_x" to 1), emptyMap(), null)
        assertEquals(listOf(LegacyBook(BookEntity("x", "", null, 0, 0), emptyMap())), books)
    }

    @Test
    fun `nothing to import gives nothing`() {
        assertEquals(emptyList<LegacyBook>(), LegacyImport.books(mapOf("last_rtl" to false), emptyMap(), null))
    }
}
