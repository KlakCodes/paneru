package com.klakcodes.paneru.comic

import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.FileChannel
import java.nio.channels.NonWritableChannelException
import java.nio.channels.SeekableByteChannel
import java.security.MessageDigest

/**
 * A comic's bytes, read in place with random access: a file, or (on Android) a document's file descriptor.
 * Pure Kotlin, so every format is tested on the JVM through it.
 *
 * Reads are positional ([read] never moves a shared position), so several readers can share one source:
 * each gets its own [openChannel]. Closing a source twice is harmless.
 */
interface ComicSource : Closeable {
    /** The comic as a real file, if it is one. PDFs need it, or a descriptor, to be drawn. */
    val file: File?

    fun size(): Long

    /** Reads into [dst] from [position], returning how many bytes were read, or -1 at the end. */
    fun read(dst: ByteBuffer, position: Long): Int

    /** A read-only channel over the comic with its own position. Closing it leaves the source open. */
    fun openChannel(): SeekableByteChannel = PositionalChannel(this)
}

/** A [ComicSource] over a [FileChannel]. [onClose] runs once, after the channel is closed. */
open class FileChannelSource(
    private val channel: FileChannel,
    override val file: File? = null,
    private val onClose: () -> Unit = {},
) : ComicSource {
    private var closed = false

    override fun size(): Long = channel.size()

    override fun read(dst: ByteBuffer, position: Long): Int = channel.read(dst, position)

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        try {
            channel.close()
        } finally {
            onClose()
        }
    }

    companion object {
        /** Reads [file] in place. With [deleteOnClose], the file is a temporary copy, deleted on close. */
        fun of(file: File, deleteOnClose: Boolean = false): FileChannelSource {
            val raf = try {
                RandomAccessFile(file, "r")
            } catch (e: IOException) {
                if (deleteOnClose) file.delete()
                throw e
            }
            return FileChannelSource(raf.channel, file) { if (deleteOnClose) file.delete() }
        }
    }
}

/** A read-only [SeekableByteChannel] over a [ComicSource], with its own position. */
internal class PositionalChannel(private val source: ComicSource) : SeekableByteChannel {
    private var pos = 0L
    private var open = true

    override fun read(dst: ByteBuffer): Int {
        if (!open) throw ClosedChannelException()
        val n = source.read(dst, pos)
        if (n > 0) pos += n
        return n
    }

    override fun position(): Long = pos

    override fun position(newPosition: Long): SeekableByteChannel {
        require(newPosition >= 0) { "Negative position" }
        pos = newPosition
        return this
    }

    override fun size(): Long = source.size()
    override fun write(src: ByteBuffer): Int = throw NonWritableChannelException()
    override fun truncate(size: Long): SeekableByteChannel = throw NonWritableChannelException()
    override fun isOpen(): Boolean = open
    override fun close() {
        open = false
    }
}

object ComicSources {

    /**
     * Whether a document can be read in place, rather than copied first. Some document providers (cloud
     * drives, some file managers) hand out pipes, which can't jump around: those report no size, fail to read
     * at a position, or report a size other than the document's. Checked by reading a byte at the start and at
     * the end.
     *
     * @param size the descriptor's size (throws or returns 0 or less for pipes).
     * @param readAt a positional read (throws for pipes).
     * @param expectedSize the document's size as its provider listed it, or null/negative if unknown.
     */
    fun canReadInPlace(size: () -> Long, readAt: (ByteBuffer, Long) -> Int, expectedSize: Long?): Boolean = try {
        val actual = size()
        when {
            actual <= 0 -> false
            expectedSize != null && expectedSize > 0 && expectedSize != actual -> false
            readAt(ByteBuffer.allocate(1), 0) != 1 -> false
            readAt(ByteBuffer.allocate(1), actual - 1) != 1 -> false
            else -> true
        }
    } catch (e: IOException) {
        false
    } catch (e: UnsupportedOperationException) {
        false
    }

    /** The comic id (see [ComicPages.idFromSha256]): a hash of every byte, read straight through. */
    fun hash(source: ComicSource): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteBuffer.allocate(256 * 1024)
        var position = 0L
        while (true) {
            buffer.clear()
            val n = source.read(buffer, position)
            if (n == -1) break
            digest.update(buffer.array(), 0, n)
            position += n
        }
        return ComicPages.idFromSha256(digest.digest())
    }

    /** The first [count] bytes (fewer if the comic is shorter). */
    fun head(source: ComicSource, count: Int): ByteArray {
        val buffer = ByteBuffer.allocate(count)
        while (buffer.hasRemaining()) {
            if (source.read(buffer, buffer.position().toLong()) <= 0) break
        }
        return buffer.array().copyOf(buffer.position())
    }

    /** Reads exactly [length] bytes from the channel's position into [dst] at [offset]; EOFException if it ends first. */
    internal fun readFully(channel: SeekableByteChannel, dst: ByteArray, offset: Int, length: Int) {
        val buffer = ByteBuffer.wrap(dst, offset, length)
        while (buffer.hasRemaining()) {
            if (channel.read(buffer) <= 0) throw EOFException()
        }
    }
}
