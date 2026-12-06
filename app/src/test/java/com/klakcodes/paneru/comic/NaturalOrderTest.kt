package com.klakcodes.paneru.comic

import org.junit.Assert.assertEquals
import org.junit.Test

class NaturalOrderTest {

    @Test
    fun `numbers sort by value, not as text`() {
        val names = listOf("page10.jpg", "page2.jpg", "page1.jpg", "Page3.jpg")
        assertEquals(listOf("page1.jpg", "page2.jpg", "Page3.jpg", "page10.jpg"), names.sortedWith(NaturalOrder))
    }

    @Test
    fun `chapter folders keep their pages together`() {
        val names = listOf("ch10/01.png", "ch2/10.png", "ch2/02.png", "ch10/00.png")
        assertEquals(listOf("ch2/02.png", "ch2/10.png", "ch10/00.png", "ch10/01.png"), names.sortedWith(NaturalOrder))
    }

    @Test
    fun `padded and unpadded numbers mix`() {
        val names = listOf("010.jpg", "9.jpg", "0001.jpg")
        assertEquals(listOf("0001.jpg", "9.jpg", "010.jpg"), names.sortedWith(NaturalOrder))
    }

    @Test
    fun `very long numbers don't overflow`() {
        val names = listOf("scan_20261204123456789.jpg", "scan_20261204123456788.jpg")
        assertEquals(listOf("scan_20261204123456788.jpg", "scan_20261204123456789.jpg"), names.sortedWith(NaturalOrder))
    }
}
