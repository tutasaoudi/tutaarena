package com.tuta.mgzguard.core

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/**
 * MGZ1 container format (see `docs/FORMAT.md` at the repository root).
 *
 * ```
 *  header — 64 bytes, big endian
 *    0..3   magic  "MGZ1"
 *    4..5   version            u16
 *    6..7   flags              u16   bit0 = encrypted, bit1 = deflated entries
 *    8..11  kdfIterations      u32
 *   12..15  chunkSize          u32   (informational, the CTR keystream is continuous)
 *   16..31  salt               16 bytes  (PBKDF2-HMAC-SHA256)
 *   32..47  iv                 16 bytes  (AES-256-CTR initial counter)
 *   48..59  reserved           zero
 *   60..63  crc32              u32   over bytes 0..59
 *
 *  payload — AES-256-CTR(zipStream), chunk size bytes at a time
 *  trailer — 32 bytes, HMAC-SHA256(macKey, header || ciphertext)
 * ```
 *
 * Encrypt-then-MAC: the tag is verified before any plaintext is handed back to
 * the caller, so a wrong password or a modified archive is always detected.
 */
object MgzFormat {
    val MAGIC: ByteArray = byteArrayOf(0x4D, 0x47, 0x5A, 0x31) // "MGZ1"

    const val VERSION: Int = 1
    const val HEADER_SIZE: Int = 64
    const val SALT_SIZE: Int = 16
    const val IV_SIZE: Int = 16
    const val MAC_SIZE: Int = 32
    const val CHUNK_SIZE: Int = 64 * 1024

    /** PBKDF2 floor: below this the format is rejected on read. */
    const val MIN_ITERATIONS: Int = 100_000
    const val DEFAULT_ITERATIONS: Int = 210_000

    const val FLAG_ENCRYPTED: Int = 1
    const val FLAG_DEFLATED: Int = 2

    const val MIN_OVERHEAD: Int = HEADER_SIZE + MAC_SIZE
}

data class MgzHeader(
    val version: Int = MgzFormat.VERSION,
    val flags: Int = MgzFormat.FLAG_ENCRYPTED or MgzFormat.FLAG_DEFLATED,
    val kdfIterations: Int = MgzFormat.DEFAULT_ITERATIONS,
    val chunkSize: Int = MgzFormat.CHUNK_SIZE,
    val salt: ByteArray,
    val iv: ByteArray,
) {
    val encrypted: Boolean get() = flags and MgzFormat.FLAG_ENCRYPTED != 0

    fun encode(): ByteArray {
        require(salt.size == MgzFormat.SALT_SIZE) { "salt must be 16 bytes" }
        require(iv.size == MgzFormat.IV_SIZE) { "iv must be 16 bytes" }
        val header = ByteArray(MgzFormat.HEADER_SIZE)
        val buffer = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        buffer.put(MgzFormat.MAGIC)
        buffer.putShort(version.toShort())
        buffer.putShort(flags.toShort())
        buffer.putInt(kdfIterations)
        buffer.putInt(chunkSize)
        buffer.put(salt)
        buffer.put(iv)
        // 48..59 stays zero (reserved)
        buffer.position(60)
        buffer.putInt(crc32(header, 0, 60))
        return header
    }

    companion object {
        fun crc32(bytes: ByteArray, offset: Int, length: Int): Int {
            val crc = CRC32()
            crc.update(bytes, offset, length)
            return crc.value.toInt()
        }

        fun parse(bytes: ByteArray): MgzHeader {
            if (bytes.size < MgzFormat.HEADER_SIZE) {
                throw IOException("not a MGZ archive: header is too short")
            }
            if (!bytes.copyOfRange(0, 4).contentEquals(MgzFormat.MAGIC)) {
                throw IOException("not a MGZ archive: bad magic")
            }
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            buffer.position(4)
            val version = buffer.short.toInt() and 0xFFFF
            if (version != MgzFormat.VERSION) {
                throw IOException("unsupported MGZ version $version (this app reads v${MgzFormat.VERSION})")
            }
            val flags = buffer.short.toInt() and 0xFFFF
            val iterations = buffer.int
            val chunkSize = buffer.int
            val salt = ByteArray(MgzFormat.SALT_SIZE).also { buffer.get(it) }
            val iv = ByteArray(MgzFormat.IV_SIZE).also { buffer.get(it) }
            val expected = buffer.getInt(60)
            val actual = crc32(bytes, 0, 60)
            if (expected != actual) {
                throw IOException("archive header is corrupted")
            }
            if (iterations < MgzFormat.MIN_ITERATIONS) {
                throw IOException("unsupported KDF iteration count $iterations")
            }
            if (chunkSize <= 0 || chunkSize > 16 * 1024 * 1024) {
                throw IOException("unsupported chunk size $chunkSize")
            }
            return MgzHeader(version, flags, iterations, chunkSize, salt, iv)
        }

        fun isMgz(bytes: ByteArray): Boolean =
            bytes.size >= 4 && bytes.copyOfRange(0, 4).contentEquals(MgzFormat.MAGIC)

        fun isZip(bytes: ByteArray): Boolean =
            bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
                (bytes[2] == 0x03.toByte() || bytes[2] == 0x05.toByte() || bytes[2] == 0x07.toByte())
    }
}
