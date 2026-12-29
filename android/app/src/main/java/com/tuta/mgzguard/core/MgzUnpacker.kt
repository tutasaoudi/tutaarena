package com.tuta.mgzguard.core

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec

/** Wrong password, or a modified / truncated archive. */
class ArchiveAuthenticationException(message: String, cause: Throwable? = null) : IOException(message, cause)

object MgzUnpacker {

    class Result(
        val entries: Int,
        val bytesOut: Long,
        val encrypted: Boolean,
    )

    /**
     * Extracts [input] into the destinations produced by [sink].
     *
     * A `.mgz` archive is authenticated *before* any plaintext reaches [sink]:
     * the payload is decrypted into a temporary zip inside [tempDir], its
     * HMAC-SHA256 tag is compared in constant time and only then the entries are
     * extracted. A plain `.zip` needs no password and is streamed directly.
     */
    fun unpack(
        input: InputStream,
        password: CharArray?,
        tempDir: File,
        sink: (name: String, size: Long) -> OutputStream,
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> },
    ): Result {
        if (!tempDir.isDirectory && !tempDir.mkdirs()) {
            throw IOException("cannot use temporary directory ${tempDir.absolutePath}")
        }
        val staged = File.createTempFile("mgz-in-", ".bin", tempDir)
        val stagedZip = File.createTempFile("mgz-zip-", ".zip", tempDir)
        try {
            val total = copyToFile(input, staged, onProgress)
            onProgress(0L, total)
            val probe = ByteArray(4)
            FileInputStream(staged).use { readFully(it, probe, 4) }

            return when {
                MgzFormat.isMgz(probe) -> {
                    val pass = password ?: throw ArchiveAuthenticationException("this archive is password protected")
                    val zipFile = decryptToZip(staged, stagedZip, pass, onProgress)
                    val extracted = extractZip(zipFile, sink, onProgress)
                    extracted.copy(encrypted = true)
                }

                MgzFormat.isZip(probe) -> {
                    val extracted = extractZip(staged, sink, onProgress)
                    extracted.copy(encrypted = false)
                }

                else -> throw IOException("unsupported file: neither a MGZ archive nor a ZIP archive")
            }
        } finally {
            staged.delete()
            stagedZip.delete()
        }
    }

    /** Reads [file]'s header without decrypting, so the UI can ask for a password first. */
    fun inspect(file: File): ArchiveInfo {
        val probe = ByteArray(MgzFormat.HEADER_SIZE)
        val read = FileInputStream(file).use { it.read(probe) }
        if (read >= 4 && MgzFormat.isMgz(probe)) {
            val header = MgzHeader.parse(probe)
            return ArchiveInfo(encrypted = true, iterations = header.kdfIterations, version = header.version)
        }
        if (read >= 4 && MgzFormat.isZip(probe)) {
            return ArchiveInfo(encrypted = false, iterations = 0, version = 0)
        }
        return ArchiveInfo(encrypted = false, iterations = 0, version = -1)
    }

    class ArchiveInfo(val encrypted: Boolean, val iterations: Int, val version: Int) {
        val recognised: Boolean get() = version >= 0
    }

    private fun copyToFile(input: InputStream, destination: File, onProgress: (Long, Long) -> Unit): Long {
        var total = 0L
        val buffer = ByteArray(256 * 1024)
        BufferedOutputStream(FileOutputStream(destination), 128 * 1024).use { out ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                out.write(buffer, 0, read)
                total += read
                onProgress(total, -1L)
            }
            out.flush()
        }
        return total
    }

    private fun decryptToZip(
        archive: File,
        destination: File,
        password: CharArray,
        onProgress: (Long, Long) -> Unit,
    ): File {
        if (archive.length() < MgzFormat.MIN_OVERHEAD) {
            throw ArchiveAuthenticationException("archive is truncated")
        }
        val headerBytes = ByteArray(MgzFormat.HEADER_SIZE)
        FileInputStream(archive).use { readFully(it, headerBytes, MgzFormat.HEADER_SIZE) }
        val header = MgzHeader.parse(headerBytes)
        if (!header.encrypted) throw IOException("archive is not encrypted")

        val ciphertextLength = archive.length() - MgzFormat.HEADER_SIZE - MgzFormat.MAC_SIZE
        if (ciphertextLength <= 0) throw ArchiveAuthenticationException("archive has no payload")

        val keys = MgzKeys.derive(password, header.salt, header.kdfIterations)
        val mac = MgzKeys.macInstance(keys.mac).apply { update(headerBytes) }
        val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, MgzKeys.cipherKey(keys.encryption), IvParameterSpec(header.iv))
        }

        val payload = FileInputStream(archive).apply { channel.position(MgzFormat.HEADER_SIZE.toLong()) }
        payload.use { source ->
            val decrypting = DecryptingInputStream(source, cipher, mac, ciphertextLength) { }
            BufferedOutputStream(FileOutputStream(destination), 128 * 1024).use { out ->
                val buffer = ByteArray(256 * 1024)
                var done = 0L
                while (true) {
                    val read = decrypting.read(buffer, 0, buffer.size)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    done += read
                    onProgress(done, ciphertextLength)
                }
                out.flush()
            }
        }

        // Read the trailer tag and compare in constant time.
        val storedTag = ByteArray(MgzFormat.MAC_SIZE)
        FileInputStream(archive).use { stream ->
            stream.channel.position(archive.length() - MgzFormat.MAC_SIZE)
            readFully(stream, storedTag, MgzFormat.MAC_SIZE)
        }
        val computedTag = mac.doFinal()
        if (!MessageDigest.isEqual(storedTag, computedTag)) {
            destination.delete()
            throw ArchiveAuthenticationException("wrong password or corrupted archive")
        }
        return destination
    }

    private fun extractZip(
        zipFile: File,
        sink: (name: String, size: Long) -> OutputStream,
        onProgress: (Long, Long) -> Unit,
    ): Result {
        var entries = 0
        var written = 0L
        val buffer = ByteArray(256 * 1024)
        val raw = BufferedInputStream(FileInputStream(zipFile), 128 * 1024)
        ZipInputStream(raw, Charsets.UTF_8).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (!name.endsWith("/")) {
                    val safeName = MgzPacker.sanitizeEntryName(File(name).name)
                    val out = sink(safeName, if (entry.size > 0) entry.size else -1L)
                    out.use { target ->
                        var count = 0L
                        while (true) {
                            val read = zip.read(buffer)
                            if (read < 0) break
                            target.write(buffer, 0, read)
                            count += read
                            written += read
                            onProgress(written, -1L)
                        }
                        target.flush()
                        if (count == 0L && entry.size > 0) {
                            throw IOException("entry '$safeName' is corrupted")
                        }
                    }
                    entries++
                }
                zip.closeEntry()
            }
        }
        return Result(entries = entries, bytesOut = written, encrypted = false)
    }

    private fun Result.copy(encrypted: Boolean) = Result(entries, bytesOut, encrypted)
}
