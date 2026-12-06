package com.klakcodes.paneru.library

import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LayoutStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val left = PanelRect(0.05f, 0.04f, 0.48f, 0.5f)
    private val right = PanelRect(0.52f, 0.04f, 0.95f, 0.5f)
    private val bottom = PanelRect(0.05f, 0.55f, 0.95f, 0.96f)

    private val layouts = mapOf(
        7 to SavedLayout(ReadingDirection.RightToLeft, listOf(right, left, bottom)),
        2 to SavedLayout(ReadingDirection.LeftToRight, listOf(left, right)),
        3 to SavedLayout(ReadingDirection.LeftToRight, emptyList()),
    )

    @Test
    fun `encode then decode gives back the same layouts`() {
        assertEquals(layouts, LayoutStore.decode(LayoutStore.encode(layouts)))
    }

    @Test
    fun `encoded text has a version line and one line per page and panel`() {
        val lines = LayoutStore.encode(layouts).trim().lines()
        assertEquals("paneru-layouts 1", lines[0])
        assertEquals("page 2 ltr", lines[1])
        assertEquals("panel 0.05 0.04 0.48 0.5", lines[2])
        assertEquals("page 3 ltr", lines[4])
        assertEquals("page 7 rtl", lines[5])
        assertEquals(9, lines.size)
    }

    @Test
    fun `unknown version or garbage gives nothing`() {
        assertEquals(emptyMap<Int, SavedLayout>(), LayoutStore.decode("paneru-layouts 2\npage 1 ltr\npanel 0 0 1 1\n"))
        assertEquals(emptyMap<Int, SavedLayout>(), LayoutStore.decode("not a layout file"))
        assertEquals(emptyMap<Int, SavedLayout>(), LayoutStore.decode(""))
    }

    @Test
    fun `bad lines are skipped and the rest is kept`() {
        val text = """
            paneru-layouts 1
            page 1 ltr
            panel 0.1 0.1 0.4 0.4
            panel 0.5 oops 0.9 0.4
            panel 0.5 0.1 0.9
            panel 0.6 0.6 0.6 0.9
            panel NaN 0 1 1
            page x ltr
            panel 0.1 0.1 0.2 0.2
            page 4 sideways
            panel 0.1 0.1 0.2 0.2
            page 5 rtl
            panel -0.2 0.5 1.5 0.9
        """.trimIndent()
        assertEquals(
            mapOf(
                1 to SavedLayout(ReadingDirection.LeftToRight, listOf(PanelRect(0.1f, 0.1f, 0.4f, 0.4f))),
                5 to SavedLayout(ReadingDirection.RightToLeft, listOf(PanelRect(0f, 0.5f, 1f, 0.9f))),
            ),
            LayoutStore.decode(text),
        )
    }

    @Test
    fun `windows line endings are fine`() {
        val text = LayoutStore.encode(layouts).replace("\n", "\r\n")
        assertEquals(layouts, LayoutStore.decode(text))
    }

    @Test
    fun `save and load through a file`() {
        val dir = temp.root.resolve("layouts")
        val store = LayoutStore(dir)
        assertEquals(emptyMap<Int, SavedLayout>(), store.load("abc123"))

        store.save("abc123", layouts)
        assertTrue(dir.resolve("abc123.txt").exists())
        assertEquals(layouts, store.load("abc123"))

        // Saving again replaces the file.
        val fewer = mapOf(2 to layouts.getValue(2))
        store.save("abc123", fewer)
        assertEquals(fewer, store.load("abc123"))
        assertFalse(dir.resolve("abc123.txt.tmp").exists())

        // Saving nothing removes it.
        store.save("abc123", emptyMap())
        assertFalse(dir.resolve("abc123.txt").exists())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `ids that could escape the folder are refused`() {
        LayoutStore(temp.root).load("../evil")
    }

    @Test
    fun `panels are re-sorted when read in the other direction`() {
        val saved = SavedLayout(ReadingDirection.LeftToRight, listOf(left, right, bottom))
        assertEquals(listOf(left, right, bottom), saved.panelsFor(ReadingDirection.LeftToRight))
        assertEquals(listOf(right, left, bottom), saved.panelsFor(ReadingDirection.RightToLeft))
    }

    @Test
    fun `hand order is kept when read in the same direction`() {
        val handOrder = listOf(bottom, right, left)
        val saved = SavedLayout(ReadingDirection.LeftToRight, handOrder)
        assertEquals(handOrder, saved.layoutFor(ReadingDirection.LeftToRight).panels)
    }

    @Test
    fun `zero or one panel means the whole page, marked as edited`() {
        for (panels in listOf(emptyList(), listOf(left))) {
            val layout = SavedLayout(ReadingDirection.LeftToRight, panels).layoutFor(ReadingDirection.LeftToRight)
            assertTrue(layout.isFullPage)
            assertTrue(layout.isEdited)
            assertEquals(listOf(PanelRect.FullPage), layout.panels)
        }
        val two = SavedLayout(ReadingDirection.LeftToRight, listOf(left, right)).layoutFor(ReadingDirection.LeftToRight)
        assertFalse(two.isFullPage)
        assertTrue(two.isEdited)
    }
}
