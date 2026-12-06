package com.klakcodes.paneru.comic

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import java.nio.channels.FileChannel

/** A document read in place through its file descriptor. Closing it closes the descriptor. */
class DescriptorSource internal constructor(
    private val descriptor: ParcelFileDescriptor,
    channel: FileChannel,
) : FileChannelSource(channel) {
    /** A second descriptor for the same document, for PdfRenderer (which closes it). */
    fun dupDescriptor(): ParcelFileDescriptor = descriptor.dup()
}

/**
 * Opens comics from content Uris for reading in place: no copy, so a big comic opens as fast as a small one.
 * Only when the document's provider can't jump around in the file (some cloud drives and file managers hand
 * out pipes) is it copied into the cache first, and that copy is deleted when the comic closes.
 */
object ComicFiles {

    /** This run's temporary copies. Folders left by earlier runs are deleted by [deleteOldCopies]. */
    private val session = System.currentTimeMillis().toString()

    private fun copiesDir(context: Context) = File(context.cacheDir, "reading")

    /**
     * Opens [uri] read-only. [expectedSize] is the size the provider listed for it (null or negative if
     * unknown), used to spot descriptors that aren't really the file.
     */
    fun open(context: Context, uri: Uri, expectedSize: Long?): ComicSource {
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException(uri.toString())
        inPlace(descriptor, expectedSize)?.let { return it }
        Log.i("Paneru", "Copying $uri to read it: its provider can't seek")
        return copyToCache(context, uri)
    }

    /**
     * Reads [descriptor] in place if it can jump around in the file, taking it over; otherwise closes it and
     * returns null.
     */
    fun inPlace(descriptor: ParcelFileDescriptor, expectedSize: Long?): ComicSource? {
        // Closing the channel closes the stream, which closes the descriptor.
        val channel = ParcelFileDescriptor.AutoCloseInputStream(descriptor).channel
        if (ComicSources.canReadInPlace({ channel.size() }, { buffer, at -> channel.read(buffer, at) }, expectedSize)) {
            return DescriptorSource(descriptor, channel)
        }
        channel.close()
        return null
    }

    private fun copyToCache(context: Context, uri: Uri): ComicSource {
        val dir = File(copiesDir(context), session).apply { mkdirs() }
        val copy = File.createTempFile("comic", ".tmp", dir)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
            input.use { src -> copy.outputStream().use { src.copyTo(it) } }
        } catch (e: Exception) {
            copy.delete()
            throw e
        }
        return FileChannelSource.of(copy, deleteOnClose = true)
    }

    /** Deletes temporary copies left behind by earlier runs (killed before they could close their comic). */
    fun deleteOldCopies(context: Context) {
        copiesDir(context).listFiles()?.filter { it.name != session }?.forEach { it.deleteRecursively() }
    }
}
