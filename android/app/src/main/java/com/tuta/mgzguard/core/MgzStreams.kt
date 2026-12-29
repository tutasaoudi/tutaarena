package com.tuta.mgzguard.core

import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.DigestOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac

/** Reads exactly [length] bytes or fails: a truncated archive must never be trusted. */
internal fun readFully(input: InputStream, buffer: ByteArray, length: Int) {
    var read = 0
    while (read < length) {
        val step = input.read(buffer, read, length - read)
        if (step < 0) throw IOException("archive is truncated")
        read += step
    }
}

/** Counts the bytes that reached the destination file. */
internal class CountingOutputStream(out: OutputStream) : FilterOutputStream(out) {
    var count: Long = 0
        private set

    override fun write(b: Int) {
        out.write(b)
        count++
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
        count += len.toLong()
    }

    override fun write(b: ByteArray) = write(b, 0, b.size)
}

/** Wraps the output in a SHA-256 digest so the app can show a file fingerprint. */
internal fun digesting(output: OutputStream): Pair<DigestOutputStream, MessageDigest> {
    val digest = MessageDigest.getInstance("SHA-256")
    return DigestOutputStream(output, digest) to digest
}

/**
 * Encrypt-then-MAC writer: every ciphertext block is fed to the HMAC *after*
 * being produced, so the tag covers exactly the bytes that land on disk.
 * `close()` only flushes — the caller still has to write the trailer.
 */
internal class EncryptingOutputStream(
    out: OutputStream,
    private val cipher: Cipher,
    private val mac: Mac,
    private val onPlainBytes: (Int) -> Unit,
) : OutputStream() {
    private val target = out

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len <= 0) return
        val ciphertext = cipher.update(b, off, len) ?: ByteArray(0)
        if (ciphertext.isNotEmpty()) {
            mac.update(ciphertext)
            target.write(ciphertext)
        }
        onPlainBytes(len)
    }

    override fun flush() {
        target.flush()
    }

    override fun close() {
        // Intentionally does not close `target`.
        flush()
    }
}

/**
 * Streams the ciphertext region of an archive, decrypting it on the fly and
 * feeding the HMAC with the bytes as they are read.
 */
internal class DecryptingInputStream(
    private val input: InputStream,
    private val cipher: Cipher,
    private val mac: Mac,
    private val ciphertextLength: Long,
    private val onBytes: (Int) -> Unit,
) : InputStream() {
    private var remaining = ciphertextLength
    private var plain: ByteArray = ByteArray(0)
    private var position = 0
    private var finished = false
    private val raw = ByteArray(MgzFormat.CHUNK_SIZE)

    private fun refill(): Boolean {
        if (remaining <= 0L) return false
        val want = minOf(remaining, raw.size.toLong()).toInt()
        readFully(input, raw, want)
        remaining -= want.toLong()
        mac.update(raw, 0, want)
        onBytes(want)
        plain = cipher.update(raw, 0, want) ?: ByteArray(0)
        position = 0
        if (plain.isEmpty()) return refill()
        return true
    }

    override fun read(): Int {
        if (!ensure()) return -1
        return plain[position++].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (!ensure()) return -1
        val count = minOf(len, plain.size - position)
        System.arraycopy(plain, position, b, off, count)
        position += count
        return count
    }

    private fun ensure(): Boolean {
        if (position < plain.size) return true
        if (finished) return false
        val more = refill()
        if (!more) finished = true
        return more
    }

    override fun close() {
        // Intentionally does not close `input`; the caller owns it.
    }
}
