package com.klakcodes.paneru.comic

/**
 * Sorts file names the way people expect: "page2" before "page10", and case doesn't matter.
 * Comic archives often have unpadded page numbers, so plain string sorting would scramble them.
 */
object NaturalOrder : Comparator<String> {
    private val chunk = Regex("\\d+|\\D+")

    override fun compare(a: String, b: String): Int {
        val ca = chunk.findAll(a.lowercase()).map { it.value }.toList()
        val cb = chunk.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(ca.size, cb.size)) {
            val x = ca[i]
            val y = cb[i]
            val result = if (x[0].isDigit() && y[0].isDigit()) {
                // Compare numbers by value without overflowing: strip leading zeros, then shorter is smaller.
                val nx = x.trimStart('0')
                val ny = y.trimStart('0')
                if (nx.length != ny.length) nx.length - ny.length else nx.compareTo(ny)
            } else {
                x.compareTo(y)
            }
            if (result != 0) return result
        }
        return ca.size - cb.size
    }
}
